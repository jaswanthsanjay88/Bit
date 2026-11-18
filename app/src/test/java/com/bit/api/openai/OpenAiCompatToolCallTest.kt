package com.bit.api.openai

import com.bit.api.OpenAiFunctionCall
import com.bit.api.OpenAiToolCall
import com.bit.api.PendingToolCall
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Ported from AndroidHarness (com.androidharness.app.llm.OpenAiCompatToolCallTest), MIT License.
 * Regression tests for streamed tool-call accumulation:
 * Gateways in the wild stream parallel tool calls with every fragment carrying index 0,
 * and echo the call id on every fragment. The accumulator must keep calls separate by
 * ID and never lose argument fragments.
 */
class OpenAiCompatToolCallTest {

    private val pendingToolCalls = linkedMapOf<String, PendingToolCall>()
    private val indexToId = mutableMapOf<Int, String>()

    @Before
    fun setUp() {
        pendingToolCalls.clear()
        indexToId.clear()
    }

    private fun chunk(
        index: Int = 0,
        id: String? = null,
        name: String? = null,
        args: String? = null
    ) = kotlinx.coroutines.runBlocking {
        val tc = OpenAiToolCall(
            index = index,
            id = id,
            function = if (name != null || args != null) {
                OpenAiFunctionCall(
                    name = name,
                    arguments = args?.let { JsonPrimitive(it) }
                )
            } else null
        )
        BaseOpenAiProvider.accumulateToolCall(tc, pendingToolCalls, indexToId)
    }

    private fun drain() = BaseOpenAiProvider.drainPendingCalls(pendingToolCalls)

    @Test
    fun `plain openai streaming keeps id-linked argument fragments`() {
        chunk(index = 0, id = "call_A", name = "read_file", args = "")
        chunk(index = 0, args = "{\"pa")
        chunk(index = 0, args = "th\":\"a.kt\"")
        chunk(index = 0, args = "}")

        val calls = drain()
        assertEquals(1, calls.size)
        assertEquals("call_A", calls[0].id)
        assertEquals("read_file", calls[0].name)
        assertEquals("""{"path":"a.kt"}""", calls[0].arguments)
    }

    @Test
    fun `gateway reusing index 0 keeps parallel calls separate`() {
        // Both calls stream with index 0; the second announces itself with a new id.
        chunk(index = 0, id = "call_A", name = "task", args = "")
        chunk(index = 0, args = "{\"p\":1}")
        chunk(index = 0, id = "call_B", name = "task", args = "")
        chunk(index = 0, args = "{\"p\":2}")

        val calls = drain()
        assertEquals(2, calls.size)
        assertEquals("call_A", calls[0].id)
        assertEquals("""{"p":1}""", calls[0].arguments)
        assertEquals("call_B", calls[1].id)
        assertEquals("""{"p":2}""", calls[1].arguments)
    }

    @Test
    fun `gateway echoing the id on every fragment does not duplicate or corrupt`() {
        chunk(index = 0, id = "call_A", name = "shell", args = "{\"co")
        chunk(index = 0, id = "call_A", args = "mmand\":\"ls\"}")

        val calls = drain()
        assertEquals(1, calls.size)
        assertEquals("call_A", calls[0].id)
        assertEquals("""{"command":"ls"}""", calls[0].arguments)
    }
}
