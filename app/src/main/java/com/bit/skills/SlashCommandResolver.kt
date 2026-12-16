package com.bit.skills

object SlashCommandResolver {

    enum class Kind {
        CLEAR, COMPACT, AUTO_COMPACT, COST, CONTEXT, ENV, DOCTOR, INIT, PLAN, REVIEW, BTW, GOAL, SKILLS, SKILL, PLAIN
    }

    data class BuiltinSpec(
        val command: String,
        val description: String,
        val kind: Kind,
        val usage: String? = null,
        val aliases: List<String> = emptyList()
    )

    val BUILTIN_COMMANDS: List<BuiltinSpec> = listOf(
        BuiltinSpec("/goal", "Run an autonomous goal loop until done", Kind.GOAL, usage = "<goal>"),
        BuiltinSpec("/plan", "Create a step-by-step plan before modifying files", Kind.PLAN, usage = "<task>"),
        BuiltinSpec("/btw", "Ask a quick side question without altering history", Kind.BTW, usage = "<question>"),
        BuiltinSpec("/review", "Review current workspace/git diff for bugs & risks", Kind.REVIEW, usage = "[focus]"),
        BuiltinSpec("/init", "Explore workspace and generate or update AGENTS.md", Kind.INIT),
        BuiltinSpec("/env", "Inspect live Linux PRoot, toolchain, and workspace state", Kind.ENV),
        BuiltinSpec("/doctor", "Run a diagnostic self-test across BIT harness tools", Kind.DOCTOR),
        BuiltinSpec("/context", "Inspect live context window & token breakdown", Kind.CONTEXT),
        BuiltinSpec("/cost", "Show session cost & token accounting", Kind.COST),
        BuiltinSpec("/skills", "Browse, enable, or import agent skills", Kind.SKILLS),
        BuiltinSpec("/compact", "Summarize and compact long conversation history", Kind.COMPACT),
        BuiltinSpec("/autocompact", "Configure automatic context compaction threshold", Kind.AUTO_COMPACT, usage = "<on|off|pct>", aliases = listOf("/auto-compact", "/auto_compact")),
        BuiltinSpec("/clear", "Clear current chat and start a fresh session", Kind.CLEAR)
    )

    sealed interface MenuQuery {
        data class Typing(val query: String, val start: Int, val end: Int) : MenuQuery
        data class Arguments(val command: String, val args: String) : MenuQuery
    }

    sealed interface Pick {
        data class Send(val text: String, val keep: String = "") : Pick
        data class Insert(val text: String) : Pick
        data class AttachSkill(val slug: String, val leftover: String) : Pick
    }

    data class Resolution(
        val kind: Kind,
        val argument: String = "",
        val rewrittenPrompt: String? = null
    )

    const val SIDE_COMMAND = "/btw"
    const val GOAL_COMMAND = "/goal"

    const val INIT_PROMPT =
        "Explore this workspace thoroughly (files, structure, conventions), then write " +
            "an AGENTS.md at the workspace root describing the project, how to build/run it, " +
            "and the coding conventions future agent sessions should follow. " +
            "If an AGENTS.md already exists, improve it."

    const val ENV_PROMPT =
        "Call env_status now to inspect the active project, Linux PRoot workspace binaries, SDK availability, and environment configuration, then summarize the current state concisely."

    const val DOCTOR_PROMPT =
        "You are running BIT Harness Diagnostics (/doctor). Verify key tool families on the active workspace cleanly (read/write/edit/search/shell/git/skills_list/browser_get_url) and report a compact PASS/FAIL table with any exact error messages. Clean up any temporary test files."

    fun buildReviewPrompt(focus: String): String = buildString {
        append("Perform a thorough code review of the current project changes (run git_status and git_diff first, then inspect modified files). Report blocking bugs, security issues, and missing tests with exact file paths and line numbers.")
        if (focus.isNotBlank()) {
            append("\n\nFocus: ").append(focus.trim())
        }
    }

    fun buildPlanPrompt(argument: String, planSkillInstructions: String?): String = buildString {
        appendLine("You are handling the invoked command/skill `/plan`.")
        appendLine()
        appendLine(
            planSkillInstructions?.takeIf { it.isNotBlank() } ?: """
Create a detailed implementation plan before writing or modifying code:
1. Inspect the codebase structure, related files, and conventions.
2. Call out ambiguities or design choices cleanly.
3. Present a concrete file-by-file plan with verification steps.
4. Wait for explicit confirmation before applying changes unless asked otherwise.
            """.trimIndent()
        )
        if (argument.isNotBlank()) {
            appendLine()
            append("Task: ").append(argument.trim())
        }
    }

    fun isSideQuestion(input: String): Boolean =
        input.trim().split(Regex("""\s+"""), limit = 2)[0].equals(SIDE_COMMAND, ignoreCase = true)

    private val SLASH_COMMAND_TOKEN = Regex("""^/[A-Za-z0-9_:-]{1,40}$""")
    private val SLASH_TYPING_CHARS = Regex("""^[A-Za-z0-9_:-]*$""")

    fun menuQuery(text: String, cursor: Int = text.length): MenuQuery? {
        if (text.isBlank()) return null
        val safeCursor = cursor.coerceIn(0, text.length)
        val trimmedStart = text.trimStart()
        if (trimmedStart.startsWith("/")) {
            val firstWs = trimmedStart.indexOfFirst { it.isWhitespace() }
            if (firstWs >= 0 && safeCursor > (text.length - trimmedStart.length + firstWs)) {
                val cmd = trimmedStart.substring(0, firstWs).lowercase()
                if (!SLASH_COMMAND_TOKEN.matches(cmd)) return null
                val args = trimmedStart.substring(firstWs + 1).trim()
                return MenuQuery.Arguments(cmd, args)
            }
        }
        val beforeCursor = text.substring(0, safeCursor)
        val lastSlash = beforeCursor.lastIndexOf('/')
        if (lastSlash < 0) return null
        if (lastSlash > 0 && !beforeCursor[lastSlash - 1].isWhitespace()) return null
        val afterSlash = beforeCursor.substring(lastSlash + 1)
        if (!SLASH_TYPING_CHARS.matches(afterSlash)) return null
        if (safeCursor < text.length && !text[safeCursor].isWhitespace() && !SLASH_TYPING_CHARS.matches(text[safeCursor].toString())) {
            return null
        }
        return MenuQuery.Typing(
            query = afterSlash.lowercase(),
            start = lastSlash,
            end = safeCursor
        )
    }

    fun textAround(text: String, start: Int, end: Int): String {
        val left = text.substring(0, start.coerceIn(0, text.length)).trim()
        val right = text.substring(end.coerceIn(0, text.length)).trim()
        return listOf(left, right).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun pick(entryCommand: String, rest: String, kind: Kind): Pick {
        val text = rest.trim()
        val withText = if (text.isEmpty()) "$entryCommand " else "$entryCommand $text"
        return when (kind) {
            Kind.SKILL -> Pick.AttachSkill(entryCommand.removePrefix("/"), text)
            Kind.BTW, Kind.AUTO_COMPACT, Kind.PLAN, Kind.GOAL, Kind.REVIEW -> Pick.Insert(withText)
            Kind.CLEAR, Kind.COMPACT, Kind.COST, Kind.CONTEXT, Kind.ENV, Kind.DOCTOR, Kind.INIT, Kind.SKILLS ->
                Pick.Send(text = entryCommand, keep = text)
            Kind.PLAIN -> Pick.Insert(withText)
        }
    }

    fun resolve(
        input: String,
        planSkillInstructions: String? = null
    ): Resolution {
        val trimmed = input.trim()
        if (!trimmed.startsWith("/")) {
            return Resolution(Kind.PLAIN, argument = "", rewrittenPrompt = trimmed)
        }
        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1).orEmpty().trim()
        return when (cmd) {
            "/clear" -> Resolution(Kind.CLEAR, arg)
            "/compact" -> Resolution(Kind.COMPACT, arg)
            "/autocompact", "/auto-compact", "/auto_compact" -> Resolution(Kind.AUTO_COMPACT, arg)
            "/cost" -> Resolution(Kind.COST, arg)
            "/context" -> Resolution(Kind.CONTEXT, arg)
            "/skills" -> Resolution(Kind.SKILLS, arg)
            "/btw" -> Resolution(Kind.BTW, arg, rewrittenPrompt = arg)
            "/goal" -> Resolution(Kind.GOAL, arg, rewrittenPrompt = arg)
            "/env" -> Resolution(Kind.ENV, arg, ENV_PROMPT)
            "/init" -> Resolution(Kind.INIT, arg, INIT_PROMPT)
            "/doctor" -> Resolution(Kind.DOCTOR, arg, DOCTOR_PROMPT)
            "/review" -> Resolution(Kind.REVIEW, arg, buildReviewPrompt(arg))
            "/plan" -> Resolution(Kind.PLAN, arg, buildPlanPrompt(arg, planSkillInstructions))
            else -> Resolution(Kind.SKILL, arg, rewrittenPrompt = trimmed)
        }
    }
}
