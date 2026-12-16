package com.bit.agent.approval

import org.json.JSONObject

enum class ApprovalRiskTier {
    LOW,
    MEDIUM,
    HIGH
}

data class ToolPhrase(
    val question: String,
    val target: String,
    val riskTier: ApprovalRiskTier,
    val destructiveVerb: String = "Continue",
    val canAlwaysAllowProject: Boolean = false
)

/**
 * Maps internal tool names and JSON arguments into calm, plain-language
 * approval prompts, concise targets, and safety risk tiers.
 */
object ToolPhraseRegistry {

    private val highRiskShellRegex = Regex(
        """(?i)(?:^|[;\s|&])(rm\s+-[^\s]*r|rm\s+-f|rm\s+|rmdir\b|dd\s+if=|mkfs\b|chmod\s+777|git\s+push\s+--force|git\s+reset\s+--hard|curl\b.*\|\s*(?:sh|bash))"""
    )

    fun describe(toolName: String, rawArgs: String, command: String? = null): ToolPhrase {
        val norm = toolName.lowercase().trim()
        val json = runCatching { JSONObject(rawArgs) }.getOrNull()
        val cmd = (command ?: extractArg(json, "command", "cmd", "script")).trim()
        val path = extractArg(json, "path", "filePath", "file", "target", "directory").trim()
        val shortPath = path.substringAfterLast('/').ifBlank { path }
        val url = extractArg(json, "url", "href", "uri").trim()
        val query = extractArg(json, "query", "q", "pattern").trim()

        return when {
            norm in setOf("workspace_shell", "shell", "bash", "proot_exec", "terminal_exec", "run_command") -> {
                val isHigh = highRiskShellRegex.containsMatchIn(cmd)
                val firstTok = cmd.split(Regex("""\s+""")).firstOrNull().orEmpty()
                when {
                    isHigh -> ToolPhrase(
                        question = "Run a destructive shell command?",
                        target = cmd.ifBlank { "Shell command" },
                        riskTier = ApprovalRiskTier.HIGH,
                        destructiveVerb = "Run command",
                        canAlwaysAllowProject = false
                    )
                    cmd.contains("git push", ignoreCase = true) || cmd.contains("deploy", ignoreCase = true) -> ToolPhrase(
                        question = "Push or publish changes from this project?",
                        target = cmd,
                        riskTier = ApprovalRiskTier.MEDIUM,
                        destructiveVerb = "Run command",
                        canAlwaysAllowProject = true
                    )
                    firstTok in setOf("ls", "cat", "grep", "rg", "find", "pwd", "head", "tail", "git") &&
                        !cmd.contains("--hard") && !cmd.contains("rm ") -> ToolPhrase(
                        question = "Inspect project files in terminal?",
                        target = cmd.ifBlank { "Terminal inspection" },
                        riskTier = ApprovalRiskTier.LOW,
                        canAlwaysAllowProject = true
                    )
                    else -> ToolPhrase(
                        question = "Run a terminal command in this project?",
                        target = cmd.ifBlank { "Shell command" },
                        riskTier = ApprovalRiskTier.MEDIUM,
                        canAlwaysAllowProject = true
                    )
                }
            }
            norm.contains("delete") || norm.contains("remove") || norm.contains("unlink") -> {
                ToolPhrase(
                    question = if (shortPath.isNotBlank()) "Delete \"$shortPath\"?" else "Delete files in this project?",
                    target = path.ifBlank { "Selected workspace item" },
                    riskTier = ApprovalRiskTier.HIGH,
                    destructiveVerb = "Delete",
                    canAlwaysAllowProject = false
                )
            }
            norm.contains("write") || norm.contains("edit") || norm.contains("patch") || norm.contains("create") -> {
                ToolPhrase(
                    question = if (shortPath.isNotBlank()) "Save edits to $shortPath?" else "Modify files in this project?",
                    target = path.ifBlank { "Workspace file" },
                    riskTier = ApprovalRiskTier.MEDIUM,
                    canAlwaysAllowProject = true
                )
            }
            norm.startsWith("browser_") -> {
                val action = when {
                    norm.contains("navigate") -> "Open web page"
                    norm.contains("click") -> "Tap element in browser"
                    norm.contains("type") || norm.contains("fill") -> "Enter text in browser"
                    else -> "Use the built-in browser"
                }
                ToolPhrase(
                    question = "$action?",
                    target = url.ifBlank { extractArg(json, "selector", "text", "label").ifBlank { "Browser session" } },
                    riskTier = ApprovalRiskTier.LOW,
                    canAlwaysAllowProject = false
                )
            }
            norm.contains("search") || norm.contains("fetch") -> {
                ToolPhrase(
                    question = "Fetch external web information?",
                    target = url.ifBlank { query.ifBlank { toolName.replace('_', ' ') } },
                    riskTier = ApprovalRiskTier.LOW,
                    canAlwaysAllowProject = false
                )
            }
            norm == "reminder_set" -> {
                val reminderText = extractArg(json, "text", "message", "title")
                val whenStr = extractArg(json, "in_minutes").takeIf { it.isNotBlank() }?.let { "in ${it}m" }
                    ?: listOfNotNull(extractArg(json, "day").takeIf { it.isNotBlank() }, extractArg(json, "time").takeIf { it.isNotBlank() }).joinToString(" at ")
                ToolPhrase(
                    question = "Set device reminder?",
                    target = listOf(reminderText, whenStr).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { rawArgs.take(80) },
                    riskTier = ApprovalRiskTier.LOW,
                    destructiveVerb = "Set reminder",
                    canAlwaysAllowProject = false
                )
            }
            norm == "reminder_cancel" -> {
                val id = extractArg(json, "id")
                ToolPhrase(
                    question = "Cancel reminder?",
                    target = if (id.isNotBlank()) "ID: $id" else rawArgs.take(80),
                    riskTier = ApprovalRiskTier.LOW,
                    destructiveVerb = "Cancel reminder",
                    canAlwaysAllowProject = false
                )
            }
            norm == "alarm_set" -> {
                val time = extractArg(json, "time")
                val label = extractArg(json, "label")
                ToolPhrase(
                    question = "Set Clock alarm?",
                    target = listOf(time, label).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { rawArgs.take(80) },
                    riskTier = ApprovalRiskTier.LOW,
                    destructiveVerb = "Set alarm",
                    canAlwaysAllowProject = false
                )
            }
            norm == "timer_set" -> {
                val mins = json?.optInt("minutes", 0) ?: 0
                val secs = json?.optInt("seconds", 0) ?: 0
                val label = extractArg(json, "label")
                val dur = listOfNotNull(mins.takeIf { it > 0 }?.let { "${it}m" }, secs.takeIf { it > 0 }?.let { "${it}s" }).joinToString(" ")
                ToolPhrase(
                    question = "Start Clock timer?",
                    target = listOf(dur, label).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { rawArgs.take(80) },
                    riskTier = ApprovalRiskTier.LOW,
                    destructiveVerb = "Start timer",
                    canAlwaysAllowProject = false
                )
            }
            norm.contains("read") || norm.contains("list") || norm.contains("grep") || norm.contains("glob") -> {
                ToolPhrase(
                    question = if (shortPath.isNotBlank()) "Read $shortPath?" else "Read files in workspace?",
                    target = path.ifBlank { query.ifBlank { "Project directory" } },
                    riskTier = ApprovalRiskTier.LOW,
                    canAlwaysAllowProject = false
                )
            }
            else -> ToolPhrase(
                question = "Allow ${toolName.replace('_', ' ')}?",
                target = path.ifBlank { cmd.ifBlank { url.ifBlank { rawArgs.take(80) } } },
                riskTier = ApprovalRiskTier.MEDIUM,
                canAlwaysAllowProject = false
            )
        }
    }

    private fun extractArg(json: JSONObject?, vararg keys: String): String {
        if (json == null) return ""
        for (key in keys) {
            val v = json.optString(key, "").trim()
            if (v.isNotBlank()) return v
        }
        return ""
    }
}
