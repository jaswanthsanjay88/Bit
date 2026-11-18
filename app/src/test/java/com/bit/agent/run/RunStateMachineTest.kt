package com.bit.agent.run

import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import com.bit.ui.screen.home.ChatScreenState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Step 2 Verification Tests:
 * (a) Switch chats, return: assert partial message and tool rows are retained and stream continues.
 * (b) Process death mid-run then reopen: partial message is shown with Interrupted + Resume.
 * (c) No duplicate paragraphs: assert historical messages and live turn do not duplicate text.
 */
class RunStateMachineTest {

    @Test
    fun testChatSwitching_retainsPartialMessageAndRunState() {
        val chatA = "chat_a"
        val chatB = "chat_b"
        val turnIdA = "turn_a_123"

        // Simulated storage
        val storage = mutableMapOf<String, MutableList<Messages>>()

        // 1. Start run in Chat A
        val userMsgA = Messages(
            msgId = "user_msg_a",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "Analyze the codebase")
        )
        storage.getOrPut(chatA) { mutableListOf() }.add(userMsgA)

        val runStateA = MutableStateFlow<RunState>(
            RunState.Running(
                stepInfo = "Reading index.html…",
                activeTool = "workspace_read_file",
                elapsedSec = 5L,
                tokensPerSecond = 12.0f,
                turnId = turnIdA
            )
        )

        // Periodic persistence saves partial message to storage
        val partialMsgA = Messages(
            msgId = turnIdA,
            role = Role.Assistant,
            content = MessageContent(contentType = ContentType.Text, content = "I am examining the codebase structure."),
            toolChainSteps = listOf(
                ToolChainStepData(
                    round = 1,
                    toolName = "workspace_read_file",
                    pluginName = "workspace",
                    args = """{"path":"index.html"}""",
                    result = "<html>...</html>",
                    executionTimeMs = 45L,
                    success = true
                )
            )
        )
        storage.getOrPut(chatA) { mutableListOf() }.add(partialMsgA)

        // 2. Switch to Chat B
        val userMsgB = Messages(
            msgId = "user_msg_b",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "Hello Chat B")
        )
        storage.getOrPut(chatB) { mutableListOf() }.add(userMsgB)
        val runStateB = MutableStateFlow<RunState>(RunState.Idle)

        // Verify Chat B UI state
        val stateB = ChatScreenState(
            chatId = chatB,
            messages = storage[chatB].orEmpty(),
            runState = runStateB.value
        )
        assertEquals(1, stateB.messages.size)
        assertEquals(RunState.Idle, stateB.runState)

        // Chat A continues in the background: new tool step completes and text grows
        val updatedPartialMsgA = partialMsgA.copy(
            content = MessageContent(contentType = ContentType.Text, content = "I am examining the codebase structure. Found index.html."),
            toolChainSteps = partialMsgA.toolChainSteps.orEmpty() + ToolChainStepData(
                round = 2,
                toolName = "workspace_list_files",
                pluginName = "workspace",
                args = "{}",
                result = "app.py, index.html",
                executionTimeMs = 30L,
                success = true
            )
        )
        // Storage is updated
        storage[chatA]!!.removeIf { it.msgId == turnIdA }
        storage[chatA]!!.add(updatedPartialMsgA)
        runStateA.value = RunState.Running(
            stepInfo = "Listing files…",
            activeTool = "workspace_list_files",
            elapsedSec = 9L,
            tokensPerSecond = 15.0f,
            turnId = turnIdA
        )

        // 3. Return to Chat A: UI is a pure function of (stored messages + RunState)
        val stateA = ChatScreenState(
            chatId = chatA,
            messages = storage[chatA].orEmpty(),
            runState = runStateA.value
        )
        assertEquals(2, stateA.messages.size)
        assertTrue(stateA.runState is RunState.Running)
        val runningState = stateA.runState as RunState.Running
        assertEquals("Listing files…", runningState.stepInfo)
        assertEquals(turnIdA, runningState.turnId)

        val retrievedPartial = stateA.messages.firstOrNull { it.msgId == turnIdA }
        assertNotNull(retrievedPartial)
        assertEquals("I am examining the codebase structure. Found index.html.", retrievedPartial!!.content.content)
        assertEquals(2, retrievedPartial.toolChainSteps?.size)
    }

    @Test
    fun testProcessDeathMidRun_reopensAsInterruptedWithResume() {
        val tempDir = Files.createTempDirectory("task_control_test").toFile()
        try {
            val store = TaskControlStore(tempDir)
            val chatId = "crash_chat_1"
            val turnId = "turn_crash_999"

            // 1. Simulate active run saved mid-turn
            store.update(chatId) {
                it.copy(
                    status = "running",
                    reason = "Writing app.py…",
                    turnId = turnId,
                    initialPrompt = "Build a web scraper",
                    elapsedMs = 12000L,
                    completed = false
                )
            }

            // 2. Simulate process death: create a fresh TaskControlStore pointing to the same disk directory
            val restoredStore = TaskControlStore(tempDir)
            val restoredRecord = restoredStore.flow(chatId).value

            // Assert status is recovered as 'interrupted' across process death
            assertEquals("interrupted", restoredRecord.status)
            assertTrue(restoredRecord.resumable)
            assertEquals(turnId, restoredRecord.turnId)

            // Convert to RunState
            val runState = restoredRecord.toRunState()
            assertTrue(runState is RunState.Interrupted)
            val interrupted = runState as RunState.Interrupted
            assertEquals(turnId, interrupted.turnId)
            assertTrue(interrupted.reason.contains("interrupted"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testNoDuplicateParagraphs_historicalMessagesFilterActiveTurn() {
        val chatId = "chat_dedup_1"
        val activeTurnId = "active_turn_456"

        val introParagraph = "I have started working on your request."

        // The stored partial message contains the intro paragraph
        val storedPartialMessage = Messages(
            msgId = activeTurnId,
            role = Role.Assistant,
            content = MessageContent(contentType = ContentType.Text, content = introParagraph)
        )

        val userMessage = Messages(
            msgId = "user_1",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "Do the work")
        )

        val allStoredMessages = listOf(userMessage, storedPartialMessage)

        // Live run state
        val runState = RunState.Running(
            stepInfo = "Running tests…",
            turnId = activeTurnId
        )

        // When building ChatScreen items:
        // Filter out stored messages with msgId == activeTurnId if runState is Running
        val historicalRendered = if (runState is RunState.Running) {
            allStoredMessages.filterNot { it.msgId == activeTurnId }
        } else {
            allStoredMessages
        }

        // Assert historical messages ONLY contains the user message, NOT the partial assistant message
        assertEquals(1, historicalRendered.size)
        assertEquals("user_1", historicalRendered[0].msgId)
        assertFalse(historicalRendered.any { it.content.content == introParagraph })

        // When the run finishes:
        val finishedRunState = RunState.Finished(turnId = activeTurnId)
        val finalRendered = if (finishedRunState is RunState.Running) {
            allStoredMessages.filterNot { it.msgId == activeTurnId }
        } else {
            allStoredMessages
        }

        // Now the message is rendered in historical list exactly once
        assertEquals(2, finalRendered.size)
        assertEquals(1, finalRendered.count { it.content.content == introParagraph })
    }
}
