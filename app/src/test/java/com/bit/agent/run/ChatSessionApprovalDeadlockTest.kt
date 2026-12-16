package com.bit.agent.run

import com.bit.agent.harness.model.ToolApprovalState
import com.bit.agent.harness.state.AgentHarnessState
import com.bit.agent.harness.state.TaskStep
import com.bit.agent.harness.tools.AskUserBatchRequest
import com.bit.agent.project.ProjectExecutionCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChatSessionApprovalDeadlockTest {

    @Before
    fun setUp() {
        ChatSessionRegistry.clearForTests()
        ProjectExecutionCoordinator.clear()
    }

    @After
    fun tearDown() {
        ChatSessionRegistry.clearForTests()
        ProjectExecutionCoordinator.clear()
    }

    private fun sampleApproval(tool: String = "write_file"): AgentHarnessState.AwaitingApproval {
        val step = TaskStep("step_1", "Run $tool", tool, "{}", "ok")
        return AgentHarnessState.AwaitingApproval(step, tool, "{}", ToolApprovalState.Pending)
    }

    private fun sampleBatch(): AskUserBatchRequest =
        AskUserBatchRequest(callId = "q_call_1", title = "Confirm", questions = emptyList())

    @Test
    fun supersededRunSetApproval_completesDeferredFalseAndReleasesWorkspaceLock() = runBlocking {
        val session = ChatSessionRegistry.sessionFor("chat-lock-1")
        session.startRun("run-1", "First turn")

        val gate1 = CompletableDeferred<Boolean>()
        val gateEntered = CompletableDeferred<Unit>()
        val run1Job = async(Dispatchers.Default) {
            ProjectExecutionCoordinator.withExecutionLock("proj-1", "default") {
                val accepted = session.setApproval("run-1", sampleApproval(), gate1)
                gateEntered.complete(Unit)
                if (accepted) gate1.await() else false
            }
        }

        withTimeout(1_000L) { gateEntered.await() }
        // Superseding run-1 with startRun("run-2") must unblock gate1 immediately
        session.startRun("run-2", "Retry turn")
        val firstOutcome = withTimeout(1_000L) { run1Job.await() }
        assertFalse(firstOutcome)
        assertTrue(gate1.isCompleted)

        // Now test the second race: run-2 already overwrote activeRunId BEFORE stale run-1 calls setApproval inside lock
        val staleGate = CompletableDeferred<Boolean>()
        val lockJob1 = async(Dispatchers.Default) {
            ProjectExecutionCoordinator.withExecutionLock("proj-2", "default") {
                val accepted = session.setApproval("run-1", sampleApproval(), staleGate)
                assertFalse("Stale runId must be rejected", accepted)
                if (accepted) staleGate.await() else false
            }
        }

        val approved = withTimeout(1_000L) { lockJob1.await() }
        assertFalse(approved)
        assertTrue("Rejected deferred must complete immediately", staleGate.isCompleted)
        assertFalse(staleGate.getCompleted())

        // Verify a second turn in the same workspace acquires the lock without hanging
        val ranSecond = withTimeout(1_000L) {
            ProjectExecutionCoordinator.withExecutionLock("proj-2", "default") { "unblocked" }
        }
        assertEquals("unblocked", ranSecond)
    }

    @Test
    fun forceResetIdleAndStartRun_unblockPendingApprovalAndQuestionDeferreds() = runBlocking {
        val session = ChatSessionRegistry.sessionFor("chat-reset")
        session.startRun("run-a", "Turn A")

        val approvalDeferred = CompletableDeferred<Boolean>()
        assertTrue(session.setApproval("run-a", sampleApproval(), approvalDeferred))

        val waiter = async(Dispatchers.Default) {
            ProjectExecutionCoordinator.withExecutionLock("proj-reset", "default") {
                approvalDeferred.await()
            }
        }

        delay(20)
        session.forceResetIdle()

        val result = withTimeout(1_000L) { waiter.await() }
        assertFalse("forceResetIdle must unblock awaiting approval with false", result)
        assertNull(session.pendingApproval.value)
        assertNull(session.pendingApprovalDeferred)

        // Verify startRun cancels lingering pendingQuestionDeferred
        session.startRun("run-b", "Turn B")
        val questionDeferred = CompletableDeferred<String>()
        assertTrue(session.setQuestionRequest("run-b", sampleApproval("ask_user"), sampleBatch(), questionDeferred, "{}"))
        session.startRun("run-c", "Turn C")

        assertTrue(questionDeferred.isCancelled)
        assertNull(session.activeQuestionBatch.value)
        assertNull(session.pendingQuestionDeferred)

        // Lock remains free for next turn
        val lockCheck = withTimeout(1_000L) {
            ProjectExecutionCoordinator.withExecutionLock("proj-reset", "default") { true }
        }
        assertTrue(lockCheck)
    }

    @Test
    fun staleQuestionRequest_cancelsDeferredImmediatelyInsteadOfHanging() = runBlocking {
        val session = ChatSessionRegistry.sessionFor("chat-q-stale")
        session.startRun("run-current", "Current")

        val staleQuestion = CompletableDeferred<String>()
        val accepted = session.setQuestionRequest(
            runId = "run-old",
            approval = sampleApproval("ask_user"),
            batch = sampleBatch(),
            deferred = staleQuestion,
            rawArgsJson = "{}"
        )

        assertFalse(accepted)
        assertTrue(staleQuestion.isCancelled)
        assertNull(session.pendingQuestionDeferred)
        val ex = runCatching { staleQuestion.await() }.exceptionOrNull()
        assertTrue(ex is CancellationException)
    }

    @Test
    fun resolvePendingQuestion_deliversPayloadWithoutCancellingDeferred() = runBlocking {
        val session = ChatSessionRegistry.sessionFor("chat-q-resolve")
        session.startRun("run-q-1", "Clarify")

        val questionDeferred = CompletableDeferred<String>()
        val accepted = session.setQuestionRequest(
            runId = "run-q-1",
            approval = sampleApproval("ask_user"),
            batch = sampleBatch(),
            deferred = questionDeferred,
            rawArgsJson = "{}"
        )
        assertTrue(accepted)
        assertTrue(ChatSessionRegistry.firstWaitingQuestionSessionOrNull() === session)

        val waiter = async(Dispatchers.Default) {
            questionDeferred.await()
        }
        delay(20)

        val expectedPayload = """{"answers":{"q1":"Compose"},"skipped":false}"""
        assertTrue(session.resolvePendingQuestion(expectedPayload))

        val delivered = withTimeout(1_000L) { waiter.await() }
        assertEquals(expectedPayload, delivered)
        assertFalse(questionDeferred.isCancelled)
        assertNull(session.pendingApproval.value)
        assertNull(session.activeQuestionBatch.value)
        assertNull(session.pendingQuestionDeferred)
        assertEquals(ChatRunStatus.RUNNING, session.runStatus.value)
    }
}
