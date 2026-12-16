package com.bit.skills

import android.content.Context
import android.util.Log
import com.bit.models.Skill
import com.bit.models.SkillType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SkillManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("bit_skills_store", Context.MODE_PRIVATE)

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private val _skills = MutableStateFlow<List<Skill>>(loadSavedSkills())
    val skills: StateFlow<List<Skill>> = _skills.asStateFlow()

    init {
        instance = this
        scope.launch {
            syncBundledSkillsToDisk()
        }
    }

    companion object {
        private const val TAG = "SkillManager"
        private const val KEY_SKILLS_JSON = "skills_json"

        @Volatile
        private var instance: SkillManager? = null

        fun getInstance(context: Context): SkillManager {
            return instance ?: synchronized(this) {
                instance ?: SkillManager(context.applicationContext).also { instance = it }
            }
        }

        fun getSkillSlug(skill: Skill): String {
            return skill.name.lowercase()
                .replace(Regex("""[^a-z0-9]+"""), "-")
                .trim('-')
                .ifBlank { skill.id.take(8) }
        }

        val DEFAULT_BUILTIN_SKILLS = listOf(
            Skill(
                id = "skill-android-build",
                name = "android-build",
                description = "Assemble, test, and package Android projects with Gradle and diagnose compilation failures.",
                instructions = """
# Android Build & Gradle Engineering Guide

## When to Use
- Compiling, assembling, and packaging Android debug/release APKs or Android App Bundles (`.aab`).
- Running Android unit test suites (`./gradlew testDebugUnitTest`) and integration tests.
- Diagnosing Gradle dependency resolution failures, KSP symbol processing errors, and Kotlin compiler mismatches.
- Inspecting generated build artifacts in `app/build/outputs/apk/debug/` or `app/build/reports/tests/`.

## When NOT to Use
- Non-Android projects (use the relevant toolchain or `project-setup`).
- Modifying project dependencies without inspecting `gradle/libs.versions.toml` or `build.gradle.kts`.

## Step-by-Step Procedure
1. Check JDK compatibility: JDK 17 or JDK 21 required for AGP 8+. Run `./gradlew -version` via `shell` tool.
2. Run compilation first before packaging: `./gradlew :app:compileDebugKotlin` or `./gradlew :app:testDebugUnitTest --tests "com.bit.ClassName"`.
3. If build fails, inspect error message, file name, line number, and unresolved references.
4. Apply minimal surgical fixes using `edit_file` or `multi_edit`. Never rewrite entire files unless corrupted.
5. Re-run targeted task to confirm exit code 0.

## Exact Commands for this Environment
- Environment paths: Workspace root is `/workspace` (or project root `/workspace/<project_name>`).
- Gradlew executable: `./gradlew` in workspace root.
- Tools to use: `read_file`, `edit_file`, `multi_edit`, `shell`.
- Approval implications: Read-only checks run immediately; modifying build scripts or mutating shell commands requires user approval under `ASK_EVERY_TIME`.
                """.trimIndent(),
                icon = "build",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            ),
            Skill(
                id = "skill-project-setup",
                name = "project-setup",
                description = "Initialize new workspaces, repository directory structures, dependency manifests, and config files.",
                instructions = """
# Project Setup & Workspace Initialization Guide

## When to Use
- Initializing a fresh project workspace, subproject, or microservice module.
- Generating standard scaffold manifests: `build.gradle.kts`, `package.json`, `pyproject.toml`, `CMakeLists.txt`, `Cargo.toml`.
- Creating directory hierarchies and scaffolding initial `.gitignore`, `README.md`, and `AGENTS.md` instructions.
- Establishing linting, formatting, and test configurations for a new codebase.

## When NOT to Use
- Modifying already established architectures without user request.
- Overwriting existing project configuration files that contain active user customizations.

## Step-by-Step Procedure
1. Inspect target directory layout using `list_dir` or `search_files`.
2. Create standard directory hierarchy using `create_dir`.
3. Scaffold `.gitignore` appropriate for the stack using `write_file`.
4. Create foundational project documentation: `README.md` and `AGENTS.md` (defining architecture and coding rules).
5. Write build manifests (`build.gradle.kts` / `package.json` / `pyproject.toml`).
6. Run initial smoke build or dry-run test command via `shell`.

## Exact Commands for this Environment
- Environment paths: Base workspace `/workspace`, tool binaries `/usr/local/bin`, `/bin`.
- Tools to use: `create_dir`, `write_file`, `list_dir`, `shell`.
- Approval implications: File/folder creation prompts for approval in `ASK_EVERY_TIME` mode. Under `PLAN_ACT_VERIFY`, create operations proceed following plan confirmation.
                """.trimIndent(),
                icon = "create_new_folder",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            ),
            Skill(
                id = "skill-git-workflow",
                name = "git-workflow",
                description = "Branch, commit, diff, merge, and inspect git history with atomic commits and clean messages.",
                instructions = """
# Git Workflow & Version Control Guide

## When to Use
- Checking working tree status (`git status`) and reviewing unstaged/staged diffs (`git diff`).
- Creating atomic conventional commits (`feat:`, `fix:`, `refactor:`, `test:`, `docs:`).
- Creating, switching, and merging branches (`git checkout -b <branch>`, `git merge`).
- Inspecting commit history and log graphs (`git log --oneline -n 10`).
- Resolving merge conflicts cleanly without dropping code.

## When NOT to Use
- Running force pushes (`git push --force`) or destructive rebases unless explicitly directed by the user.
- Committing temporary artifacts, build directories, IDE files, or credential secrets.

## Step-by-Step Procedure
1. Call `git_status` or run `git status -s` via `shell` to identify modified, added, and untracked files.
2. Call `git_diff` to review exact hunk changes. Verify no unintended files or secrets are included.
3. Stage relevant files with `git add <file>`. Formulate commit message conforming to Conventional Commits: `<type>(<scope>): <short imperative description>`.
4. Execute commit using `git_commit` or `git commit -m "..."`.
5. Check `git status` to verify working tree is clean for staged items.

## Exact Commands for this Environment
- Environment paths: PRoot repository root `/workspace`.
- Tools to use: `git_status`, `git_diff`, `git_log`, `git_commit`, `shell`.
- Approval implications: `git_status`, `git_diff`, `git_log` execute without approval. Mutating git actions prompt for approval in `ASK_EVERY_TIME` mode.
                """.trimIndent(),
                icon = "source",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            ),
            Skill(
                id = "skill-debugging",
                name = "debugging",
                description = "Investigate root causes, analyze stack traces, inspect logcat, and construct regression tests.",
                instructions = """
# Debugging & Root-Cause Analysis Guide

## When to Use
- Investigating application crashes, `NullPointerException`, `IndexOutOfBoundsException`, or UI freezes.
- Analyzing Android logcat logs (`adb logcat`), crash reports, and stack traces.
- Diagnosing failing unit tests, regression defects, and unexpected runtime states.
- Tracing data flow across ViewModel, Repository, Room database, and network layers.

## When NOT to Use
- Blindly guessing and applying random changes without reproducing the failure first.
- Modifying test assertions to hide failures rather than fixing underlying bugs.

## Step-by-Step Procedure
1. Collect exact exception type, message, and full stack trace from logcat or test runner output. Note exact file path and line number of the origin call.
2. Open source file at failing line using `read_file` (viewing 20 lines before and after). Check input parameters, nullability constraints, and state transitions.
3. State concrete root-cause hypothesis before making any code change.
4. Locate existing test suite or write a minimal reproduction test in `src/test/`. Run test to observe failure (RED).
5. Apply minimal fix using `edit_file`. Re-run test to confirm fix passes (GREEN). Verify surrounding tests still pass.

## Exact Commands for this Environment
- Environment paths: Project source directory `/workspace/app/src/main/` and test directory `/workspace/app/src/test/`.
- Tools to use: `read_file`, `grep`, `edit_file`, `shell`.
- Approval implications: Read-only inspection runs immediately. Edits and test executions prompt for approval in `ASK_EVERY_TIME` mode.
                """.trimIndent(),
                icon = "bug_report",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            ),
            Skill(
                id = "skill-web-research",
                name = "web-research",
                description = "Search live web documentation, retrieve web page text, and cross-reference authoritative sources.",
                instructions = """
# Web Research & Temporal Fact Retrieval Guide

## When to Use
- Querying up-to-date documentation, API references, library versions, and change logs.
- Answering queries about live or temporal events (news, current prices, today's date, release notes).
- Fetching full web page content, API specs, or RFC documents via `web_fetch`.
- Verifying deprecation notices and migration paths for newer library versions.

## When NOT to Use
- Answering queries completely covered by local workspace source code (use `grep` or `read_file` instead).
- Accessing credentialed or authenticated private web pages without user authorization.

## Step-by-Step Procedure
1. Create focused search query with essential technical keywords and year/version.
2. Call `web_search` with the formulated query. Inspect returned snippets, titles, dates, and source URLs.
3. For detailed API specs, code snippets, or long articles, call `web_fetch` on the best URL.
4. Synthesize concise answer directly addressing the user request. Include citations with full URLs and published dates for all external facts.

## Exact Commands for this Environment
- Tools to use: `web_search`, `web_fetch`, `get_time`.
- Approval implications: Web search and fetch operations are read-only network queries and execute without blocking user approval.
                """.trimIndent(),
                icon = "travel_explore",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            ),
            Skill(
                id = "skill-code-review",
                name = "code-review",
                description = "Audit code for memory safety, immutability, security vulnerabilities, and adherence to clean architecture.",
                instructions = """
# Code Review & Quality Assurance Guide

## When to Use
- Reviewing Git diffs, staged commits, or pull requests before merging.
- Auditing code changes for architectural violations, thread safety bugs, or memory leaks.
- Enforcing security best practices: input validation, SQL injection prevention, safe file path resolution, and no hardcoded secrets.
- Verifying code quality requirements: immutability, small functions (<50 lines), and 80%+ test coverage.

## When NOT to Use
- Formatting-only checks that can be handled automatically by linters / spotless / ktlint.
- Rewriting code wholesale when an advisory note or small patch is sufficient.

## Step-by-Step Procedure
1. Inspect changes using `git_diff` or reading modified files via `read_file`. Identify touched modules, classes, and public interfaces.
2. Quality checklist audit: Immutability (immutable models and collections), Security (input boundaries, path traversal guards), Architecture (clean layer separation), Error Handling (no silent swallows).
3. Classify findings into CRITICAL (must fix before shipping), WARNING (potential risk), and SUGGESTION (readability/idiom).
4. Provide concrete replacement snippets for each finding.

## Exact Commands for this Environment
- Tools to use: `git_diff`, `read_file`, `grep`.
- Approval implications: Code review is an analysis operation using read-only tools and runs without approval prompts.
                """.trimIndent(),
                icon = "rate_review",
                skillType = SkillType.INSTRUCTIONAL,
                enabled = true,
                isBuiltIn = true
            )
        )
    }

    fun loadBundledSkillsFromAssets(): List<Skill> {
        val assetManager = context.assets
        val entries = runCatching { assetManager.list("skills") }.getOrNull().orEmpty()
        val list = mutableListOf<Skill>()
        for (entry in entries) {
            val skillMd = runCatching {
                assetManager.open("skills/$entry/SKILL.md").bufferedReader().use { it.readText() }
            }.getOrNull() ?: continue
            val parsed = runCatching { SkillParser.parse(skillMd) }.getOrNull() ?: continue
            val slug = parsed.name
            val prettyName = slug.split("-").joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(java.util.Locale.ROOT) else it.toString() }
            }
            val parsedTools = parseFrontmatterTools(parsed.fields)
            list.add(
                Skill(
                    id = "skill-$slug",
                    name = prettyName,
                    description = parsed.description,
                    instructions = parsed.body,
                    icon = when (parsed.category.lowercase()) {
                        "design" -> "palette"
                        "security" -> "shield"
                        "terminal", "system", "tools", "environment" -> "terminal"
                        "research" -> "search"
                        "native" -> "build"
                        "web" -> "code"
                        "mobile" -> "devices"
                        "machine-learning" -> "biotech"
                        else -> "code"
                    },
                    skillType = if (slug == "workspace-shell" || slug == "mcp-integration") SkillType.EXECUTABLE else SkillType.INSTRUCTIONAL,
                    requiresWorkspace = slug == "workspace-shell" || slug == "mcp-integration",
                    requiredPermissions = if (slug == "workspace-shell") listOf("terminal", "filesystem") else emptyList(),
                    tools = if (parsedTools.isNotEmpty()) parsedTools else if (slug == "workspace-shell" || slug == "mcp-integration") listOf("workspace_shell") else emptyList(),
                    enabled = true,
                    isBuiltIn = true
                )
            )
        }
        return if (list.isNotEmpty()) list else DEFAULT_BUILTIN_SKILLS
    }

    private fun loadSavedSkills(): List<Skill> {
        val bundled = loadBundledSkillsFromAssets()
        val rawJson = prefs.getString(KEY_SKILLS_JSON, null)
        if (rawJson.isNullOrBlank()) {
            return bundled
        }

        return try {
            val arr = JSONArray(rawJson)
            val list = mutableListOf<Skill>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val name = obj.optString("name")
                // Exclude removed calculator skill
                if (id == "skill-calculator" || name.contains("calculator", ignoreCase = true)) {
                    continue
                }
                val typeStr = obj.optString("skillType", "INSTRUCTIONAL")
                val skillType = try {
                    com.bit.models.SkillType.valueOf(typeStr)
                } catch (_: Exception) {
                    com.bit.models.SkillType.INSTRUCTIONAL
                }
                val requiresWorkspace = obj.optBoolean("requiresWorkspace", false)
                val scriptPath = if (obj.has("scriptPath") && !obj.isNull("scriptPath")) obj.optString("scriptPath") else null
                val permsJson = obj.optJSONArray("requiredPermissions")
                val requiredPermissions = mutableListOf<String>()
                if (permsJson != null) {
                    for (p in 0 until permsJson.length()) {
                        val perm = permsJson.optString(p)
                        if (perm.isNotBlank()) requiredPermissions.add(perm)
                    }
                }
                val toolsJson = obj.optJSONArray("tools")
                val tools = mutableListOf<String>()
                if (toolsJson != null) {
                    for (t in 0 until toolsJson.length()) {
                        val tn = toolsJson.optString(t)
                        if (tn.isNotBlank()) tools.add(tn)
                    }
                }

                list.add(
                    Skill(
                        id = id,
                        name = name,
                        description = obj.optString("description"),
                        instructions = obj.optString("instructions"),
                        icon = obj.optString("icon", "sparkles"),
                        skillType = skillType,
                        requiresWorkspace = requiresWorkspace,
                        requiredPermissions = requiredPermissions,
                        tools = tools,
                        scriptPath = scriptPath,
                        enabled = obj.optBoolean("enabled", true),
                        isBuiltIn = obj.optBoolean("isBuiltIn", false),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
            }

            // Sync bundled skills: update built-ins with latest assets, preserve user enabled toggle
            // Prune any legacy built-in skills that were deleted from assets
            val bundledSlugs = bundled.map { getSkillSlug(it) }.toSet()
            val initialCount = list.size
            list.removeAll { it.isBuiltIn && !bundledSlugs.contains(getSkillSlug(it)) }
            var addedAny = (list.size != initialCount)

            for (bSkill in bundled) {
                val bSlug = getSkillSlug(bSkill)
                val index = list.indexOfFirst { getSkillSlug(it) == bSlug }
                if (index != -1) {
                    val existing = list[index]
                    if (existing.isBuiltIn && (existing.instructions != bSkill.instructions || existing.description != bSkill.description)) {
                        list[index] = existing.copy(
                            instructions = bSkill.instructions,
                            description = bSkill.description,
                            icon = bSkill.icon,
                            skillType = bSkill.skillType,
                            requiresWorkspace = bSkill.requiresWorkspace,
                            requiredPermissions = bSkill.requiredPermissions,
                            tools = bSkill.tools
                        )
                        addedAny = true
                    }
                } else {
                    list.add(bSkill)
                    addedAny = true
                }
            }

            val distinctList = list.distinctBy { it.id }
            if (addedAny || distinctList.size != list.size) {
                persistSkills(distinctList)
            }
            if (distinctList.isEmpty()) bundled.distinctBy { it.id } else distinctList
        } catch (e: Exception) {
            Log.e(TAG, "Error loading saved skills", e)
            bundled.distinctBy { it.id }
        }
    }

    private fun persistSkills(list: List<Skill>) {
        try {
            val safeList = list.distinctBy { it.id }
            val arr = JSONArray()
            for (s in safeList) {
                arr.put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("description", s.description)
                    put("instructions", s.instructions)
                    put("icon", s.icon ?: "sparkles")
                    put("skillType", s.skillType.name)
                    put("requiresWorkspace", s.requiresWorkspace)
                    put("requiredPermissions", JSONArray(s.requiredPermissions))
                    put("tools", JSONArray(s.tools))
                    if (s.scriptPath != null) {
                        put("scriptPath", s.scriptPath)
                    }
                    put("enabled", s.enabled)
                    put("isBuiltIn", s.isBuiltIn)
                    put("createdAt", s.createdAt)
                })
            }
            prefs.edit().putString(KEY_SKILLS_JSON, arr.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error persisting skills", e)
        }
    }

    /**
     * Synchronous in-memory update on caller thread.
     * Disk persistence is fire-and-forget on background IO.
     */
    fun setOrderedSkills(newOrder: List<Skill>) {
        val distinctOrder = newOrder.distinctBy { it.id }
        _skills.value = distinctOrder
        scope.launch {
            persistSkills(distinctOrder)
        }
    }

    fun ensureSkillOnDisk(skill: Skill): java.io.File {
        val scriptDir = skill.scriptPath?.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        if (scriptDir != null && scriptDir.isDirectory && hasSkillMarkdown(scriptDir)) {
            return scriptDir
        }
        val slug = getSkillSlug(skill)
        val skillFolder = getSkillsDir().resolve(slug)
        if (!skillFolder.exists()) skillFolder.mkdirs()
        runCatching {
            val bundledSub = context.assets.list("skills/$slug")
            if (!bundledSub.isNullOrEmpty()) {
                copyAssetFolderRecursively("skills/$slug", skillFolder)
            }
        }
        val skillFile = java.io.File(skillFolder, "SKILL.md")
        if (!skillFile.exists() || skillFile.length() == 0L || skill.isBuiltIn) {
            val body = skill.instructions.ifBlank { skill.description.ifBlank { skill.name } }
            val content = buildString {
                appendLine("---")
                appendLine("name: $slug")
                appendLine("description: \"${skill.description.replace("\"", "\\\"")}\"")
                appendLine("category: ${skill.skillType.name.lowercase()}")
                appendLine("---")
                appendLine()
                appendLine(body)
            }
            skillFile.writeText(content)
        }
        return skillFolder
    }

    fun addSkill(skill: Skill) {
        val current = _skills.value
        val existingIndex = current.indexOfFirst { it.id == skill.id }
        val updated = if (existingIndex >= 0) {
            current.toMutableList().apply { set(existingIndex, skill) }
        } else {
            current + skill
        }
        _skills.value = updated
        runCatching { ensureSkillOnDisk(skill) }.onFailure { e ->
            Log.w(TAG, "Failed writing SKILL.md to disk: ${e.message}")
        }
        scope.launch {
            persistSkills(updated)
        }
    }

    fun updateSkill(skill: Skill) {
        val updated = _skills.value.map {
            if (it.id == skill.id) skill else it
        }
        _skills.value = updated
        scope.launch {
            persistSkills(updated)
        }
    }

    fun removeSkill(skillId: String) {
        val toRemove = _skills.value.find { it.id == skillId }
        val updated = _skills.value.filter { it.id != skillId }
        _skills.value = updated
        scope.launch {
            persistSkills(updated)
            if (toRemove != null) {
                try {
                    val skillFolder = getSkillsDir().resolve(getSkillSlug(toRemove))
                    if (skillFolder.exists()) skillFolder.deleteRecursively()
                } catch (_: Exception) {}
            }
        }
    }

    fun toggleSkill(skillId: String, enabled: Boolean) {
        val updated = _skills.value.map {
            if (it.id == skillId) it.copy(enabled = enabled) else it
        }
        _skills.value = updated
        scope.launch {
            persistSkills(updated)
        }
    }

    fun reorderSkills(fromIndex: Int, toIndex: Int) {
        val list = _skills.value.toMutableList()
        if (fromIndex in list.indices && toIndex in list.indices) {
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            _skills.value = list
            scope.launch {
                persistSkills(list)
            }
        }
    }

    fun getSkillsDir(): java.io.File {
        val dir = context.filesDir.resolve("skills")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /**
     * Unpacks bundled skills from assets/skills/ into on-device context.filesDir/skills/
     * so they are available for local file resolution and mounted into Linux PRoot sandbox at /skills.
     */
    fun syncBundledSkillsToDisk() {
        try {
            copyAssetFolderRecursively("skills", getSkillsDir())
            _skills.value.forEach { skill ->
                runCatching { ensureSkillOnDisk(skill) }
            }
            com.bit.workspace.WorkspacePaths.ensureBundledReferences(
                context.filesDir,
                com.bit.workspace.WorkspacePaths.root(context.filesDir)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing bundled skills to disk", e)
        }
    }

    private fun copyAssetFolderRecursively(assetPath: String, targetDir: java.io.File) {
        val assetManager = context.assets
        val children = assetManager.list(assetPath) ?: return
        if (children.isEmpty()) {
            try {
                assetManager.open(assetPath).use { input ->
                    targetDir.parentFile?.mkdirs()
                    java.io.FileOutputStream(targetDir).use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (_: Exception) {
            }
            return
        }

        if (!targetDir.exists()) {
            targetDir.mkdirs()
        }

        for (child in children) {
            val childAssetPath = if (assetPath.isBlank()) child else "$assetPath/$child"
            val childTargetFile = java.io.File(targetDir, child)
            val subChildren = assetManager.list(childAssetPath)
            if (!subChildren.isNullOrEmpty()) {
                copyAssetFolderRecursively(childAssetPath, childTargetFile)
            } else {
                try {
                    assetManager.open(childAssetPath).use { input ->
                        childTargetFile.parentFile?.mkdirs()
                        java.io.FileOutputStream(childTargetFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (_: Exception) {
                    if (!childTargetFile.exists()) {
                        childTargetFile.mkdirs()
                    }
                }
            }
        }
    }

    fun isWorkspaceAvailable(): Boolean {
        return try {
            val wsDir = context.filesDir.resolve("workspaces")
            wsDir.exists() && (wsDir.listFiles()?.isNotEmpty() == true)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Builds lightweight progressive disclosure catalog for tool-capable models.
     * Exposes ~15-20 tokens per skill in compact <available_skills> XML format.
     * Excludes executable skills requiring PRoot if the workspace is not active/available.
     *
     * Injects core built-in skills and query-matched domain skills first, strictly bounded
     * within [maxBudgetTokens] to prevent KV-cache context exhaustion.
     */
    fun getSkillCatalogPrompt(
        isWorkspaceAvailable: Boolean = isWorkspaceAvailable(),
        maxBudgetTokens: Int = 350,
        userQuery: String = ""
    ): String {
        val active = _skills.value.filter { skill ->
            skill.enabled &&
            (skill.instructions.isNotBlank() || skill.isExecutable) &&
            (!skill.requiresWorkspace || isWorkspaceAvailable)
        }
        if (active.isEmpty()) return ""

        val queryLower = userQuery.lowercase().trim()
        val queryWords = queryLower.split(Regex("[^a-zA-Z0-9_-]+")).filter { it.length > 2 }

        val coreSlugs = setOf(
            "file-ops", "terminal-ops", "coding-standards",
            "security-review", "research-ops", "git-workflow"
        )

        val coreSkills = mutableListOf<Skill>()
        val matchedSkills = mutableListOf<Skill>()
        val otherSkills = mutableListOf<Skill>()

        for (skill in active) {
            val slug = getSkillSlug(skill)
            if (slug in coreSlugs || skill.isBuiltIn) {
                coreSkills.add(skill)
            } else if (queryWords.isNotEmpty() && queryWords.any { w ->
                slug.contains(w) || skill.name.lowercase().contains(w) || skill.description.lowercase().contains(w)
            }) {
                matchedSkills.add(skill)
            } else {
                otherSkills.add(skill)
            }
        }

        val prioritized = (coreSkills + matchedSkills + otherSkills).distinctBy { it.id }

        // Progressive disclosure with budget capping (~20 tokens per entry)
        val selected = mutableListOf<Skill>()
        var approxTokens = 0
        val tokensPerSkill = 20

        for (skill in prioritized) {
            if (approxTokens + tokensPerSkill > maxBudgetTokens && selected.size >= 4) {
                break
            }
            selected.add(skill)
            approxTokens += tokensPerSkill
        }

        val remainingCount = active.size - selected.size

        return buildString {
            appendLine("<available_skills>")
            selected.forEach { skill ->
                val slug = getSkillSlug(skill)
                val typeTag = if (skill.isExecutable) "executable" else "instructional"
                val desc = skill.description.ifBlank { "Specialized agent routine" }
                    .trim().replace("\n", " ").replace("<", "").replace(">", "")
                appendLine("  <skill name=\"$slug\" type=\"$typeTag\">$desc</skill>")
            }
            if (remainingCount > 0) {
                appendLine("  <!-- $remainingCount additional domain skills available on-demand. To inspect or load, invoke `skill_view(name = \"...\")` -->")
            }
            appendLine("</available_skills>")
            appendLine("To load a skill's full instructions or capability, invoke `skill_view(name = \"...\")`.")
        }
    }

    /**
     * Legacy full instructions prompt (used when tool calling is disabled or for base completion models).
     */
    fun getActiveSkillsPrompt(): String {
        val active = _skills.value.filter { it.enabled && it.instructions.isNotBlank() }
        if (active.isEmpty()) return ""

        return buildString {
            appendLine("## Active Skills & Specializations")
            active.forEach { skill ->
                appendLine("### ${skill.name}")
                if (skill.description.isNotBlank()) {
                    appendLine("Description: ${skill.description}")
                }
                appendLine(skill.instructions)
                appendLine()
            }
        }
    }

    fun getSkillSlug(skill: Skill): String = Companion.getSkillSlug(skill)

    private fun normalizeSkillQuery(raw: String): String {
        var s = raw.trim().replace('\\', '/').trimStart('/').lowercase()
        val prefixes = listOf(
            "root/.agent/skills/",
            "root/.agents/skills/",
            "root/.claude/skills/",
            ".agent/skills/",
            ".agents/skills/",
            ".claude/skills/",
            ".bit/skills/",
            ".harness/skills/",
            "skills/"
        )
        for (p in prefixes) {
            if (s.startsWith(p)) {
                s = s.removePrefix(p)
                break
            }
        }
        s = s.removeSuffix("/skill.md").removeSuffix(".md").trim('/')
        s = s.removePrefix("ws-skill-").removePrefix("workspace-").removePrefix("skill-")
        return s
    }

    private fun normalizeSkillKey(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    fun findSkill(query: String, workspaceRoot: java.io.File? = null, fallbackWorkspaceRoot: java.io.File? = null): Skill? {
        val q = query.trim().lowercase()
        if (q.isBlank()) return null
        val cleanSlug = normalizeSkillQuery(q)
        val normalizedKey = normalizeSkillKey(cleanSlug)
        val shortSlug = if (':' in cleanSlug) cleanSlug.substringAfter(':') else cleanSlug
        val pool = allSkillsForWorkspace(workspaceRoot, fallbackWorkspaceRoot)
        return pool.find { skill ->
            val slug = getSkillSlug(skill)
            val folderSlug = skill.scriptPath?.let { java.io.File(it).name }?.lowercase()
            val strippedId = skill.id.removePrefix("skill-").removePrefix("workspace-").removePrefix("ws-skill-")
            skill.id.equals(q, ignoreCase = true) ||
                strippedId.equals(cleanSlug, ignoreCase = true) ||
                skill.name.equals(q, ignoreCase = true) ||
                skill.name.equals(cleanSlug, ignoreCase = true) ||
                slug.equals(cleanSlug, ignoreCase = true) ||
                slug.equals(normalizedKey, ignoreCase = true) ||
                slug.equals(shortSlug, ignoreCase = true) ||
                folderSlug == cleanSlug ||
                folderSlug == shortSlug ||
                (folderSlug != null && normalizeSkillKey(folderSlug) == normalizedKey) ||
                slug.replace("-linux-", "-").equals(cleanSlug, ignoreCase = true)
        } ?: pool.find { skill ->
            skill.name.lowercase().contains(shortSlug)
        }
    }

    fun getSkillBySlug(slug: String, workspaceRoot: java.io.File? = null, fallbackWorkspaceRoot: java.io.File? = null): Skill? {
        val clean = normalizeSkillQuery(slug)
        val normalizedKey = normalizeSkillKey(clean)
        val shortClean = if (':' in clean) clean.substringAfter(':') else clean
        return allSkillsForWorkspace(workspaceRoot, fallbackWorkspaceRoot).find {
            val s = getSkillSlug(it)
            val folderSlug = it.scriptPath?.let { p -> java.io.File(p).name }?.lowercase()
            val strippedId = it.id.removePrefix("skill-").removePrefix("workspace-").removePrefix("ws-skill-")
            s == clean ||
                s == normalizedKey ||
                s == shortClean ||
                folderSlug == clean ||
                folderSlug == shortClean ||
                (folderSlug != null && normalizeSkillKey(folderSlug) == normalizedKey) ||
                s.replace("-linux-", "-") == clean ||
                strippedId == clean
        }
    }

    /**
     * Merges workspace/project skills (`.agent/skills`, `.agents/skills`, `.claude/skills`,
     * `.bit/skills`, `.harness/skills`) ahead of global/bundled skills, deduplicated by slug.
     */
    fun allSkillsForWorkspace(
        workspaceRoot: java.io.File? = null,
        fallbackWorkspaceRoot: java.io.File? = null
    ): List<Skill> {
        val wsSkills = scanWorkspaceSkills(workspaceRoot, fallbackWorkspaceRoot)
        if (wsSkills.isEmpty()) return _skills.value
        val bySlug = linkedMapOf<String, Skill>()
        for (ws in wsSkills) {
            bySlug[getSkillSlug(ws)] = ws
        }
        for (global in _skills.value) {
            val slug = getSkillSlug(global)
            if (slug !in bySlug) {
                bySlug[slug] = global
            }
        }
        return bySlug.values.toList()
    }

    /**
     * Resolves the host directory for [slug], checking workspace `.agent/skills` (and sibling
     * skill directories) before falling back to app-private `filesDir/skills`.
     */
    fun resolveSkillDirectory(
        slug: String,
        workspaceRoot: java.io.File? = null,
        fallbackWorkspaceRoot: java.io.File? = null
    ): java.io.File? {
        val clean = normalizeSkillQuery(slug)
        if (clean.isBlank()) return null
        val cleanKey = normalizeSkillKey(clean)

        fun matchesDir(dir: java.io.File): Boolean {
            if (!dir.isDirectory || dir.name.startsWith(".")) return false
            val parsedName = readParsedSkillName(dir)
            return dir.name.equals(clean, ignoreCase = true) ||
                normalizeSkillKey(dir.name) == cleanKey ||
                (parsedName != null && (parsedName.equals(clean, ignoreCase = true) || normalizeSkillKey(parsedName) == cleanKey))
        }

        fun searchBase(base: java.io.File): java.io.File? {
            if (!base.exists() || !base.isDirectory) return null
            val exact = java.io.File(base, clean)
            if (exact.isDirectory && hasSkillMarkdown(exact)) return exact
            base.listFiles()?.firstOrNull { dir -> matchesDir(dir) }?.let { return it }
            return base.listFiles()?.firstNotNullOfOrNull { catDir ->
                if (!catDir.isDirectory || catDir.name.startsWith(".")) null
                else catDir.listFiles()?.firstOrNull { sub -> matchesDir(sub) && hasSkillMarkdown(sub) }
            }
        }

        val candidateSubdirs = listOf(".agent/skills", ".agents/skills", ".claude/skills", ".bit/skills", ".harness/skills")
        val roots = listOfNotNull(workspaceRoot, fallbackWorkspaceRoot).distinctBy {
            runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
        }
        for (root in roots) {
            if (!root.exists() || !root.isDirectory) continue
            for (rel in candidateSubdirs) {
                searchBase(java.io.File(root, rel))?.let { return it }
            }
        }

        return searchBase(getSkillsDir())
    }

    /**
     * Discovers workspace-local Agent Skills from `.agent/skills`, `.agents/skills`,
     * `.claude/skills`, `.bit/skills`, and `.harness/skills` across the active project
     * and parent workspace root without polluting global user skill prefs.
     */
    fun scanWorkspaceSkills(
        workspaceRoot: java.io.File?,
        fallbackWorkspaceRoot: java.io.File? = null
    ): List<Skill> {
        val roots = listOfNotNull(workspaceRoot, fallbackWorkspaceRoot)
            .filter { it.exists() && it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        if (roots.isEmpty()) return emptyList()

        val candidateDirs = listOf(".agent/skills", ".agents/skills", ".claude/skills", ".bit/skills", ".harness/skills")
        val seenSlugs = mutableSetOf<String>()
        val result = mutableListOf<Skill>()

        fun addFolderSkill(folder: java.io.File, rel: String) {
            val skillFile = java.io.File(folder, "SKILL.md").takeIf { it.isFile }
                ?: java.io.File(folder, "skill.md").takeIf { it.isFile }
                ?: return
            val raw = runCatching { skillFile.readText() }.getOrNull() ?: return
            val parsed = runCatching { SkillParser.parse(raw) }.getOrNull() ?: return
            val slug = parsed.name.ifBlank { folder.name }
                .lowercase()
                .replace(Regex("""[^a-z0-9]+"""), "-")
                .trim('-')
                .ifBlank { return }
            if (!seenSlugs.add(slug)) return
            result.add(
                Skill(
                    id = "workspace-$slug",
                    name = folder.name,
                    description = parsed.description.ifBlank { "Workspace skill ($rel)" },
                    instructions = parsed.body,
                    icon = "folder",
                    skillType = SkillType.INSTRUCTIONAL,
                    requiresWorkspace = false,
                    tools = parseFrontmatterTools(parsed.fields),
                    scriptPath = folder.absolutePath,
                    enabled = true,
                    isBuiltIn = false
                )
            )
        }

        for (root in roots) {
            for (rel in candidateDirs) {
                val skillsDir = java.io.File(root, rel)
                if (!skillsDir.exists() || !skillsDir.isDirectory) continue
                val entries = skillsDir.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
                for (entry in entries) {
                    if (entry.name.startsWith(".")) continue
                    if (entry.isDirectory) {
                        if (hasSkillMarkdown(entry)) {
                            addFolderSkill(entry, rel)
                        } else {
                            // Support one nested category folder (.agent/skills/<category>/<slug>/SKILL.md)
                            entry.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                                ?.sortedBy { it.name.lowercase() }
                                ?.forEach { sub -> if (hasSkillMarkdown(sub)) addFolderSkill(sub, rel) }
                        }
                    } else if (entry.isFile && entry.name.endsWith(".md", ignoreCase = true) && !entry.name.equals("README.md", ignoreCase = true)) {
                        // Support flat .agent/skills/<slug>.md skill files too
                        val raw = runCatching { entry.readText() }.getOrNull() ?: continue
                        val parsed = runCatching { SkillParser.parse(raw) }.getOrNull() ?: continue
                        val baseSlug = entry.nameWithoutExtension.lowercase().replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
                        val slug = parsed.name.ifBlank { baseSlug }.lowercase().replace(Regex("""[^a-z0-9]+"""), "-").trim('-').ifBlank { continue }
                        if (!seenSlugs.add(slug)) continue
                        result.add(
                            Skill(
                                id = "workspace-$slug",
                                name = baseSlug.ifBlank { slug },
                                description = parsed.description.ifBlank { "Workspace skill ($rel)" },
                                instructions = parsed.body,
                                icon = "folder",
                                skillType = SkillType.INSTRUCTIONAL,
                                requiresWorkspace = false,
                                tools = parseFrontmatterTools(parsed.fields),
                                scriptPath = entry.parentFile?.absolutePath,
                                enabled = true,
                                isBuiltIn = false
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    private fun hasSkillMarkdown(dir: java.io.File): Boolean =
        java.io.File(dir, "SKILL.md").isFile || java.io.File(dir, "skill.md").isFile

    private fun readParsedSkillName(dir: java.io.File): String? {
        val f = java.io.File(dir, "SKILL.md").takeIf { it.isFile }
            ?: java.io.File(dir, "skill.md").takeIf { it.isFile }
            ?: return null
        val raw = runCatching { f.readText() }.getOrNull() ?: return null
        return runCatching { SkillParser.parse(raw).name }.getOrNull()
    }

    private fun parseFrontmatterTools(fields: Map<String, String>): List<String> {
        val raw = fields["allowed-tools"] ?: fields["tools"] ?: return emptyList()
        return raw.split(Regex("""[,\s]+"""))
            .map { it.trim().trim('"', '\'', '[', ']', '`') }
            .filter { it.isNotBlank() }
            .distinct()
    }
}
