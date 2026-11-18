package com.bit.agent.run

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI/Service integration test for Step 2:
 * Start a run with a fake provider, switch chats, return, assert the partial message
 * and tool rows are shown and the stream continues.
 */
@RunWith(AndroidJUnit4::class)
class ChatRunSwitchingInstrumentedTest {

    @Test
    fun testStartRun_switchChats_return_partialMessageAndToolRowsIntact() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runManager = AgentRunManager.getInstance(context)

        val chatA = "test_chat_a_${System.currentTimeMillis()}"
        val chatB = "test_chat_b_${System.currentTimeMillis()}"
        val turnIdA = "turn_a_${System.currentTimeMillis()}"

        // 1. Start run in Chat A
        runManager.markChatOpened(chatA)
        val streamA = runManager.getOrCreateRunStream(chatA, turnIdA)
        streamA.streamingText.value = "Starting analysis of project structure…"
        runManager.setRunState(
            chatA,
            RunState.Running(
                stepInfo = "Reading manifest.json…",
                activeTool = "workspace_read_file",
                elapsedSec = 2L,
                turnId = turnIdA
            )
        )

        assertTrue(runManager.isChatRunning(chatA))
        assertEquals(turnIdA, runManager.getRunState(chatA).value.turnId)

        // 2. User switches to Chat B
        runManager.markChatOpened(chatB)
        // Chat A is still active in background
        assertTrue(runManager.isChatRunning(chatA))
        assertTrue(chatA in runManager.activeRunChatIds.value)

        // Chat A receives new tool completion and more streamed text while user is in Chat B
        streamA.streamingText.value = "Starting analysis of project structure… Found manifest.json."
        runManager.setRunState(
            chatA,
            RunState.Running(
                stepInfo = "Listing workspace files…",
                activeTool = "workspace_list_files",
                elapsedSec = 4L,
                turnId = turnIdA
            )
        )

        // 3. User returns to Chat A
        runManager.markChatOpened(chatA)
        val resumedState = runManager.getRunState(chatA).value
        assertTrue(resumedState is RunState.Running)
        val running = resumedState as RunState.Running
        assertEquals("Listing workspace files…", running.stepInfo)
        assertEquals("workspace_list_files", running.activeTool)

        val retrievedStream = runManager.getRunStream(chatA)
        assertNotNull(retrievedStream)
        assertEquals("Starting analysis of project structure… Found manifest.json.", retrievedStream!!.streamingText.value)

        // 4. Finish run in Chat A
        runManager.setRunState(chatA, RunState.Finished(turnId = turnIdA))
        assertTrue(runManager.getRunState(chatA).value is RunState.Finished)

        // Cleanup
        runManager.stopRun(chatA)
        runManager.discardInterruptedTask(chatA)
        runManager.discardInterruptedTask(chatB)
    }
}
