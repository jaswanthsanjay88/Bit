package com.bit.api.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolFailurePolicyTest {

    @Test
    fun `missing assets dependencies and stale edits remain retryable after repair`() {
        for (failure in listOf(
            "exit code: 1\nstderr: ENOENT: no such file site/base.css",
            "exit code: 127\nstderr: vite: command not found",
            "File does not exist: site.js",
            "old_string does not match current contents",
            "Shizuku is unavailable"
        )) {
            assertNull(failure, ToolFailurePolicy.immutableToolFailureHint(false, failure))
        }
    }

    @Test
    fun `only invocation failures are cached and command output cannot impersonate them`() {
        assertNotNull(ToolFailurePolicy.immutableToolFailureHint(false, "Invalid tool arguments: malformed JSON"))
        assertNotNull(ToolFailurePolicy.immutableToolFailureHint(false, "Missing required argument: path"))
        assertNotNull(ToolFailurePolicy.immutableToolFailureHint(false, "Unknown tool: fake_tool"))
        assertNull(ToolFailurePolicy.immutableToolFailureHint(false, "exit code: 1\nstdout: Invalid tool arguments: fixture"))
        assertNull(ToolFailurePolicy.immutableToolFailureHint(true, "Unknown tool: fixture"))
    }

    @Test
    fun `empty arguments name the required fields and stay retryable`() {
        val schema = Json.parseToJsonElement(
            """{"type":"object","properties":{"path":{},"content":{}},"required":["path","content"]}"""
        ).jsonObject

        val hint = ToolFailurePolicy.emptyArgumentsHint("write_file", " {} ", schema)
        assertNotNull(hint)
        assertTrue(hint!!.startsWith("write_file received empty or missing required arguments"))
        assertTrue(hint.endsWith("Required: [path, content]."))

        assertNotNull(ToolFailurePolicy.emptyArgumentsHint("write_file", "", schema))
        assertNull(ToolFailurePolicy.immutableToolFailureHint(false, "$hint\nMissing required argument: path"))
        assertNull(ToolFailurePolicy.emptyArgumentsHint("write_file", """{"path":"x"}""", schema))

        val emptyReqSchema = Json.parseToJsonElement("""{"type":"object","properties":{}}""").jsonObject
        assertNull(ToolFailurePolicy.emptyArgumentsHint("git_log", "{}", emptyReqSchema))
    }

    @Test
    fun `empty arguments helper with list overload works identically`() {
        val hint = ToolFailurePolicy.emptyArgumentsHint("edit_file", "{}", listOf("path", "command"))
        assertNotNull(hint)
        assertTrue(hint!!.contains("path, command"))
        assertNull(ToolFailurePolicy.emptyArgumentsHint("edit_file", """{"path":"foo"}""", listOf("path")))
    }

    @Test
    fun `toolCallSignature normalizes whitespace in JSON`() {
        val sig1 = ToolFailurePolicy.toolCallSignature("read_file", " { \"path\" : \"a.txt\" } ")
        val sig2 = ToolFailurePolicy.toolCallSignature("read_file", "{\"path\":\"a.txt\"}")
        assertEquals(sig1, sig2)
    }
}
