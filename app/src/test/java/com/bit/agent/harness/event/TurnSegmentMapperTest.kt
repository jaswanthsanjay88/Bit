package com.bit.agent.harness.event

import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnSegmentMapperTest {

    @Test
    fun testStoreLoadReRenderRoundTripFidelity() {
        val originalMessage = Messages(
            msgId = "turn_12345",
            role = Role.Assistant,
            content = MessageContent(
                contentType = ContentType.Text,
                content = "I have fixed the backend API and created the frontend application."
            ),
            timestamp = 1700000000000L,
            executionSteps = ThinkingUi(
                turnId = "turn_12345",
                startedAtMs = 1700000000000L,
                steps = listOf(
                    StepUi(
                        id = "thought_1",
                        kind = StepKind.Thinking,
                        label = "Thinking…",
                        status = StepStatus.Done,
                        startedAtMs = 1700000000100L,
                        endedAtMs = 1700000000500L,
                        detail = "Analyzing requirements and inspecting workspace files..."
                    )
                ),
                endedAtMs = 1700000005000L
            ),
            toolChainSteps = listOf(
                ToolChainStepData(
                    round = 1,
                    toolName = "workspace_write_file",
                    pluginName = "workspace",
                    args = """{"path":"backend/app.py","content":"print('hello')"}""",
                    result = "File backend/app.py written successfully",
                    executionTimeMs = 120L,
                    success = true,
                    toolCallId = "call_write_app_py"
                ),
                ToolChainStepData(
                    round = 2,
                    toolName = "workspace_shell",
                    pluginName = "builtin",
                    args = "python backend/app.py",
                    result = "hello",
                    executionTimeMs = 250L,
                    success = true,
                    toolCallId = "call_shell_test"
                )
            ),
            interrupted = false
        )

        // 1. Initial Mapping: Messages -> TurnSegments
        val segmentsFirstPass = TurnSegmentMapper.messagesToSegments(originalMessage)
        assertEquals(4, segmentsFirstPass.size)

        // Order check: Thought -> FileOp -> Tool -> Commentary
        assertTrue(segmentsFirstPass[0] is TurnSegment.Thought)
        assertTrue(segmentsFirstPass[1] is TurnSegment.FileOp)
        assertTrue(segmentsFirstPass[2] is TurnSegment.Tool)
        assertTrue(segmentsFirstPass[3] is TurnSegment.Commentary)

        val fileOp = segmentsFirstPass[1] as TurnSegment.FileOp
        assertEquals("backend/app.py", fileOp.path)
        assertEquals("call_write_app_py", fileOp.id)

        val toolOp = segmentsFirstPass[2] as TurnSegment.Tool
        assertEquals("workspace_shell", toolOp.tool)
        assertEquals("call_shell_test", toolOp.id)

        // 2. Reconstruct: TurnSegments -> Messages
        val reconstructedMessage = TurnSegmentMapper.segmentsToMessage(segmentsFirstPass, originalMessage)
        assertEquals(originalMessage.msgId, reconstructedMessage.msgId)
        assertEquals(originalMessage.content.content, reconstructedMessage.content.content)
        assertEquals(2, reconstructedMessage.toolChainSteps?.size)
        assertFalse(reconstructedMessage.interrupted)

        // 3. Re-render round-trip: Reconstructed Messages -> TurnSegments
        val segmentsSecondPass = TurnSegmentMapper.messagesToSegments(reconstructedMessage)
        assertEquals(segmentsFirstPass.size, segmentsSecondPass.size)

        for (i in segmentsFirstPass.indices) {
            val seg1 = segmentsFirstPass[i]
            val seg2 = segmentsSecondPass[i]
            assertEquals("Segment type match at $i", seg1::class, seg2::class)
            assertEquals("Segment ID match at $i", seg1.id, seg2.id)
            if (seg1 is TurnSegment.Thought && seg2 is TurnSegment.Thought) {
                assertEquals(seg1.text, seg2.text)
            }
            if (seg1 is TurnSegment.Commentary && seg2 is TurnSegment.Commentary) {
                assertEquals(seg1.text, seg2.text)
            }
            if (seg1 is TurnSegment.FileOp && seg2 is TurnSegment.FileOp) {
                assertEquals(seg1.path, seg2.path)
            }
            if (seg1 is TurnSegment.Tool && seg2 is TurnSegment.Tool) {
                assertEquals(seg1.tool, seg2.tool)
            }
        }
    }

    @Test
    fun testSimpleDirectAnswerMapping() {
        val directMessage = Messages(
            msgId = "turn_direct",
            role = Role.Assistant,
            content = MessageContent(
                contentType = ContentType.Text,
                content = "Paris is the capital of France."
            )
        )

        val segments = TurnSegmentMapper.messagesToSegments(directMessage)
        assertEquals(1, segments.size)
        assertTrue(segments[0] is TurnSegment.Commentary)
        assertEquals("Paris is the capital of France.", (segments[0] as TurnSegment.Commentary).text)

        val roundTrip = TurnSegmentMapper.segmentsToMessage(segments, directMessage)
        assertEquals(directMessage.content.content, roundTrip.content.content)
    }

    @Test
    fun testInterruptedStatusMapping() {
        val interruptedMessage = Messages(
            msgId = "turn_stopped",
            role = Role.Assistant,
            content = MessageContent(
                contentType = ContentType.Text,
                content = "Stopped midway."
            ),
            interrupted = true
        )

        val segments = TurnSegmentMapper.messagesToSegments(interruptedMessage)
        assertEquals(2, segments.size)
        assertTrue(segments.any { it is TurnSegment.Status && it.message == "Interrupted" })
        assertTrue(segments.any { it is TurnSegment.Commentary })

        val reconstructed = TurnSegmentMapper.segmentsToMessage(segments, interruptedMessage)
        assertTrue(reconstructed.interrupted)
    }

    @Test
    fun testFeatureFlagToggling() {
        AgentFeatureFlags.isUnifiedSegmentTimelineEnabled = true
        assertTrue(AgentFeatureFlags.isUnifiedSegmentTimelineEnabled)

        AgentFeatureFlags.isUnifiedSegmentTimelineEnabled = false
        assertFalse(AgentFeatureFlags.isUnifiedSegmentTimelineEnabled)

        AgentFeatureFlags.isUnifiedSegmentTimelineEnabled = true
    }
}
