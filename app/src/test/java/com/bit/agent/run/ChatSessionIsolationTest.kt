package com.bit.agent.run

import com.bit.agent.harness.model.ToolApprovalState
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskStep
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChatSessionIsolationTest {

    @Before
    fun setUp() {
        ChatSessionRegistry.clearForTests()
    }

    @After
    fun tearDown() {
        ChatSessionRegistry.clearForTests()
    }

    @Test
    fun twoConcurrentInterleavedRuns_stayStrictlyIsolatedPerChat() {
        val sessionA = ChatSessionRegistry.sessionFor("chat-A")
        val sessionB = ChatSessionRegistry.sessionFor("chat-B")
        val idleChat = ChatSessionRegistry.sessionFor("chat-C")

        sessionA.startRun("run-A1", "Chat A")
        sessionB.startRun("run-B1", "Chat B")

        sessionA.appendRawTextDelta("run-A1", "Here's ")
        sessionB.appendRawTextDelta("run-B1", "WordBloom ")
        sessionA.appendRawTextDelta("run-A1", "where things ")
        sessionB.appendRawTextDelta("run-B1", "APK ready.")
        sessionA.appendRawTextDelta("run-A1", "stand.")

        assertEquals("Here's where things stand.", sessionA.streamingText.value)
        assertEquals("WordBloom APK ready.", sessionB.streamingText.value)
        assertEquals("", idleChat.streamingText.value)
        assertTrue(sessionA.isGenerating.value)
        assertTrue(sessionB.isGenerating.value)
        assertFalse(idleChat.isGenerating.value)
        assertNull(idleChat.pendingApproval.value)
    }

    @Test
    fun staleRunEvents_areDroppedWhenNewRunStarts() {
        val session = ChatSessionRegistry.sessionFor("chat-A")
        session.startRun("run-1", "First")
        session.appendRawTextDelta("run-1", "Old ")

        session.startRun("run-2", "Second")
        session.appendRawTextDelta("run-1", "stale chunk")
        session.appendRawTextDelta("run-2", "Fresh reply")

        assertEquals("Fresh reply", session.streamingText.value)
    }

    @Test
    fun composerDraftsAndApprovals_areScopedPerChat() {
        val sessionA = ChatSessionRegistry.sessionFor("chat-A")
        val sessionB = ChatSessionRegistry.sessionFor("chat-B")

        sessionA.composerDraft.value = "Draft for A"
        sessionB.composerDraft.value = "Draft for B"

        sessionA.startRun("run-A", "Approval Chat")
        val deferred = CompletableDeferred<Boolean>()
        val step = TaskStep("s1", "Read config", "read_file", "{\"path\":\"config.json\"}", "ok")
        sessionA.setApproval(
            "run-A",
            AgentHarnessState.AwaitingApproval(step, "read_file", "{\"path\":\"config.json\"}", ToolApprovalState.Pending),
            deferred
        )

        assertNotNull(sessionA.pendingApproval.value)
        assertNull(sessionB.pendingApproval.value)
        assertEquals("Draft for A", sessionA.composerDraft.value)
        assertEquals("Draft for B", sessionB.composerDraft.value)
        assertEquals(1, ChatSessionRegistry.activeSummaries.value.size)
        assertEquals(ChatRunStatus.WAITING_APPROVAL, ChatSessionRegistry.activeSummaries.value.first().status)
    }

    @Test
    fun finishingRunA_doesNotClearRunB() {
        val sessionA = ChatSessionRegistry.sessionFor("chat-A")
        val sessionB = ChatSessionRegistry.sessionFor("chat-B")

        sessionA.startRun("run-A", "Task A")
        sessionB.startRun("run-B", "Task B")
        sessionA.finishRun("run-A")

        assertFalse(sessionA.isGenerating.value)
        assertTrue(sessionB.isGenerating.value)
        val remaining = ChatSessionRegistry.activeSummaries.value
        assertEquals(1, remaining.size)
        assertEquals("chat-B", remaining.first().chatId)
    }
}
