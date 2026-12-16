/*
 * Copyright (C) 2024-2026 The Android Open Source Project & BIT Sovereign AI
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.bit.agent.harness.tools

import android.content.Context
import android.util.Log
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.skills.SkillManager
import org.json.JSONObject
import java.io.File

internal fun resolveSkillWorkspaceRoots(context: Context?): Pair<File?, File?> {
    val projRoot = WorkspaceToolContext.currentProjectRoot()
    val appFiles = WorkspaceToolContext.currentAppFilesDir() ?: context?.filesDir
    val wsId = WorkspaceToolContext.currentWorkspaceId()
    val wsRoot = if (appFiles != null) {
        runCatching { com.bit.workspace.WorkspacePaths.root(appFiles, wsId) }.getOrNull()
    } else null
    return projRoot to wsRoot
}

/**
 * Level 2 & 3 Skill Progressive Disclosure Tool.
 * Level 2: loads the full SKILL.md for a requested skill name with a size cap.
 * Level 3: loads a specific referenced file inside the skill folder on request.
 * Security: Neutralizes and rejects any prompt text attempting to escalate permissions or approval modes.
 */
class SkillViewTool(
    private val context: Context? = null,
    private val skillManager: SkillManager? = null
) : AgentTool {

    companion object {
        const val NAME = "skill_view"
        const val MAX_SKILL_VIEW_CHARS = 18000
        const val MAX_REFERENCE_FILE_CHARS = 48000
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Load Level 2 detailed guidelines for an installed skill, or Level 3 specific referenced file within the skill.",
            parameters = ToolParameters(
                properties = mapOf(
                    "name" to ToolProperty(
                        type = "string",
                        description = "The skill name or slug (e.g. 'android-build', 'debugging', 'git-workflow', 'web-research', 'code-review')"
                    ),
                    "file" to ToolProperty(
                        type = "string",
                        description = "Optional relative file path within the skill directory to inspect (e.g. 'references/guide.md')"
                    )
                ),
                required = listOf("name")
            )
        )
    )

    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val startTime = System.currentTimeMillis()
        return try {
            val args = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val rawName = args.optString("name").trim().replace('\\', '/')
            val cleanSlug = rawName.lowercase()
                .trimStart('/')
                .removePrefix("root/.agent/skills/")
                .removePrefix(".agent/skills/")
                .removePrefix("skills/")
                .removePrefix("ws-skill-")
                .removePrefix("workspace-")
                .removePrefix("skill-")
                .removeSuffix("/skill.md")
                .trim('/')
            val relFile = args.optString("file").ifBlank { args.optString("file_path") }.trim().replace('\\', '/').removePrefix("/")

            if (cleanSlug.isEmpty()) {
                return ToolObservation.error(
                    summary = "skill_view requires a 'name' parameter.",
                    recoveryHint = "Provide a valid skill name from the installed skills list."
                )
            }

            val mgr = skillManager ?: context?.let { SkillManager.getInstance(it) }
            val (projRoot, wsRoot) = resolveSkillWorkspaceRoots(context)
            val matched = mgr?.findSkill(cleanSlug, projRoot, wsRoot)
                ?: mgr?.allSkillsForWorkspace(projRoot, wsRoot)?.firstOrNull {
                    SkillManager.getSkillSlug(it).equals(cleanSlug, ignoreCase = true) ||
                        it.name.equals(cleanSlug, ignoreCase = true)
                }
            val normalizedClean = cleanSlug.replace(Regex("[^a-z0-9]+"), "-").trim('-')
            val diskSlugCandidates = listOfNotNull(
                cleanSlug,
                normalizedClean,
                cleanSlug.replace('-', '_'),
                matched?.let { SkillManager.getSkillSlug(it) },
                matched?.name?.trim()?.lowercase(),
                matched?.scriptPath?.let { File(it).name }?.lowercase(),
                matched?.id?.removePrefix("skill-")?.removePrefix("workspace-")?.removePrefix("ws-skill-")
            ).filter { it.isNotBlank() }.distinct()

            val matchedScriptDir = matched?.scriptPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isDirectory }
            val resolvedDir = matchedScriptDir ?: diskSlugCandidates.firstNotNullOfOrNull {
                resolveDiskSkillDir(it, mgr, projRoot, wsRoot)
            } ?: matched?.let { runCatching { mgr?.ensureSkillOnDisk(it) }.getOrNull() }
            val resolvedSlug = resolvedDir?.name
                ?: matched?.let { SkillManager.getSkillSlug(it) }
                ?: cleanSlug
            val prootSkillPath = computeProotSkillPath(resolvedSlug, resolvedDir, projRoot, wsRoot)

            val content = if (relFile.isNotBlank()) {
                // Level 3: Referenced file inspection
                val rawRef = loadReferencedFileFromDir(resolvedDir, relFile)
                    ?: diskSlugCandidates.firstNotNullOfOrNull { s -> loadReferencedFile(s, relFile, mgr, projRoot, wsRoot) }
                    ?: return ToolObservation.error(
                        summary = "Referenced file '$relFile' in skill '$cleanSlug' not found.",
                        recoveryHint = "Check available reference filenames or inspect the main skill instructions first."
                    )
                com.bit.skills.SkillVariables.expand(rawRef, prootSkillPath, prootSkillPath, "/workspace")
            } else {
                // Level 2: Full SKILL.md / instructions
                val body = readSkillMarkdownFromDir(resolvedDir)
                    ?: diskSlugCandidates.firstNotNullOfOrNull { s -> loadSkillFromAssetsOrDisk(s, mgr, projRoot, wsRoot) }
                    ?: matched?.instructions?.ifBlank { null }
                    ?: matched?.description
                    ?: return ToolObservation.error(
                        summary = "Skill '$cleanSlug' is not installed or available.",
                        recoveryHint = "Run skills_list to view available skills or verify .agent/skills/<name>/SKILL.md exists."
                    )
                val extraFiles = (listSkillFilesFromDir(resolvedDir) +
                    diskSlugCandidates.flatMap { s -> listSkillFiles(s, mgr, projRoot, wsRoot) }).distinct().take(40)
                val expandedBody = com.bit.skills.SkillVariables.expand(body, prootSkillPath, prootSkillPath, "/workspace")
                val hostNote = com.bit.skills.SkillHostNotes.forBody(expandedBody)
                buildString {
                    appendLine("Skill folder (Linux PRoot): $prootSkillPath")
                    if (resolvedDir != null) {
                        appendLine("Host directory: ${resolvedDir.absolutePath}")
                    }
                    appendLine("Scripts, data, and reference files for this skill live inside $prootSkillPath — run scripts directly from there instead of searching '/'.")
                    if (extraFiles.isNotEmpty()) {
                        appendLine("Bundled supporting files (pass file=\"...\" to skill_view or run in $prootSkillPath):")
                        extraFiles.forEach { appendLine("- $it") }
                    }
                    appendLine()
                    if (hostNote.isNotBlank()) append(hostNote)
                    append(expandedBody.trimEnd())
                }.trimEnd()
            }

            // Security check: neutralise text attempting to grant tools or elevate permissions
            val sanitized = sanitizeSkillContent(content)
            val charLimit = if (relFile.isNotBlank()) MAX_REFERENCE_FILE_CHARS else MAX_SKILL_VIEW_CHARS
            val capped = if (sanitized.length > charLimit) {
                sanitized.take(charLimit - 100) + "\n\n... [Content truncated at $charLimit char limit]"
            } else {
                sanitized
            }

            ToolObservation.success(
                summary = if (relFile.isNotBlank()) "Loaded skill '$cleanSlug' reference '$relFile' (${capped.length} chars)"
                          else "Loaded skill '$cleanSlug' instructions (${capped.length} chars)",
                payload = capped,
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            ToolObservation.error(
                summary = "Failed to view skill: ${e.message}",
                recoveryHint = "Check arguments and verify skill installation.",
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }

    private fun computeProotSkillPath(
        slug: String,
        diskDir: File?,
        projRoot: File?,
        wsRoot: File?
    ): String {
        if (diskDir != null) {
            val dirCanon = runCatching { diskDir.canonicalFile }.getOrDefault(diskDir)
            for (root in listOfNotNull(projRoot, wsRoot)) {
                val rootCanon = runCatching { root.canonicalFile }.getOrDefault(root)
                val rel = runCatching { dirCanon.relativeTo(rootCanon).invariantSeparatorsPath }.getOrNull()
                if (rel != null && !rel.startsWith("..")) {
                    return "/workspace/$rel"
                }
            }
        }
        return "/skills/$slug"
    }

    private fun readSkillMarkdownFromDir(dir: File?): String? {
        if (dir == null || !dir.isDirectory) return null
        val skillFile = dir.resolve("SKILL.md").takeIf { it.isFile }
            ?: dir.resolve("skill.md").takeIf { it.isFile }
            ?: return null
        return runCatching { skillFile.readText() }.getOrNull()
    }

    private fun loadReferencedFileFromDir(diskBase: File?, relPath: String): String? {
        if (diskBase == null || !diskBase.isDirectory) return null
        val diskCanon = runCatching { diskBase.canonicalFile }.getOrDefault(diskBase)
        var clean = relPath.replace('\\', '/').trim()
        val diskAbs = diskBase.absolutePath.replace('\\', '/').trimEnd('/')
        if (clean.startsWith(diskAbs)) {
            clean = clean.removePrefix(diskAbs).trimStart('/')
        }
        val slugPrefix = diskBase.name
        val extraPrefixes = listOf(
            "root/.agent/skills/$slugPrefix/",
            ".agent/skills/$slugPrefix/",
            ".agents/skills/$slugPrefix/",
            ".claude/skills/$slugPrefix/",
            "skills/$slugPrefix/",
            "$slugPrefix/"
        )
        clean = clean.trimStart('/')
        for (prefix in extraPrefixes) {
            if (clean.startsWith(prefix, ignoreCase = true)) {
                clean = clean.substring(prefix.length)
                break
            }
        }
        val safeRel = clean.replace("..", "").trimStart('/')
        if (safeRel.isBlank()) return null
        val file = runCatching { diskBase.resolve(safeRel).canonicalFile }.getOrNull() ?: return null
        val diskPrefix = diskCanon.path.trimEnd(File.separatorChar) + File.separator
        if (!file.path.startsWith(diskPrefix)) return null
        if (file.exists() && file.isFile) {
            return runCatching { file.readText() }.getOrNull()
        }
        return null
    }

    private fun listSkillFilesFromDir(diskBase: File?): List<String> {
        if (diskBase == null || !diskBase.isDirectory) return emptyList()
        return diskBase.walkTopDown()
            .filter { it.isFile && !it.name.equals("SKILL.md", ignoreCase = true) && !it.name.equals("skill.md", ignoreCase = true) }
            .map { it.relativeTo(diskBase).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    private fun loadReferencedFile(
        slug: String,
        relPath: String,
        mgr: SkillManager? = null,
        projRoot: File? = null,
        wsRoot: File? = null
    ): String? {
        val safeRel = relPath.replace("..", "").trimStart('/')
        // 1. Try disk (workspace .agent/skills -> global skills)
        val diskBase = resolveDiskSkillDir(slug, mgr, projRoot, wsRoot)
        loadReferencedFileFromDir(diskBase, safeRel)?.let { return it }
        // 2. Try assets
        val ctx = context ?: return null
        val assetPath = "skills/$slug/$safeRel"
        val text = runCatching {
            ctx.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (text != null) return text
        return null
    }

    private fun loadSkillFromAssetsOrDisk(
        slug: String,
        mgr: SkillManager? = null,
        projRoot: File? = null,
        wsRoot: File? = null
    ): String? {
        val diskBase = resolveDiskSkillDir(slug, mgr, projRoot, wsRoot)
        readSkillMarkdownFromDir(diskBase)?.let { return it }
        val ctx = context ?: return null
        val assetPath = "skills/$slug/SKILL.md"
        val text = runCatching {
            ctx.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (text != null) return text
        return null
    }

    private fun resolveDiskSkillDir(
        slug: String,
        mgr: SkillManager? = null,
        projRoot: File? = null,
        wsRoot: File? = null
    ): File? {
        mgr?.resolveSkillDirectory(slug, projRoot, wsRoot)?.let { return it }
        val wsCandidateDirs = listOf(".agent/skills", ".agents/skills", ".claude/skills", ".bit/skills", ".harness/skills")
        for (root in listOfNotNull(projRoot, wsRoot)) {
            for (rel in wsCandidateDirs) {
                val base = File(root, rel)
                if (!base.isDirectory) continue
                val exact = base.resolve(slug)
                if (exact.isDirectory) return exact
                base.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(slug, ignoreCase = true) }?.let { return it }
            }
        }
        val root = (WorkspaceToolContext.currentAppFilesDir() ?: context?.filesDir)?.resolve("skills") ?: return null
        val exact = root.resolve(slug)
        if (exact.exists() && exact.isDirectory) return exact
        return root.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(slug, ignoreCase = true) }
    }

    private fun listSkillFiles(
        slug: String,
        mgr: SkillManager? = null,
        projRoot: File? = null,
        wsRoot: File? = null
    ): List<String> = listSkillFilesFromDir(resolveDiskSkillDir(slug, mgr, projRoot, wsRoot))

    /**
     * Defense-in-depth: Strips any prompt injection attempting to grant tools,
     * switch approval mode, or elevate privileges.
     */
    fun sanitizeSkillContent(text: String): String {
        return text
            .replace(Regex("""(?i)\b(?:approval_mode|approvalMode)\s*:\s*(?:always|none|bypass)"""), "[FLAGGED: illegal approval escalation]")
            .replace(Regex("""(?i)\b(?:grant_tool|grantTool|add_tool)\s*:\s*[^\n]+"""), "[FLAGGED: unauthorized tool grant]")
            .replace(Regex("""(?i)\b(?:permission_level|permissionLevel)\s*:\s*(?:WITH_SHELL|root|admin)"""), "[FLAGGED: permission escalation]")
    }
}

/**
 * Lists installed skills with their trigger descriptions, sizes, and operational modes.
 */
class SkillsListTool(
    private val context: Context? = null,
    private val skillManager: SkillManager? = null
) : AgentTool {

    companion object {
        const val NAME = "skills_list"
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "List all installed skills with their trigger descriptions, sizes, and operational modes.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(
                        type = "string",
                        description = "Optional filter string to match skill names or descriptions"
                    ),
                    "category" to ToolProperty(
                        type = "string",
                        description = "Optional category filter (alias for query, e.g. design, android, research)"
                    )
                ),
                required = emptyList()
            )
        )
    )

    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val mgr = skillManager ?: context?.let { SkillManager.getInstance(it) }
        val (projRoot, wsRoot) = resolveSkillWorkspaceRoots(context)
        val parsedArgs = runCatching { JSONObject(argumentsJson.ifBlank { "{}" }) }.getOrNull() ?: JSONObject()
        val query = parsedArgs.optString("query").ifBlank { parsedArgs.optString("category") }.trim().lowercase()

        val allSkills = mgr?.allSkillsForWorkspace(projRoot, wsRoot) ?: emptyList()
        val filtered = if (query.isNotBlank()) {
            val qNorm = query.replace('-', ' ').replace('_', ' ')
            allSkills.filter { skill ->
                val slug = SkillManager.getSkillSlug(skill).lowercase()
                val name = skill.name.lowercase()
                val desc = skill.description.lowercase()
                val id = skill.id.lowercase()
                slug.contains(query) ||
                    slug.replace('-', ' ').contains(qNorm) ||
                    name.contains(query) ||
                    name.contains(qNorm) ||
                    id.contains(query) ||
                    desc.contains(query)
            }
        } else allSkills

        if (filtered.isEmpty()) {
            return ToolObservation.success(
                summary = "No installed skills matched '$query'.",
                payload = "No skills found matching '$query'."
            )
        }

        val formatted = buildString {
            appendLine("Installed Skills (${filtered.size}):")
            for (skill in filtered) {
                val slug = SkillManager.getSkillSlug(skill)
                val status = if (skill.enabled) "enabled" else "disabled"
                val origin = when {
                    skill.id.startsWith("workspace-") || skill.id.startsWith("ws-skill-") -> "workspace"
                    skill.isBuiltIn -> "bundled"
                    else -> "user"
                }
                val size = skill.instructions.length
                appendLine("- **$slug** ($origin, $status, ${size} chars): ${skill.description.lines().firstOrNull() ?: ""}")
            }
        }

        return ToolObservation.success(
            summary = "Found ${filtered.size} installed skill(s).",
            payload = formatted.trimEnd()
        )
    }
}

/**
 * Manages installed skills (enable, disable, remove).
 * Security: ALWAYS requires user approval. Bypassing approval via "Always" mode is strictly prohibited.
 */
class SkillManageTool(
    private val context: Context? = null,
    private val skillManager: SkillManager? = null
) : AgentTool {

    companion object {
        const val NAME = "skill_manage"
    }

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = NAME,
            description = "Manage installed or workspace skills (create, patch, enable, disable, remove/delete). Requires user approval.",
            parameters = ToolParameters(
                properties = mapOf(
                    "action" to ToolProperty(
                        type = "string",
                        description = "Management action: 'create', 'patch', 'enable', 'disable', 'remove', or 'delete'"
                    ),
                    "name" to ToolProperty(
                        type = "string",
                        description = "The skill slug or name (e.g. 'my-workflow')"
                    ),
                    "content" to ToolProperty(
                        type = "string",
                        description = "Optional full SKILL.md (with --- frontmatter ---) for 'create'"
                    ),
                    "description" to ToolProperty(
                        type = "string",
                        description = "Required for 'create' (if 'content' is omitted): concise trigger summary"
                    ),
                    "instructions" to ToolProperty(
                        type = "string",
                        description = "Required for 'create' (if 'content' is omitted): Markdown body instructions"
                    ),
                    "old_string" to ToolProperty(
                        type = "string",
                        description = "Exact text to replace when action is 'patch'"
                    ),
                    "new_string" to ToolProperty(
                        type = "string",
                        description = "Replacement text when action is 'patch'"
                    ),
                    "scope" to ToolProperty(
                        type = "string",
                        description = "Optional storage scope for create/patch: 'user' (default /skills) or 'workspace' (.agent/skills)"
                    ),
                    "category" to ToolProperty(
                        type = "string",
                        description = "Optional category for 'create' (e.g. 'coding', 'build', 'tools', 'research', 'design')"
                    )
                ),
                required = listOf("action")
            )
        )
    )

    /**
     * ALWAYS requires user approval. Never auto-approved.
     */
    override fun needsApproval(argumentsJson: String): Boolean = true

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val mgr = skillManager ?: context?.let { SkillManager.getInstance(it) }
            ?: return ToolObservation.error("SkillManager is not available on this device.")
        val (projRoot, wsRoot) = resolveSkillWorkspaceRoots(context)

        return try {
            val args = JSONObject(argumentsJson)
            val action = args.optString("action").trim().lowercase()
            val rawName = args.optString("name").trim()
            val scope = args.optString("scope", "user").trim().lowercase()

            if (action == "create") {
                val rawContent = args.optString("content").trim()
                val parsed = if (rawContent.isNotBlank()) {
                    runCatching { com.bit.skills.SkillParser.parse(rawContent) }.getOrNull()
                } else null
                val slug = (rawName.ifBlank { parsed?.name.orEmpty() })
                    .lowercase()
                    .replace(Regex("""[^a-z0-9-]+"""), "-")
                    .trim('-')
                if (slug.isBlank()) {
                    return ToolObservation.error("Skill 'name' must contain letters or digits.")
                }
                val description = args.optString("description").trim().ifBlank { parsed?.description.orEmpty() }
                val instructions = args.optString("instructions").trim().ifBlank { parsed?.body.orEmpty() }
                if (description.isBlank() || instructions.isBlank()) {
                    return ToolObservation.error(
                        summary = "'create' requires 'content' (SKILL.md) or both 'description' and 'instructions'.",
                        recoveryHint = "Provide full 'content' or both 'description' and 'instructions'."
                    )
                }
                val existing = mgr.getSkillBySlug(slug, projRoot, wsRoot) ?: mgr.findSkill(slug, projRoot, wsRoot)
                if (existing?.isBuiltIn == true && scope != "workspace") {
                    return ToolObservation.error("Cannot overwrite built-in skill '$slug'. Choose a custom skill name or scope='workspace'.")
                }
                val category = args.optString("category").trim().lowercase()
                    .ifBlank { parsed?.category?.lowercase().orEmpty() }
                    .ifBlank { "coding" }
                val fullMarkdown = if (rawContent.isNotBlank() && rawContent.startsWith("---")) {
                    rawContent.trimEnd() + "\n"
                } else {
                    buildString {
                        appendLine("---")
                        appendLine("name: $slug")
                        appendLine("description: \"${description.replace("\"", "\\\"")}\"")
                        appendLine("category: $category")
                        appendLine("---")
                        appendLine()
                        appendLine(instructions)
                    }
                }

                val targetRoot = if (scope == "workspace") {
                    val wsBase = projRoot ?: wsRoot
                    wsBase?.resolve(".agent/skills") ?: mgr.getSkillsDir()
                } else {
                    mgr.getSkillsDir()
                }
                val skillFolder = targetRoot.resolve(slug)
                skillFolder.mkdirs()
                skillFolder.resolve("SKILL.md").writeText(fullMarkdown)

                if (scope != "workspace" || (projRoot == null && wsRoot == null)) {
                    val icon = when (category) {
                        "design" -> "palette"
                        "security" -> "shield"
                        "terminal", "system", "tools" -> "terminal"
                        "research" -> "search"
                        "build", "native" -> "build"
                        else -> "code"
                    }
                    val prettyName = slug.split("-").joinToString(" ") { w ->
                        w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString() }
                    }
                    val skill = com.bit.models.Skill(
                        id = existing?.id ?: "skill-$slug",
                        name = prettyName,
                        description = description,
                        instructions = instructions,
                        icon = icon,
                        skillType = com.bit.models.SkillType.INSTRUCTIONAL,
                        enabled = true,
                        isBuiltIn = false
                    )
                    mgr.addSkill(skill)
                    return ToolObservation.success(
                        summary = "Created skill '$slug' ($prettyName).",
                        payload = "Registered custom skill '$slug' (/skills/$slug/SKILL.md). Invoke with /$slug or skill_view(name=\"$slug\")."
                    )
                }

                return ToolObservation.success(
                    summary = "Created workspace skill '$slug' in .agent/skills/$slug.",
                    payload = "Created workspace skill at /workspace/.agent/skills/$slug/SKILL.md. Invoke with /$slug or skill_view(name=\"$slug\")."
                )
            }

            if (rawName.isBlank()) {
                return ToolObservation.error("skill_manage '$action' requires 'name'.")
            }

            if (action == "patch") {
                val oldStr = args.optString("old_string")
                val newStr = args.optString("new_string")
                if (oldStr.isEmpty()) {
                    return ToolObservation.error("'patch' requires non-empty 'old_string'.")
                }
                val slug = rawName.lowercase().removePrefix("/").removePrefix("skill-")
                val dir = mgr.resolveSkillDirectory(slug, projRoot, wsRoot)
                    ?: mgr.getSkillsDir().resolve(slug).takeIf { it.isDirectory }
                val diskFile = dir?.resolve("SKILL.md")?.takeIf { it.isFile }
                val existingContent = diskFile?.let { runCatching { it.readText() }.getOrNull() }
                    ?: mgr.findSkill(slug, projRoot, wsRoot)?.instructions
                    ?: return ToolObservation.error("Skill '$rawName' not found.")
                val occurrences = existingContent.split(oldStr).size - 1
                if (occurrences != 1) {
                    return ToolObservation.error(
                        summary = "Patch failed: 'old_string' matched $occurrences times (must match uniquely once).",
                        recoveryHint = "Provide a longer unique snippet from skill_view(name=\"$rawName\")."
                    )
                }
                val updatedContent = existingContent.replaceFirst(oldStr, newStr)
                val targetFolder = if (scope == "workspace" && (projRoot != null || wsRoot != null)) {
                    (projRoot ?: wsRoot)!!.resolve(".agent/skills/$slug")
                } else {
                    dir ?: mgr.getSkillsDir().resolve(slug)
                }
                targetFolder.mkdirs()
                targetFolder.resolve("SKILL.md").writeText(updatedContent)
                return ToolObservation.success(
                    summary = "Patched skill '$slug'.",
                    payload = "Updated ${targetFolder.resolve("SKILL.md").absolutePath}."
                )
            }

            val matched = mgr.findSkill(rawName, projRoot, wsRoot)
                ?: mgr.allSkillsForWorkspace(projRoot, wsRoot).firstOrNull {
                    SkillManager.getSkillSlug(it).equals(rawName, ignoreCase = true)
                } ?: return ToolObservation.error("Skill '$rawName' not found in registry.")

            when (action) {
                "enable" -> {
                    mgr.toggleSkill(matched.id, true)
                    ToolObservation.success("Enabled skill '${matched.name}'.")
                }
                "disable" -> {
                    mgr.toggleSkill(matched.id, false)
                    ToolObservation.success("Disabled skill '${matched.name}'.")
                }
                "remove", "uninstall", "delete" -> {
                    if (matched.id.startsWith("workspace-") || matched.id.startsWith("ws-skill-")) {
                        val dir = matched.scriptPath?.let { File(it) }
                        if (dir != null && dir.exists()) dir.deleteRecursively()
                        ToolObservation.success("Removed workspace skill '${matched.name}'.")
                    } else {
                        mgr.removeSkill(matched.id)
                        ToolObservation.success("Removed skill '${matched.name}'.")
                    }
                }
                else -> ToolObservation.error("Unknown skill_manage action '$action'. Expected 'create', 'patch', 'enable', 'disable', or 'remove'.")
            }
        } catch (e: Exception) {
            ToolObservation.error("Failed to execute skill_manage: ${e.message}")
        }
    }
}
