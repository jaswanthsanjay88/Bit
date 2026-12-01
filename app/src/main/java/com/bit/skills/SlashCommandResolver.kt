package com.bit.skills

/**
 * Ported from AndroidHarness: SlashCommands.
 * Pure slash-command dispatcher aligning built-in harness commands and Agent Skills.
 */
object SlashCommandResolver {

    enum class Kind {
        CLEAR, COMPACT, ENV, DOCTOR, INIT, PLAN, REVIEW, SKILL, PLAIN
    }

    data class BuiltinSpec(
        val command: String,
        val description: String,
        val kind: Kind
    )

    val BUILTIN_COMMANDS: List<BuiltinSpec> = listOf(
        BuiltinSpec("/plan", "Create a step-by-step plan before modifying files", Kind.PLAN),
        BuiltinSpec("/review", "Review current workspace/git diff for bugs & risks", Kind.REVIEW),
        BuiltinSpec("/init", "Explore workspace and generate or update AGENTS.md", Kind.INIT),
        BuiltinSpec("/doctor", "Run a diagnostic self-test across BIT harness tools", Kind.DOCTOR),
        BuiltinSpec("/env", "Inspect live Linux PRoot, toolchain, and workspace state", Kind.ENV),
        BuiltinSpec("/compact", "Summarize and compact long conversation history", Kind.COMPACT),
        BuiltinSpec("/clear", "Clear current chat and start a fresh session", Kind.CLEAR)
    )

    data class Resolution(
        val kind: Kind,
        val argument: String = "",
        val rewrittenPrompt: String? = null
    )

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
            "/env" -> Resolution(Kind.ENV, arg, ENV_PROMPT)
            "/init" -> Resolution(Kind.INIT, arg, INIT_PROMPT)
            "/doctor" -> Resolution(Kind.DOCTOR, arg, DOCTOR_PROMPT)
            "/review" -> Resolution(Kind.REVIEW, arg, buildReviewPrompt(arg))
            "/plan" -> Resolution(Kind.PLAN, arg, buildPlanPrompt(arg, planSkillInstructions))
            else -> Resolution(Kind.SKILL, arg, rewrittenPrompt = trimmed)
        }
    }
}
