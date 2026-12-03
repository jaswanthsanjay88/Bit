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
        const val MAX_SKILL_VIEW_CHARS = 4000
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
            val rawName = args.optString("name").trim()
            val cleanSlug = rawName.lowercase().removePrefix("skill-").removePrefix("/")
            val relFile = args.optString("file").ifBlank { args.optString("file_path") }.trim().removePrefix("/")

            if (cleanSlug.isEmpty()) {
                return ToolObservation.error(
                    summary = "skill_view requires a 'name' parameter.",
                    recoveryHint = "Provide a valid skill name from the installed skills list."
                )
            }

            val mgr = skillManager ?: context?.let { SkillManager.getInstance(it) }
            val matched = mgr?.findSkill(cleanSlug) ?: mgr?.skills?.value?.firstOrNull {
                SkillManager.getSkillSlug(it).equals(cleanSlug, ignoreCase = true) ||
                it.name.equals(cleanSlug, ignoreCase = true)
            }
            val diskSlugCandidates = listOfNotNull(
                cleanSlug,
                matched?.let { SkillManager.getSkillSlug(it) },
                matched?.id?.removePrefix("skill-")
            ).distinct()

            val resolvedSlug = diskSlugCandidates.firstOrNull { resolveDiskSkillDir(it) != null }
                ?: matched?.let { SkillManager.getSkillSlug(it) }
                ?: cleanSlug
            val prootSkillPath = "/skills/$resolvedSlug"

            val content = if (relFile.isNotBlank()) {
                // Level 3: Referenced file inspection
                val rawRef = diskSlugCandidates.firstNotNullOfOrNull { s -> loadReferencedFile(s, relFile) }
                    ?: return ToolObservation.error(
                        summary = "Referenced file '$relFile' in skill '$cleanSlug' not found.",
                        recoveryHint = "Check available reference filenames or inspect the main skill instructions first."
                    )
                com.bit.skills.SkillVariables.expand(rawRef, prootSkillPath, prootSkillPath, "/workspace")
            } else {
                // Level 2: Full SKILL.md / instructions (AndroidHarness header-first layout)
                val body = diskSlugCandidates.firstNotNullOfOrNull { s -> loadSkillFromAssetsOrDisk(s) }
                    ?: matched?.instructions?.ifBlank { null }
                    ?: matched?.description
                    ?: return ToolObservation.error(
                        summary = "Skill '$cleanSlug' is not installed or available.",
                        recoveryHint = "Run skills_list to view available skills."
                    )
                val extraFiles = diskSlugCandidates.flatMap { s -> listSkillFiles(s) }.distinct().take(40)
                val expandedBody = com.bit.skills.SkillVariables.expand(body, prootSkillPath, prootSkillPath, "/workspace")
                val hostNote = com.bit.skills.SkillHostNotes.forBody(expandedBody)
                buildString {
                    appendLine("Skill folder (Linux PRoot): $prootSkillPath")
                    val diskDir = resolveDiskSkillDir(resolvedSlug)
                    if (diskDir != null) {
                        appendLine("Host directory: ${diskDir.absolutePath}")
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
            val capped = if (sanitized.length > MAX_SKILL_VIEW_CHARS) {
                sanitized.take(MAX_SKILL_VIEW_CHARS - 100) + "\n\n... [Content truncated at ${MAX_SKILL_VIEW_CHARS} char limit]"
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

    private fun loadReferencedFile(slug: String, relPath: String): String? {
        val safeRel = relPath.replace("..", "").trimStart('/')
        // 1. Try disk (case-insensitive / alias safe)
        val diskBase = resolveDiskSkillDir(slug)
        if (diskBase != null) {
            val file = diskBase.resolve(safeRel)
            if (file.exists() && file.isFile) {
                return runCatching { file.readText() }.getOrNull()
            }
        }
        // 2. Try assets
        val ctx = context ?: return null
        val assetPath = "skills/$slug/$safeRel"
        val text = runCatching {
            ctx.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (text != null) return text
        return null
    }

    private fun loadSkillFromAssetsOrDisk(slug: String): String? {
        val diskBase = resolveDiskSkillDir(slug)
        if (diskBase != null) {
            val skillFile = diskBase.resolve("SKILL.md")
            if (skillFile.exists() && skillFile.isFile) {
                return runCatching { skillFile.readText() }.getOrNull()
            }
        }
        val ctx = context ?: return null
        val assetPath = "skills/$slug/SKILL.md"
        val text = runCatching {
            ctx.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (text != null) return text
        return null
    }

    private fun resolveDiskSkillDir(slug: String): File? {
        val root = context?.filesDir?.resolve("skills") ?: return null
        val exact = root.resolve(slug)
        if (exact.exists() && exact.isDirectory) return exact
        return root.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(slug, ignoreCase = true) }
    }

    private fun listSkillFiles(slug: String): List<String> {
        val diskBase = resolveDiskSkillDir(slug) ?: return emptyList()
        return diskBase.walkTopDown()
            .filter { it.isFile && !it.name.equals("SKILL.md", ignoreCase = true) && !it.name.equals("skill.md", ignoreCase = true) }
            .map { it.relativeTo(diskBase).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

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
                    )
                ),
                required = emptyList()
            )
        )
    )

    override fun needsApproval(argumentsJson: String): Boolean = false

    override suspend fun execute(argumentsJson: String): ToolObservation {
        val mgr = skillManager ?: context?.let { SkillManager.getInstance(it) }
        val query = try {
            JSONObject(argumentsJson.ifBlank { "{}" }).optString("query").trim().lowercase()
        } catch (_: Exception) { "" }

        val allSkills = mgr?.skills?.value.orEmpty()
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
                payload = "No skills installed."
            )
        }

        val formatted = buildString {
            appendLine("Installed Skills (${filtered.size}):")
            for (skill in filtered) {
                val slug = SkillManager.getSkillSlug(skill)
                val status = if (skill.enabled) "enabled" else "disabled"
                val size = skill.instructions.length
                appendLine("- **$slug** ($status, ${size} chars): ${skill.description.lines().firstOrNull() ?: ""}")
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
            description = "Manage installed skills (create, enable, disable, remove). Requires user approval.",
            parameters = ToolParameters(
                properties = mapOf(
                    "action" to ToolProperty(
                        type = "string",
                        description = "Management action to perform: 'create', 'enable', 'disable', 'remove'"
                    ),
                    "name" to ToolProperty(
                        type = "string",
                        description = "The skill slug or name (e.g. 'my-workflow')"
                    ),
                    "description" to ToolProperty(
                        type = "string",
                        description = "Required for 'create': concise trigger summary explaining what the skill does and when to use it"
                    ),
                    "instructions" to ToolProperty(
                        type = "string",
                        description = "Required for 'create': Markdown body instructions for the skill"
                    ),
                    "category" to ToolProperty(
                        type = "string",
                        description = "Optional category for 'create' (e.g. 'coding', 'build', 'tools', 'research', 'design')"
                    )
                ),
                required = listOf("action", "name")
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

        return try {
            val args = JSONObject(argumentsJson)
            val action = args.optString("action").trim().lowercase()
            val name = args.optString("name").trim()

            if (action == "create") {
                val slug = name.lowercase()
                    .replace(Regex("""[^a-z0-9-]+"""), "-")
                    .trim('-')
                if (slug.isBlank()) {
                    return ToolObservation.error("Skill 'name' must contain letters or digits.")
                }
                val description = args.optString("description").trim()
                val instructions = args.optString("instructions").trim()
                if (description.isBlank() || instructions.isBlank()) {
                    return ToolObservation.error(
                        summary = "'create' requires both 'description' and 'instructions'.",
                        recoveryHint = "Provide concise trigger 'description' and Markdown 'instructions'."
                    )
                }
                val existing = mgr.getSkillBySlug(slug) ?: mgr.findSkill(slug)
                if (existing?.isBuiltIn == true) {
                    return ToolObservation.error("Cannot overwrite built-in skill '$slug'. Choose a custom skill name.")
                }
                val category = args.optString("category", "coding").trim().lowercase()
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
                runCatching {
                    val skillFolder = mgr.getSkillsDir().resolve(slug)
                    skillFolder.mkdirs()
                    skillFolder.resolve("SKILL.md").writeText(
                        buildString {
                            appendLine("---")
                            appendLine("name: $slug")
                            appendLine("description: \"${description.replace("\"", "\\\"")}\"")
                            appendLine("category: $category")
                            appendLine("---")
                            appendLine()
                            appendLine(instructions)
                        }
                    )
                }
                return ToolObservation.success(
                    summary = "Created skill '$slug' ($prettyName).",
                    payload = "Registered custom skill '$slug' (/skills/$slug/SKILL.md). Invoke with /$slug or skill_view(name=\"$slug\")."
                )
            }

            val matched = mgr.findSkill(name) ?: mgr.skills.value.firstOrNull {
                SkillManager.getSkillSlug(it).equals(name, ignoreCase = true)
            } ?: return ToolObservation.error("Skill '$name' not found in registry.")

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
                    mgr.removeSkill(matched.id)
                    ToolObservation.success("Removed skill '${matched.name}'.")
                }
                else -> ToolObservation.error("Unknown skill_manage action '$action'. Expected 'create', 'enable', 'disable', or 'remove'.")
            }
        } catch (e: Exception) {
            ToolObservation.error("Failed to execute skill_manage: ${e.message}")
        }
    }
}
