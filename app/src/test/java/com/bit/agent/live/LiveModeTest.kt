package com.bit.agent.live

import com.bit.data.LiveModeAccess
import com.bit.data.LiveModeSettings
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveModeTest {

    @Test
    fun `systemPrompt reflects each access level cleanly`() {
        val talk = LiveMode.systemPrompt(LiveModeAccess.TALK)
        assertTrue(talk.contains("You have no tools"))

        val read = LiveMode.systemPrompt(LiveModeAccess.READ)
        assertTrue(read.contains("read-only tools"))
        assertFalse(read.contains(LiveMode.START_TASK_TOOL))

        val tasks = LiveMode.systemPrompt(LiveModeAccess.START_TASKS)
        assertTrue(tasks.contains(LiveMode.START_TASK_TOOL))
    }

    @Test
    fun `startTaskSchema and briefFrom parse brief correctly`() {
        val schema = LiveMode.startTaskSchema()
        assertEquals(LiveMode.START_TASK_TOOL, schema.function.name)
        assertTrue("brief" in schema.function.parameters.properties)

        assertEquals("Fix login bug", LiveMode.briefFrom("""{"brief":"  Fix login bug "}"""))
        assertNull(LiveMode.briefFrom("""{"brief":"   "}"""))
        assertNull(LiveMode.briefFrom("invalid-json"))
    }

    @Test
    fun `requestMessages wraps chat transcript on first user turn only`() {
        val convo = listOf(
            "user" to "First question",
            "assistant" to "First reply",
            "user" to "Follow up"
        )
        val withTranscript = LiveMode.requestMessages("User: Earlier msg", convo)
        assertEquals(3, withTranscript.size)
        assertTrue(withTranscript[0].second.startsWith("<chat_transcript>\nUser: Earlier msg\n</chat_transcript>"))
        assertEquals("Follow up", withTranscript[2].second)
    }

    @Test
    fun `LiveTranscript format and parse round-trip preserves exchanges and card detection`() {
        val exchanges = listOf(
            LiveExchange("How do I structure auth?", "Use token refresh in a repository layer."),
            LiveExchange("Should we start building now?", "")
        )
        val formatted = LiveTranscript.format(exchanges)
        val msg = Messages(
            msgId = LiveTranscript.messageId("session-123"),
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = formatted)
        )
        assertTrue(LiveTranscript.isTranscript(msg))
        assertEquals(exchanges, LiveTranscript.parse(formatted))
        assertEquals("How do I structure auth?", LiveTranscript.titleSource(formatted))

        val normalUser = Messages(
            msgId = "u-1",
            role = Role.User,
            content = MessageContent(contentType = ContentType.Text, content = "Hello")
        )
        assertFalse(LiveTranscript.isTranscript(normalUser))
    }

    @Test
    fun `LiveModeSettings defaults match AndroidHarness specification`() {
        val defaults = LiveModeSettings()
        assertNotNull(defaults)
        assertEquals(LiveModeAccess.READ, defaults.access)
        assertTrue(defaults.speakReplies)
        assertEquals(1_200, defaults.silenceMs)
        assertNull(defaults.modelId)
    }
}
