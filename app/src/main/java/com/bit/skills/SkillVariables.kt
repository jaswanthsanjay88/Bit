package com.bit.skills

/**
 * Ported from AndroidHarness: SkillVariables & SkillHostNotes.
 * Expands ${CLAUDE_SKILL_DIR}, ${CLAUDE_PLUGIN_ROOT}, and ${CLAUDE_PROJECT_DIR}
 * so skills & scripts resolve cleanly against mounted `/skills/<slug>` and `/workspace`.
 */
object SkillVariables {
    private const val NAMES = "CLAUDE_SKILL_DIR|CLAUDE_PLUGIN_ROOT|CLAUDE_PROJECT_DIR"
    private val variable = Regex("\\$(?:\\{($NAMES)\\}|($NAMES)(?![A-Za-z0-9_]))")

    fun expand(text: String, skillDir: String?, pluginRoot: String?, projectDir: String?): String {
        if ('$' !in text) return text
        return variable.replace(text) { match ->
            val value = when (match.groupValues[1].ifEmpty { match.groupValues[2] }) {
                "CLAUDE_SKILL_DIR" -> skillDir
                "CLAUDE_PLUGIN_ROOT" -> pluginRoot
                else -> projectDir
            }
            value ?: match.value
        }
    }
}

object SkillHostNotes {
    private val delegation = Regex("subagent_type|\\bAgent tool\\b|\\bTask tool\\b", RegexOption.IGNORE_CASE)

    fun forBody(body: String): String =
        if (!delegation.containsMatchIn(body)) ""
        else "Note: where this skill mentions Agent or Task tool, use `invoke_subagent` with `role` and `goal`. Calling it multiple times runs independent subagents.\n\n"
}
