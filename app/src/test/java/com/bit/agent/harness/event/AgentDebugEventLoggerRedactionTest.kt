package com.bit.agent.harness.event

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDebugEventLoggerRedactionTest {

    @Test
    fun testOpenAiKeyRedaction() {
        val raw = "Authorization: Bearer sk-1234567890abcdef1234567890abcdef"
        val redacted = AgentDebugEventLogger.redact(raw)
        assertFalse(redacted.contains("sk-1234567890abcdef1234567890abcdef"))
        assertTrue(redacted.contains("[REDACTED_API_KEY]"))
    }

    @Test
    fun testAnthropicKeyRedaction() {
        val raw = "Connecting to Anthropic with key sk-ant-api03-abcdef1234567890abcdef1234567890"
        val redacted = AgentDebugEventLogger.redact(raw)
        assertFalse(redacted.contains("sk-ant-api03-abcdef1234567890abcdef1234567890"))
        assertTrue(redacted.contains("[REDACTED_API_KEY]"))
    }

    @Test
    fun testGoogleApiKeyRedaction() {
        val raw = "Gemini endpoint: https://generativelanguage.googleapis.com/v1beta?key=AIzaSyA1234567890abcdef1234567890abcde"
        val redacted = AgentDebugEventLogger.redact(raw)
        assertFalse(redacted.contains("AIzaSyA1234567890abcdef1234567890abcde"))
        assertTrue(redacted.contains("[REDACTED_API_KEY]"))
    }

    @Test
    fun testBearerTokenRedaction() {
        val raw = "Header: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIi"
        val redacted = AgentDebugEventLogger.redact(raw)
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIi"))
        assertTrue(redacted.contains("Bearer [REDACTED_TOKEN]"))
    }

    @Test
    fun testJsonFieldRedaction() {
        val raw = """{"api_key": "my_super_secret_token_12345", "status": "ok"}"""
        val redacted = AgentDebugEventLogger.redact(raw)
        assertFalse(redacted.contains("my_super_secret_token_12345"))
        assertTrue(redacted.contains("\"api_key\": \"[REDACTED]\""))
        assertTrue(redacted.contains("\"status\": \"ok\""))
    }

    @Test
    fun testNonSensitivePayloadPreserved() {
        val normal = "Writing app.py with 14 lines added"
        val redacted = AgentDebugEventLogger.redact(normal)
        assertEquals(normal, redacted)
    }
}
