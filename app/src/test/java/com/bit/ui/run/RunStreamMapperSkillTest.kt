package com.bit.ui.run

import com.bit.agent.harness.event.StepStatus
import com.bit.ui.bitbot.AgentRunPhase
import com.bit.ui.bitbot.AvatarStateMapper
import com.bit.ui.bitbot.BitExpression
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunStreamMapperSkillTest {

    @Test
    fun `skill_view and read_file on SKILL_md map to visible Skill step with Loaded or Reading label`() {
        val runningSkill = RunStreamMapper.formatRawStep(
            id = "s1",
            tool = "skill_view",
            rawArgs = """{"name":"frontend-design"}""",
            output = null,
            status = StepStatus.Running,
            durationMs = 0L
        )
        assertEquals(ActionKind.Skill, runningSkill.kind)
        assertEquals("Reading skill", runningSkill.verb)
        assertEquals("frontend-design", runningSkill.target)

        val doneReadSkillFile = RunStreamMapper.formatRawStep(
            id = "s2",
            tool = "read_file",
            rawArgs = """{"path":"/workspace/.agent/skills/api-design/SKILL.md"}""",
            output = "# API Design",
            status = StepStatus.Done,
            durationMs = 120L
        )
        assertEquals(ActionKind.Skill, doneReadSkillFile.kind)
        assertEquals("Loaded skill", doneReadSkillFile.verb)
        assertEquals("api-design", doneReadSkillFile.target)
    }

    @Test
    fun `compactStreamItems never collapses skill loading steps into explore groups`() {
        val read1 = RunStreamMapper.stepToStreamItem(
            tool = "read_file",
            rawArgs = """{"path":"src/Main.kt"}""",
            output = "code",
            durationMs = 50L,
            status = ActionStatus.Done,
            id = "r1"
        )
        val skillStep = RunStreamMapper.stepToStreamItem(
            tool = "use_skill",
            rawArgs = """{"skill":"frontend-design"}""",
            output = "loaded",
            durationMs = 10L,
            status = ActionStatus.Done,
            id = "sk1"
        )
        val read2 = RunStreamMapper.stepToStreamItem(
            tool = "read_file",
            rawArgs = """{"path":"src/App.kt"}""",
            output = "code",
            durationMs = 40L,
            status = ActionStatus.Done,
            id = "r2"
        )

        val compacted = RunStreamMapper.compactStreamItems(listOf(read1, skillStep, read2), isLiveStream = true)
        val skillAction = compacted.filterIsInstance<RunStreamItem.Action>().firstOrNull { it.kind == ActionKind.Skill }
        assertTrue("Skill action must remain individually visible in chat stream", skillAction != null)
        assertEquals("frontend-design", skillAction?.target)
        assertEquals("Loaded skill", skillAction?.verb)
    }

    @Test
    fun `avatar state mapper shows thinking animation on initial stream start and searching animation with query`() {
        val startingStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.Starting(id = "start", label = "Thinking…")
            ),
            finalReplyText = null,
            summary = null
        )
        val thinkState = AvatarStateMapper.map(
            stream = startingStream,
            isGenerating = true,
            isStreamingTokens = false
        )
        assertEquals(AgentRunPhase.THINKING, thinkState.phase)
        assertEquals(BitExpression.Thinking, thinkState.expression)

        val searchingStream = MappedRunStream(
            bodyItems = persistentListOf(
                RunStreamItem.WebSearch(
                    id = "ws1",
                    queries = persistentListOf("PocketPal llama.rn speed"),
                    status = WebSearchStatus.Searching,
                    sources = persistentListOf(),
                    startedAt = 1L,
                    endedAt = null,
                    groupCount = 1
                )
            ),
            finalReplyText = null,
            summary = null
        )
        val searchState = AvatarStateMapper.map(
            stream = searchingStream,
            isGenerating = true,
            isStreamingTokens = false
        )
        assertEquals(AgentRunPhase.SEARCHING, searchState.phase)
        assertEquals(BitExpression.WebSearching, searchState.expression)
        assertTrue(searchState.label.contains("PocketPal llama.rn speed"))
    }
}
