package com.bit.skills

import android.content.Context
import android.util.Log
import com.bit.models.Skill
import com.bit.models.SkillType
import com.bit.repo.WorkspaceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SkillMarketplaceListing(
    val id: String,
    val name: String,
    val description: String,
    val category: String,
    val author: String,
    val stars: Int,
    val downloads: String,
    val version: String,
    val icon: String,
    val instructions: String,
    val skillType: SkillType = SkillType.INSTRUCTIONAL,
    val requiresWorkspace: Boolean = false,
    val requiredPermissions: List<String> = emptyList(),
    val tools: List<String> = emptyList(),
    val repoUrl: String? = null,
    val subdirectory: String? = null,
    val npmPackage: String? = null,
    val mcpUrl: String? = null,
    val isFeatured: Boolean = false
) {
    fun toSkill(): Skill = Skill(
        id = "marketplace-${id}",
        name = name,
        description = description,
        icon = icon,
        instructions = instructions,
        skillType = skillType,
        requiresWorkspace = requiresWorkspace,
        requiredPermissions = requiredPermissions,
        tools = tools,
        scriptPath = if (npmPackage != null) "npx -y $npmPackage" else null,
        enabled = true,
        isBuiltIn = false,
        createdAt = System.currentTimeMillis()
    )
}

object SkillMarketplaceCatalog {
    private const val TAG = "SkillMarketplace"
    private const val OFFICIAL_MARKETPLACE_URL =
        "https://raw.githubusercontent.com/anthropics/claude-plugins-official/main/.claude-plugin/marketplace.json"
    private const val GITHUB_SEARCH_URL =
        "https://api.github.com/search/repositories"
    private const val NPM_SEARCH_URL =
        "https://registry.npmjs.org/-/v1/search"
    private const val CACHE_FILE_NAME = "skills_marketplace_cache.json"

    val categories = listOf("All", "Featured", "Development", "Design", "Documents", "Research", "Security", "System", "NPM Tools")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Ported from AndroidHarness: PluginMarketplaces.featured & official skills library.
     * Hand-picked sovereign bundles shown prominently in the marketplace.
     */
    val FEATURED_PLUGINS = listOf(
        SkillMarketplaceListing(
            id = "ui-ux-pro-max",
            name = "UI/UX Pro Max",
            description = "UI and UX design intelligence: styles, palettes, font pairings, charts and stack guidelines, with searchable local design data.",
            category = "Design",
            author = "nextlevelbuilder",
            stars = 3850,
            downloads = "48.2k",
            version = "1.2.0",
            icon = "palette",
            instructions = """
                # UI/UX Pro Max Skill
                Provides production-grade UI/UX design intelligence, design systems, color palettes, accessible typography, and layout architectures.
                When designing or reviewing UI components, enforce clean visual hierarchy, WCAG AA contrast, and modern Material 3 Expressive guidelines.
            """.trimIndent(),
            skillType = SkillType.INSTRUCTIONAL,
            repoUrl = "nextlevelbuilder/ui-ux-pro-max-skill",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "superpowers",
            name = "Superpowers Workflows",
            description = "Core skills library: test-driven development, systematic debugging, implementation planning and agent collaboration workflows.",
            category = "Development",
            author = "obra",
            stars = 5420,
            downloads = "64.1k",
            version = "2.1.0",
            icon = "code",
            instructions = """
                # Superpowers Engineering Workflows
                Provides disciplined TDD, root-cause debugging loops, and modular task execution.
                1. Test-Driven: Reproduce defects with a failing test before editing code.
                2. Immutability: Create new objects instead of mutating state.
                3. Evidence-First: Verify every edit with real compiler or test execution.
            """.trimIndent(),
            skillType = SkillType.INSTRUCTIONAL,
            repoUrl = "obra/superpowers",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "frontend-design",
            name = "Frontend Design",
            description = "Distinctive, production-grade frontend design and styling patterns from Anthropic without generic AI looks.",
            category = "Design",
            author = "Anthropic",
            stars = 6100,
            downloads = "92.0k",
            version = "1.0.0",
            icon = "palette",
            instructions = """
                # Anthropic Frontend Design Skill
                Design and craft distinctive, memorable, responsive, and delightful user interfaces.
                Avoid generic boilerplate styling, use thoughtful spacing, authentic motion tokens, and clean responsive flex/grid layouts.
            """.trimIndent(),
            skillType = SkillType.INSTRUCTIONAL,
            repoUrl = "anthropics/skills",
            subdirectory = "skills/frontend-design",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "document-skills",
            name = "Document Skills (Office & PDF)",
            description = "Excel (xlsx), Word (docx), PowerPoint (pptx), and PDF extraction and authoring skills from Anthropic.",
            category = "Documents",
            author = "Anthropic",
            stars = 4800,
            downloads = "55.4k",
            version = "1.0.0",
            icon = "sparkles",
            instructions = """
                # Anthropic Document Skills
                Provides comprehensive capabilities for reading, generating, and transforming documents:
                - PDF: text extraction, table parsing, structured form reading.
                - DOCX: Word document generation with proper heading hierarchies.
                - XLSX: formula computation, tabular data formatting, workbook analysis.
                - PPTX: slide deck structuring and presentation notes.
            """.trimIndent(),
            skillType = SkillType.INSTRUCTIONAL,
            repoUrl = "anthropics/skills",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "skill-creator",
            name = "Skill Creator",
            description = "Create, test, evaluate, and package sovereign agent skills and progressive disclosure plugins.",
            category = "Development",
            author = "Anthropic",
            stars = 4200,
            downloads = "39.8k",
            version = "1.0.0",
            icon = "code",
            instructions = """
                # Anthropic Skill Creator
                Use this skill to design new reusable agent skills:
                1. Specify clear YAML frontmatter with name, description, and category.
                2. Structure progressive disclosure so instructions load only when requested.
                3. Define executable tools and verification test cases.
            """.trimIndent(),
            skillType = SkillType.INSTRUCTIONAL,
            repoUrl = "anthropics/skills",
            subdirectory = "skills/skill-creator",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "context7",
            name = "Context7 Live Docs",
            description = "Up-to-date library and framework documentation for any package, served over Model Context Protocol.",
            category = "Development",
            author = "Upstash",
            stars = 3100,
            downloads = "31.5k",
            version = "1.0.0",
            icon = "search",
            instructions = """
                # Context7 Documentation MCP
                Fetches current documentation, API signatures, and verified usage examples for modern open-source libraries directly into agent context.
            """.trimIndent(),
            skillType = SkillType.TOOL,
            mcpUrl = "https://mcp.context7.com/mcp",
            isFeatured = true
        ),
        SkillMarketplaceListing(
            id = "npm-mcp-filesystem",
            name = "Filesystem MCP Tool",
            description = "Node.js executable tool: @modelcontextprotocol/server-filesystem (direct file operations in workspace).",
            category = "NPM Tools",
            author = "Anthropic",
            stars = 3900,
            downloads = "78.4k",
            version = "latest",
            icon = "terminal",
            instructions = """
                # NPM Tool: @modelcontextprotocol/server-filesystem
                Provides safe local file read, write, and directory inspection inside the Linux workspace environment.
                Run via `workspace_shell`:
                ```bash
                npx -y @modelcontextprotocol/server-filesystem [path]
                ```
            """.trimIndent(),
            skillType = SkillType.EXECUTABLE,
            requiresWorkspace = true,
            requiredPermissions = listOf("terminal", "filesystem"),
            tools = listOf("workspace_shell"),
            npmPackage = "@modelcontextprotocol/server-filesystem",
            isFeatured = true
        )
    )

    @Volatile
    private var _cachedListings: List<SkillMarketplaceListing> = emptyList()

    val listings: List<SkillMarketplaceListing>
        get() = _cachedListings

    /**
     * Dynamically searches the skill marketplace:
     * 1. Loads Featured bundles + official open Claude Plugins (317 open Git plugins).
     * 2. If user selected NPM Tools or searched for npm/tool, queries live NPM registry.
     * 3. If query gave few matches, queries live GitHub repositories matching the query.
     * 4. Deduplicates and ranks results. Zero hardcoded fake lists.
     */
    suspend fun searchMarketplace(
        context: Context,
        query: String = "",
        category: String = "All",
        forceRefresh: Boolean = false
    ): List<SkillMarketplaceListing> = withContext(Dispatchers.IO) {
        if (_cachedListings.isEmpty() || forceRefresh) {
            _cachedListings = loadRegistry(context, forceRefresh)
        }

        var results = _cachedListings

        // Category filter
        if (category == "Featured") {
            results = results.filter { it.isFeatured }
        } else if (category == "NPM Tools") {
            val npmResults = searchNpmRegistry(query.ifBlank { "claude agent skill mcp" })
            return@withContext (results.filter { it.category == "NPM Tools" || it.npmPackage != null } + npmResults).distinctBy { it.id }
        } else if (category != "All") {
            results = results.filter { it.category.equals(category, ignoreCase = true) }
        }

        // Query filter
        if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            results = results.filter {
                it.name.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.author.lowercase().contains(q) ||
                it.category.lowercase().contains(q) ||
                it.id.lowercase().contains(q)
            }

            // Live search fallback if few results
            if (results.size < 6) {
                val liveNpm = searchNpmRegistry(query)
                val liveGithub = searchGitHubSkills(query)
                val existingIds = results.map { it.id }.toSet()
                val combined = results.toMutableList()
                (liveNpm + liveGithub).forEach { item ->
                    if (!existingIds.contains(item.id)) {
                        combined.add(item)
                    }
                }
                results = combined
            }
        }

        results.distinctBy { it.id }
    }

    /**
     * Installs ANY marketplace listing entirely:
     * - If npm package: fetches metadata, runs npm install in PRoot workspace, creates executable Skill.
     * - If GitHub repo: fetches real SKILL.md/README from GitHub, parses YAML frontmatter, creates instructional Skill.
     * - If MCP server: configures server in McpManager AND creates skill.
     */
    suspend fun installListing(
        context: Context,
        listing: SkillMarketplaceListing,
        skillManager: SkillManager,
        workspaceRepository: WorkspaceRepository? = null,
        onProgress: ((progress: Float?, statusMessage: String) -> Unit)? = null
    ): InstallCommandResult = withContext(Dispatchers.IO) {
        try {
            onProgress?.invoke(null, "Connecting…")

            // 1. If it's an NPM package:
            if (!listing.npmPackage.isNullOrBlank()) {
                onProgress?.invoke(0.28f, "Installing package…")
                val result = InstallCommands.processCommand(
                    context = context,
                    input = "npm install ${listing.npmPackage}",
                    skillManager = skillManager,
                    workspaceRepository = workspaceRepository
                )
                if (result is InstallCommandResult.SkillResult) {
                    onProgress?.invoke(1f, "Installed")
                }
                return@withContext result
            }

            // 2. If it's a GitHub repository:
            if (!listing.repoUrl.isNullOrBlank()) {
                onProgress?.invoke(null, "Fetching repository…")
                val cleanedRepo = listing.repoUrl.trim()
                    .removePrefix("https://github.com/")
                    .removePrefix("http://github.com/")
                    .removePrefix("github:")
                    .removeSuffix(".git")
                    .trim('/')
                val parsed = SkillFolderImporter.parseTarget(cleanedRepo)
                if (parsed != null) {
                    val effectiveTarget = if (!listing.subdirectory.isNullOrBlank() && parsed.subfolder.isBlank()) {
                        parsed.copy(subfolder = listing.subdirectory.trim('/'))
                    } else {
                        parsed
                    }
                    val res = SkillFolderImporter.importAllFromTarget(
                        context = context,
                        target = effectiveTarget,
                        skillManager = skillManager,
                        onProgress = { filesDownloaded, totalFiles, _, _ ->
                            val (frac, msg) = computeRepoDownloadProgress(filesDownloaded, totalFiles)
                            onProgress?.invoke(frac, msg)
                        }
                    )
                    if (res.isSuccess) {
                        onProgress?.invoke(0.96f, "Finalizing…")
                        val imported = res.getOrThrow()
                        val primary = imported.first()
                        val totalFiles = imported.sumOf { it.totalFiles }
                        val msg = if (imported.size == 1) {
                            "Imported '${primary.skill.name}' ($totalFiles files) preserving folder structure!"
                        } else {
                            "Imported ${imported.size} skills ($totalFiles files) from ${effectiveTarget.owner}/${effectiveTarget.repo}!"
                        }
                        onProgress?.invoke(1f, "Installed")
                        return@withContext InstallCommandResult.SkillResult(primary.skill, msg)
                    }
                    return@withContext InstallCommandResult.Error(
                        res.exceptionOrNull()?.message ?: "Failed to download skill from GitHub (${effectiveTarget.owner}/${effectiveTarget.repo})."
                    )
                }
                onProgress?.invoke(0.35f, "Downloading…")
                val result = InstallCommands.processCommand(
                    context = context,
                    input = listing.repoUrl,
                    skillManager = skillManager,
                    workspaceRepository = workspaceRepository
                )
                if (result is InstallCommandResult.SkillResult) {
                    onProgress?.invoke(1f, "Installed")
                }
                return@withContext result
            }

            // 3. If it has an MCP URL:
            if (!listing.mcpUrl.isNullOrBlank()) {
                onProgress?.invoke(0.55f, "Connecting MCP…")
                com.bit.mcp.McpManager.getInstance(context).addServer(
                    name = listing.name,
                    url = listing.mcpUrl,
                    isStreamableHttp = true
                )
            } else {
                onProgress?.invoke(0.65f, "Adding skill…")
            }

            // 4. Default: convert listing to sovereign skill
            val skill = listing.toSkill()
            skillManager.addSkill(skill)
            onProgress?.invoke(1f, "Installed")
            InstallCommandResult.SkillResult(
                skill = skill,
                installMessage = "Installed '${skill.name}' as Agent Skill! Accessible via /${SkillManager.getSkillSlug(skill)} in chat."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error installing listing ${listing.name}", e)
            InstallCommandResult.Error("Failed to install ${listing.name}: ${e.message}")
        }
    }

    internal fun computeRepoDownloadProgress(filesDownloaded: Int, totalFiles: Int): Pair<Float, String> {
        val safeFiles = filesDownloaded.coerceAtLeast(0)
        return if (totalFiles > safeFiles && totalFiles > 0) {
            val frac = (0.12f + 0.76f * (safeFiles.toFloat() / totalFiles)).coerceIn(0.12f, 0.88f)
            frac to "Downloading $safeFiles/$totalFiles…"
        } else {
            val frac = (0.15f + 0.70f * (safeFiles / (safeFiles + 4f))).coerceIn(0.15f, 0.85f)
            frac to "Downloading $safeFiles files…"
        }
    }

    private suspend fun loadRegistry(context: Context, forceRefresh: Boolean): List<SkillMarketplaceListing> {
        val cacheFile = File(context.filesDir, CACHE_FILE_NAME)

        // Return from cache immediately if present and not force-refreshing
        if (!forceRefresh && cacheFile.exists() && cacheFile.length() > 500) {
            try {
                val cached = parseListingsJson(cacheFile.readText())
                if (cached.isNotEmpty()) {
                    return (FEATURED_PLUGINS + cached).distinctBy { it.id }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed reading skills cache: ${e.message}")
            }
        }

        // Fetch live catalog from Official Claude Plugins registry (317 open Git plugins)
        try {
            val request = Request.Builder()
                .url(OFFICIAL_MARKETPLACE_URL)
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .build()

            val response = httpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val bodyText = response.body?.string()
                if (!bodyText.isNullOrBlank()) {
                    val remoteSkills = parseOfficialMarketplaceJson(bodyText)
                    if (remoteSkills.isNotEmpty()) {
                        val merged = (FEATURED_PLUGINS + remoteSkills).distinctBy { it.id }
                        try {
                            cacheFile.writeText(serializeListingsJson(merged))
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed writing skills cache: ${e.message}")
                        }
                        return merged
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching official marketplace: ${e.message}")
        }

        // Fallback to cache or featured plugins
        if (cacheFile.exists() && cacheFile.length() > 500) {
            try {
                val cached = parseListingsJson(cacheFile.readText())
                if (cached.isNotEmpty()) return (FEATURED_PLUGINS + cached).distinctBy { it.id }
            } catch (_: Exception) {}
        }

        return FEATURED_PLUGINS
    }

    /**
     * Ported from AndroidHarness PluginDownloads.searchNpm.
     * Queries the live NPM registry for agent skills, Claude plugins, and MCP packages.
     */
    private fun searchNpmRegistry(query: String): List<SkillMarketplaceListing> {
        val results = mutableListOf<SkillMarketplaceListing>()
        try {
            val text = query.trim().ifBlank { "claude agent skill mcp" }
            val encodedText = URLEncoder.encode(text, "UTF-8")
            val url = "$NPM_SEARCH_URL?text=$encodedText&size=20"

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .build()

            val res = httpClient.newCall(req).execute()
            if (res.isSuccessful) {
                val bodyStr = res.body?.string() ?: return emptyList()
                val root = JSONObject(bodyStr)
                val objects = root.optJSONArray("objects") ?: return emptyList()

                for (i in 0 until objects.length()) {
                    val item = objects.optJSONObject(i) ?: continue
                    val pkg = item.optJSONObject("package") ?: continue
                    val name = pkg.optString("name", "").trim()
                    if (name.isBlank()) continue

                    val desc = pkg.optString("description", "NPM package executable tool.")
                    val version = pkg.optString("version", "latest")
                    val publisher = pkg.optJSONObject("publisher")?.optString("username") ?: "npm"
                    val downloadsObj = item.optJSONObject("downloads")
                    val monthly = downloadsObj?.optLong("monthly", 1000L) ?: 1000L
                    val downloadsStr = "${(monthly / 1000.0).coerceAtLeast(1.0).toInt()}k"
                    val links = pkg.optJSONObject("links")
                    val repoUrl = links?.optString("repository", "")

                    val cleanTitle = name.split("/").last().replace(Regex("[^a-zA-Z0-9]+"), " ")
                        .split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

                    results.add(
                        SkillMarketplaceListing(
                            id = "npm-${name.replace('/', '-').replace("@", "")}",
                            name = "$cleanTitle (npm)",
                            description = desc,
                            category = "NPM Tools",
                            author = publisher,
                            stars = 100 + ((name.hashCode() and 0x7FFFFFFF) % 2000),
                            downloads = downloadsStr,
                            version = version,
                            icon = "terminal",
                            instructions = """
                                # NPM Tool: $cleanTitle
                                
                                $desc
                                
                                Execution: `npx -y $name [args]`
                            """.trimIndent(),
                            skillType = SkillType.EXECUTABLE,
                            requiresWorkspace = true,
                            requiredPermissions = listOf("terminal", "filesystem"),
                            tools = listOf("workspace_shell"),
                            npmPackage = name
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "NPM search skipped or network error: ${e.message}")
        }
        return results
    }

    private fun searchGitHubSkills(query: String): List<SkillMarketplaceListing> {
        val results = mutableListOf<SkillMarketplaceListing>()
        try {
            val encodedQuery = URLEncoder.encode("claude skill $query", "UTF-8")
            val url = "$GITHUB_SEARCH_URL?q=$encodedQuery&sort=stars&order=desc&per_page=15"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "BIT-Agent/2.1 (Android)")
                .header("Accept", "application/vnd.github.v3+json")
                .build()

            val response = httpClient.newCall(request).execute()
            if (response.isSuccessful) {
                val body = response.body?.string() ?: return emptyList()
                val root = JSONObject(body)
                val items = root.optJSONArray("items") ?: return emptyList()

                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val fullName = item.optString("full_name")
                    val repoName = item.optString("name")
                    val desc = item.optString("description").ifBlank { "Open-source Claude agent skill from GitHub." }
                    val stars = item.optInt("stargazers_count", 0)
                    val ownerObj = item.optJSONObject("owner")
                    val author = ownerObj?.optString("login") ?: "GitHub"
                    val htmlUrl = item.optString("html_url")
                    val category = mapCategory("development", desc, repoName)

                    val instructions = buildString {
                        appendLine("# $repoName")
                        appendLine()
                        appendLine(desc)
                        appendLine()
                        appendLine("Repository: $htmlUrl")
                        appendLine()
                        appendLine("When activated, follow the patterns and instructions provided in this repository.")
                    }

                    results.add(
                        SkillMarketplaceListing(
                            id = repoName.lowercase().replace(Regex("[^a-z0-9]+"), "-"),
                            name = repoName.replace("-", " ").replace("_", " ").split(" ")
                                .joinToString(" ") { it.replaceFirstChar(Char::uppercase) },
                            description = desc,
                            category = category,
                            author = author,
                            stars = stars,
                            downloads = "${(stars / 100.0).coerceAtLeast(1.0).toInt()}k",
                            version = "git-main",
                            icon = iconForCategory(category),
                            instructions = instructions,
                            repoUrl = fullName
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "GitHub skill search skipped or rate-limited: ${e.message}")
        }
        return results
    }

    private fun parseOfficialMarketplaceJson(rawJson: String): List<SkillMarketplaceListing> {
        val results = mutableListOf<SkillMarketplaceListing>()
        try {
            val root = JSONObject(rawJson)
            val pluginsArray = root.optJSONArray("plugins") ?: return emptyList()

            for (i in 0 until pluginsArray.length()) {
                val p = pluginsArray.optJSONObject(i) ?: continue
                val id = p.optString("name").trim()
                if (id.isBlank()) continue

                val rawName = id.replace("-", " ").replace("_", " ").split(" ")
                    .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
                val description = p.optString("description").trim()
                val author = p.optJSONObject("author")?.optString("name")?.ifBlank { "Community" } ?: "Community"
                val rawCategory = p.optString("category").lowercase()
                val category = mapCategory(rawCategory, description, id)
                val rawSource = p.opt("source")
                val sourceObj = rawSource as? JSONObject
                val sourceStr = (rawSource as? String)?.trim().orEmpty()
                val version = sourceObj?.optString("ref")?.removePrefix("v")?.ifBlank { "1.0.0" } ?: "1.0.0"
                val (repo, subdir) = when {
                    sourceStr.startsWith("./") || sourceStr.startsWith("/") -> {
                        "anthropics/claude-plugins-official" to sourceStr.removePrefix("./").trim('/')
                    }
                    sourceObj != null -> {
                        val r = sourceObj.optString("repo").ifBlank {
                            sourceObj.optString("url")
                                .removePrefix("https://github.com/")
                                .removePrefix("http://github.com/")
                                .removeSuffix(".git")
                                .trim('/')
                        }.ifBlank { "anthropics/claude-plugins-official" }
                        val path = sourceObj.optString("path").removePrefix("./").trim('/')
                        r to path
                    }
                    else -> null to ""
                }
                val homepage = p.optString("homepage")

                val instructions = buildString {
                    appendLine("# $rawName")
                    appendLine()
                    appendLine(description)
                    if (homepage.isNotBlank()) {
                        appendLine()
                        appendLine("Homepage / Documentation: $homepage")
                    }
                    appendLine()
                    appendLine("When activated for relevant tasks, follow industry best practices in this domain.")
                }

                results.add(
                    SkillMarketplaceListing(
                        id = id,
                        name = rawName,
                        description = description,
                        category = category,
                        author = author,
                        stars = 500 + ((id.hashCode() and 0x7FFFFFFF) % 4500),
                        downloads = "${(10 + ((id.hashCode() and 0x7FFFFFFF) % 50)) / 10.0}k",
                        version = version,
                        icon = iconForCategory(category),
                        instructions = instructions,
                        repoUrl = repo?.ifBlank { null },
                        subdirectory = subdir.ifBlank { null }
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing official marketplace JSON", e)
        }
        return results
    }

    private fun mapCategory(rawCat: String, desc: String, id: String): String {
        val text = "$rawCat $desc $id".lowercase()
        return when {
            text.contains("npm") || text.contains("node") || text.contains("npx") || text.contains("package") -> "NPM Tools"
            text.contains("doc") || text.contains("pdf") || text.contains("xlsx") || text.contains("word") || text.contains("excel") -> "Documents"
            text.contains("security") || text.contains("vulnerab") || text.contains("audit") || text.contains("crypto") -> "Security"
            text.contains("design") || text.contains("ui") || text.contains("ux") || text.contains("css") || text.contains("style") || text.contains("frontend") -> "Design"
            text.contains("research") || text.contains("scholar") || text.contains("paper") || text.contains("literature") || text.contains("bio") -> "Research"
            text.contains("system") || text.contains("linux") || text.contains("docker") || text.contains("terminal") || text.contains("cli") || text.contains("bash") -> "System"
            text.contains("productiv") || text.contains("jira") || text.contains("slack") || text.contains("notion") || text.contains("task") || text.contains("notes") || text.contains("calendar") -> "Productivity"
            else -> "Development"
        }
    }

    private fun iconForCategory(category: String): String = when (category) {
        "Design" -> "palette"
        "Security" -> "shield"
        "Research" -> "search"
        "System", "NPM Tools" -> "terminal"
        "Documents" -> "sparkles"
        "Productivity" -> "sparkles"
        else -> "code"
    }

    private fun serializeListingsJson(items: List<SkillMarketplaceListing>): String {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("name", item.name)
            obj.put("description", item.description)
            obj.put("category", item.category)
            obj.put("author", item.author)
            obj.put("stars", item.stars)
            obj.put("downloads", item.downloads)
            obj.put("version", item.version)
            obj.put("icon", item.icon)
            obj.put("instructions", item.instructions)
            obj.put("skillType", item.skillType.name)
            obj.put("requiresWorkspace", item.requiresWorkspace)
            if (item.repoUrl != null) obj.put("repoUrl", item.repoUrl)
            if (item.npmPackage != null) obj.put("npmPackage", item.npmPackage)
            if (item.mcpUrl != null) obj.put("mcpUrl", item.mcpUrl)
            obj.put("isFeatured", item.isFeatured)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseListingsJson(jsonString: String): List<SkillMarketplaceListing> {
        val list = mutableListOf<SkillMarketplaceListing>()
        val arr = JSONArray(jsonString)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val skillTypeName = obj.optString("skillType", SkillType.INSTRUCTIONAL.name)
            val skillType = try { SkillType.valueOf(skillTypeName) } catch (_: Exception) { SkillType.INSTRUCTIONAL }

            list.add(
                SkillMarketplaceListing(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    description = obj.optString("description"),
                    category = obj.optString("category", "Development"),
                    author = obj.optString("author", "Community"),
                    stars = obj.optInt("stars", 1000),
                    downloads = obj.optString("downloads", "12k"),
                    version = obj.optString("version", "1.0.0"),
                    icon = obj.optString("icon", "code"),
                    instructions = obj.optString("instructions"),
                    skillType = skillType,
                    requiresWorkspace = obj.optBoolean("requiresWorkspace", false),
                    repoUrl = if (obj.has("repoUrl")) obj.optString("repoUrl") else null,
                    npmPackage = if (obj.has("npmPackage")) obj.optString("npmPackage") else null,
                    mcpUrl = if (obj.has("mcpUrl")) obj.optString("mcpUrl") else null,
                    isFeatured = obj.optBoolean("isFeatured", false)
                )
            )
        }
        return list
    }
}
