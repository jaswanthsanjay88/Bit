package com.bit.ui.screen.learn

import com.bit.agent.runtime.AgentRuntimeCoordinator
import com.bit.notification.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnParserAndNotificationsTest {

    @Test
    fun `learn lesson parser excludes draft lessons when includeDrafts is false`() {
        val sampleJson = """
            {
              "lessons": [
                {
                  "id": "pub-1",
                  "category": "Start here",
                  "tag": "BASICS",
                  "title": "First task",
                  "summary": "Summary",
                  "status": "published",
                  "sortOrder": 1,
                  "steps": [{"number": 1, "title": "Go", "detail": "Do it"}],
                  "callouts": [{"type": "TRY_SAYING_THIS", "title": "Try", "body": "Hello", "copyText": "Hello"}]
                },
                {
                  "id": "draft-1",
                  "category": "Tools",
                  "tag": "DRAFT",
                  "title": "Draft item",
                  "summary": "Not finished",
                  "status": "draft",
                  "sortOrder": 2
                }
              ]
            }
        """.trimIndent()

        val releaseList = LearnLessonParser.parseJson(sampleJson, includeDrafts = false)
        assertEquals(1, releaseList.size)
        assertEquals("pub-1", releaseList.first().id)

        val debugList = LearnLessonParser.parseJson(sampleJson, includeDrafts = true)
        assertEquals(2, debugList.size)
        assertTrue(debugList.last().isDraft)
    }

    @Test
    fun `notifications are suppressed only when target chat is visible in foreground`() {
        AgentRuntimeCoordinator.setForegroundVisibility(true)
        AgentRuntimeCoordinator.setVisibleChat("chat-visible")

        assertFalse(AgentRuntimeCoordinator.shouldNotifyForChat("chat-visible"))
        assertTrue(AgentRuntimeCoordinator.shouldNotifyForChat("chat-other"))

        AgentRuntimeCoordinator.setForegroundVisibility(false)
        assertTrue(AgentRuntimeCoordinator.shouldNotifyForChat("chat-visible"))

        // Reset clean state
        AgentRuntimeCoordinator.setForegroundVisibility(true)
        AgentRuntimeCoordinator.setVisibleChat(null)
    }

    @Test
    fun `chat notification IDs are stable per chat and kind`() {
        val a1 = NotificationHelper.chatNotificationId("chat-1", "approval")
        val a2 = NotificationHelper.chatNotificationId("chat-1", "approval")
        val r1 = NotificationHelper.chatNotificationId("chat-1", "result")
        val b1 = NotificationHelper.chatNotificationId("chat-2", "approval")

        assertEquals(a1, a2)
        assertNotEquals(a1, r1)
        assertNotEquals(a1, b1)
    }

    @Test
    fun `bundled learn lessons json parses 100 plus lessons with valid content`() {
        val candidates = listOf(
            java.io.File("src/main/assets/learn/lessons.json"),
            java.io.File("app/src/main/assets/learn/lessons.json")
        )
        val assetFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate learn/lessons.json in working dir ${java.io.File(".").absolutePath}")

        val jsonText = assetFile.readText(Charsets.UTF_8)
        val lessons = LearnLessonParser.parseJson(jsonText, includeDrafts = false)

        assertTrue("Expected at least 100 bundled published lessons, got ${lessons.size}", lessons.size >= 100)
        val ids = lessons.map { it.id }
        assertEquals("Lesson IDs must be unique", ids.size, ids.distinct().size)
        assertTrue(lessons.all { it.title.isNotBlank() && it.steps.isNotEmpty() })
    }
}
