package com.bit.agent.runtime

import com.bit.agent.harness.coding.ShadowGitManager
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.notification.NotificationHelper
import com.bit.viewmodel.ChatViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class NotificationMessageAndShadowGitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDownCoordinatorState() {
        AgentRuntimeCoordinator.setVisibleChat(null)
        AgentRuntimeCoordinator.setForegroundVisibility(false)
    }

    @Test
    fun `shouldNotifyForChat only suppresses currently visible foreground chat`() {
        AgentRuntimeCoordinator.setForegroundVisibility(true)
        AgentRuntimeCoordinator.setVisibleChat(null)

        // Foreground on home/draft/settings (visibleChatId == null) must still notify for background chats
        assertTrue(AgentRuntimeCoordinator.shouldNotifyForChat("chat-a"))

        // Viewing chat-a suppresses alerts for chat-a only, while allowing chat-b alerts
        AgentRuntimeCoordinator.setVisibleChat("chat-a")
        assertFalse(AgentRuntimeCoordinator.shouldNotifyForChat("chat-a"))
        assertTrue(AgentRuntimeCoordinator.shouldNotifyForChat("chat-b"))

        // Backgrounded app always notifies for valid chats
        AgentRuntimeCoordinator.setForegroundVisibility(false)
        assertTrue(AgentRuntimeCoordinator.shouldNotifyForChat("chat-a"))
        assertFalse(AgentRuntimeCoordinator.shouldNotifyForChat(""))
        assertFalse(AgentRuntimeCoordinator.shouldNotifyForChat(null))
    }

    @Test
    fun `distinctResultNotificationId does not collide for same chat or different kinds`() {
        val ids = (1..10).map { idx ->
            val kind = if (idx % 2 == 0) "finished" else "failed"
            NotificationHelper.distinctResultNotificationId("chat-123", kind)
        }
        assertEquals(10, ids.toSet().size)
        assertNotEquals(
            NotificationHelper.distinctResultNotificationId("chat-a", "finished"),
            NotificationHelper.distinctResultNotificationId("chat-b", "finished")
        )
    }

    @Test
    fun `sanitizeLoadedMessages keeps repeated user prompt after stopped turn with distinct msgId`() {
        val firstSend = Messages(
            msgId = "u1",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "check repo status")
        )
        val duplicateDbRow = firstSend.copy()
        val stoppedResend = Messages(
            msgId = "u2",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "check repo status")
        )

        val cleaned = ChatViewModel.sanitizeLoadedMessages(listOf(firstSend, duplicateDbRow, stoppedResend))

        assertEquals(2, cleaned.size)
        assertEquals(listOf("u1", "u2"), cleaned.map { it.msgId })
    }

    @Test
    fun `ShadowGitManager concurrent snapshot and deletion skips linux and remains thread safe`() {
        val workspaceRoot = tempFolder.newFolder("workspace")
        val appFilesDir = tempFolder.newFolder("app_files")

        val userFile = File(workspaceRoot, "notes.txt").apply { writeText("hello") }
        val otherFile = File(workspaceRoot, "main.py").apply { writeText("print(1)") }
        val linuxBin = File(workspaceRoot, "linux/bin/sh").apply {
            parentFile?.mkdirs()
            writeText("#!/bin/sh\necho hi\n")
        }
        assertTrue(linuxBin.exists())

        val executor = Executors.newFixedThreadPool(4)
        val startGate = CountDownLatch(1)
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())

        // 3 snapshot workers + 1 delete worker racing against workspace files
        val futures = (1..3).map { workerIdx ->
            executor.submit {
                try {
                    startGate.await(5, TimeUnit.SECONDS)
                    repeat(4) { iter ->
                        ShadowGitManager.createSnapshot(
                            projectRoot = workspaceRoot,
                            turnId = "turn_${workerIdx}_$iter",
                            description = "concurrent test",
                            projectId = "proj-1",
                            appFilesDir = appFilesDir
                        )
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        } + listOf(
            executor.submit {
                try {
                    startGate.await(5, TimeUnit.SECONDS)
                    userFile.delete()
                    File(workspaceRoot, "ephemeral.txt").apply {
                        writeText("temp")
                        delete()
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        )

        startGate.countDown()
        futures.forEach { it.get(30, TimeUnit.SECONDS) }
        executor.shutdownNow()

        assertTrue("Expected no concurrent errors but got: $errors", errors.isEmpty())
        assertTrue("otherFile should remain untouched", otherFile.exists())

        // Verify fallback or shadow storage never archived linux/ internals
        val storageRoot = File(appFilesDir, "shadow_git/proj-1")
        val archivedLinuxFiles = storageRoot.walkTopDown()
            .filter { it.isFile && it.invariantSeparatorsPath.contains("/linux/") }
            .toList()
        assertTrue("linux/ files must not be copied into shadow snapshots", archivedLinuxFiles.isEmpty())
    }
}
