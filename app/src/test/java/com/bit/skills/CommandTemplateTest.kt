package com.bit.skills

import com.bit.agent.harness.event.AgentDebugEventLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandTemplateTest {

    @Test
    fun testArgumentsSubstitution_claudeAndGeminiSyntax() {
        val body = "Inspect \$1 in \$2.\nFull request: \$ARGUMENTS\nAlias: {{args}}"
        val filled = CommandTemplate.arguments(body, "index.html styling")
        assertTrue(filled.contains("Inspect index.html in styling."))
        assertTrue(filled.contains("Full request: index.html styling"))
        assertTrue(filled.contains("Alias: index.html styling"))
    }

    @Test
    fun testSkillVariables_expandsClaudeDirs() {
        val body = "python3 \${CLAUDE_SKILL_DIR}/scripts/search.py && ls \$CLAUDE_PROJECT_DIR"
        val expanded = SkillVariables.expand(
            body,
            skillDir = "/skills/ui-ux-pro-max",
            pluginRoot = "/skills/ui-ux-pro-max",
            projectDir = "/workspace"
        )
        assertEquals("python3 /skills/ui-ux-pro-max/scripts/search.py && ls /workspace", expanded)
    }

    @Test
    fun testSlashCommandResolver_builtinCommands() {
        val clear = SlashCommandResolver.resolve("/clear")
        assertEquals(SlashCommandResolver.Kind.CLEAR, clear.kind)

        val plan = SlashCommandResolver.resolve("/plan add dark mode")
        assertEquals(SlashCommandResolver.Kind.PLAN, plan.kind)
        assertTrue(plan.rewrittenPrompt!!.contains("Task: add dark mode"))

        val skill = SlashCommandResolver.resolve("/ui-ux-pro-max polish game board")
        assertEquals(SlashCommandResolver.Kind.SKILL, skill.kind)
        assertEquals("polish game board", skill.argument)
    }

    @Test
    fun testDebugEventLogger_neverBreaksJsonOnJsTokenAssignment() {
        // Regression test for run_20261125_112047.log line 1069 crash:
        // streaming JS containing `out.muted_token = ...` previously broke JSON with Unterminated object.
        AgentDebugEventLogger.log(
            "model_chunk",
            "call_1",
            mapOf("tool" to "browser_eval", "chunk" to "out.muted_token = getComputedStyle(el).color;")
        )
    }
}
