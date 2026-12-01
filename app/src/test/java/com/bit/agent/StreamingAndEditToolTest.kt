package com.bit.agent

import com.bit.agent.harness.coding.FuzzyEdit
import com.bit.agent.harness.coding.ReadSliceTool
import com.bit.agent.harness.event.AgentEvent
import com.bit.agent.harness.event.TurnUi
import com.bit.agent.harness.prompt.PromptPipeline
import com.bit.agent.harness.tools.BrowserNavigateTool
import com.bit.agent.harness.tools.BrowserScreenshotTool
import com.bit.agent.harness.tools.BrowserToolGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StreamingAndEditToolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ─────────────────────────────────────────────────────────────────────────
    // Part A: Streaming — Raw Chunk Joining & No Stripping/Trimming
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testStreaming_neverTrimOrStripDeltas_rendersIdenticallyToStream() {
        // Deltas emitted progressively by model
        val rawDeltas = listOf(
            "Here's ",
            "where things ",
            "stand:\n\n",
            "1. Inspected files.\n",
            "2. Edited configuration.\n\n",
            "All changes verified."
        )

        // Raw accumulation without trimming or stripping
        val accumulated = StringBuilder()
        var turnUi = TurnUi()

        for (delta in rawDeltas) {
            accumulated.append(delta)
            turnUi = turnUi.reduce(AgentEvent.AnswerDelta(delta))
        }

        val expectedExactString = "Here's where things stand:\n\n1. Inspected files.\n2. Edited configuration.\n\nAll changes verified."

        // The accumulated stream must match the expected string character for character
        assertEquals(expectedExactString, accumulated.toString())

        // TurnUi answer must match the stream output identically
        assertEquals(expectedExactString, turnUi.answer)

        // Verifying phrase integrity: "Here's where things stand" is preserved verbatim
        assertTrue(turnUi.answer.startsWith("Here's where things stand"))
        assertFalse(turnUi.answer.startsWith("where things stand"))
    }

    @Test
    fun testStreaming_preservesLeadingAndTrailingWhitespaceAcrossChunks() {
        val rawDeltas = listOf("   ", "Here's where things stand", "\n\n   ")
        val joined = rawDeltas.joinToString("")
        var turnUi = TurnUi()
        for (chunk in rawDeltas) {
            turnUi = turnUi.reduce(AgentEvent.AnswerDelta(chunk))
        }
        assertEquals(joined, turnUi.answer)
        assertEquals("   Here's where things stand\n\n   ", turnUi.answer)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Part B: Edit Tool — Region Matching, Exact Bytes, Line Numbers & Fallback
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testEditTool_onMismatch_returnsClosestMatchingRegionWithExactBytesAndLineNumbers() {
        val fileContent = """
            package com.example.service

            class OrderService {
                fun processOrder(orderId: String, amount: Double): Boolean {
                    val isValid = amount > 0.0
                    if (!isValid) return false
                    return true
                }
            }
        """.trimIndent()

        // Model attempts to edit with drifted parameter name 'total' instead of 'amount'
        val driftedOldStr = """
            fun processOrder(orderId: String, total: Double): Boolean {
                val isValid = total > 0.0
                if (!isValid) return false
                return true
            }
        """.trimIndent()

        val result = FuzzyEdit.replace(fileContent, driftedOldStr, "fun processOrder(id: String) = true")
        assertTrue("Expected NotFound on mismatch", result is FuzzyEdit.Result.NotFound)

        val notFound = result as FuzzyEdit.Result.NotFound

        // 1. Must report exact 1-indexed line numbers
        assertTrue("Must include lines range in detail", notFound.detail.contains("lines "))
        assertEquals(4, notFound.startLine)
        assertEquals(8, notFound.endLine)

        // 2. Must report exact 0-indexed byte offsets in file
        assertTrue("Must include bytes range in detail", notFound.detail.contains("bytes "))
        assertTrue("startByte must be > 0", notFound.startByte > 0)
        assertTrue("endByte must be > startByte", notFound.endByte > notFound.startByte)

        // 3. Must extract the exact matching region for retry
        assertNotNull("Closest region must not be null", notFound.closestRegion)
        assertTrue("Region must contain actual code", notFound.closestRegion!!.contains("val isValid = amount > 0.0"))

        // 4. Must provide <= 300 lines fallback recommendation
        assertTrue("Must recommend write_file fallback for <=300 line files", notFound.detail.contains("write_file"))
        assertTrue("Must mention file line count", notFound.detail.contains("lines (<= 300)"))
    }

    @Test
    fun testEditTool_normalizesCrlfAndLfWhenMatching() {
        val crlfFile = "fun greet() {\r\n    println(\"hello world\")\r\n}\r\n"
        val lfOldStr = "fun greet() {\n    println(\"hello world\")\n}"
        val newStr = "fun greet() {\n    println(\"hello BIT\")\n}"

        val result = FuzzyEdit.replace(crlfFile, lfOldStr, newStr)
        assertTrue("Expected Ok with line-endings tolerance", result is FuzzyEdit.Result.Ok)
        val ok = result as FuzzyEdit.Result.Ok
        assertEquals(1, ok.count)
        assertTrue("Must replace content correctly", ok.newText.contains("println(\"hello BIT\")"))
    }

    @Test
    fun testEditTool_stripsLineNumberPrefixesFromOldStr() {
        val fileContent = """
            fun calculateTax(amount: Double): Double {
                val rate = 0.15
                return amount * rate
            }
        """.trimIndent()

        // Model copy-pasted lines with "1: ", "2: " from a numbered output
        val numberedOldStr = """
            1: fun calculateTax(amount: Double): Double {
            2:     val rate = 0.15
            3:     return amount * rate
            4: }
        """.trimIndent()

        val result = FuzzyEdit.replace(fileContent, numberedOldStr, "fun calculateTax(a: Double) = a * 0.15")
        assertTrue("Should succeed by stripping line-number prefixes", result is FuzzyEdit.Result.Ok)
        val ok = result as FuzzyEdit.Result.Ok
        assertEquals(1, ok.count)
        assertTrue(ok.newText.contains("fun calculateTax(a: Double) = a * 0.15"))
    }

    @Test
    fun testReadSlice_stripsLineNumberPrefixesBeforeReachingModel() = runBlocking {
        val wsDir = tempFolder.newFolder("workspace")
        val sampleFile = File(wsDir, "Sample.kt")
        sampleFile.writeText("line one\nline two\nline three\nline four\n")

        val tool = ReadSliceTool(workspaceRoot = wsDir)
        val jsonArgs = """{"path": "Sample.kt", "start_line": 2, "end_line": 3}"""
        val obs = tool.execute(jsonArgs)

        assertTrue(obs.isSuccess)
        val payload = obs.payload ?: ""

        // Must NOT contain line number prefixes like "2: " or "3: " in the code payload
        assertFalse("Payload must not contain line prefix 2:", payload.contains("2: line two"))
        assertFalse("Payload must not contain line prefix 3:", payload.contains("3: line three"))
        assertEquals("line two\nline three", payload)

        // Summary informs about lines read
        assertTrue(obs.summary.contains("Read lines 2..3"))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Part C: Behavior Rules in System Prompt
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testSystemPrompt_containsBehaviorRules() {
        val prompt = PromptPipeline.assembleSystemPrompt()

        // 1. Never ask "would you like me to proceed"
        assertTrue(
            "System prompt must instruct never asking 'would you like me to proceed'",
            prompt.contains("Never ask 'would you like me to proceed'") || prompt.contains("Never ask \"would you like me to proceed\"")
        )

        // 2. Headless browser verification is documented without negative prompt blocking
        assertFalse(
            "System prompt must NOT block browser verification with negative prompt rules",
            prompt.contains("Never call browser_open")
        )
        assertTrue(
            "System prompt should describe headless background browser verification",
            prompt.contains("browser_navigate") && prompt.contains("Open preview")
        )

        // 4. For files under 300 lines, prefer rewriting with write_file
        assertTrue(
            "System prompt must instruct prefer rewriting for files under 300 lines",
            prompt.contains("300 lines") && prompt.contains("write_file")
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Part D: Browser Tool Gate
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testBrowserToolGate_headlessAlwaysEnabledWithoutBlocking() = runBlocking {
        BrowserToolGate.userRequestedBrowser = false

        // 1. Headless browser tools execute freely without artificial gate lockout (AndroidHarness parity)
        val gateError = BrowserToolGate.checkGate()
        assertNull(gateError)

        // 2. UI preview intent tracking stays intact
        assertFalse(BrowserToolGate.evaluatePromptIntent("Fix the bug in index.html"))
        assertFalse(BrowserToolGate.evaluatePromptIntent("Run the unit tests"))
        assertTrue(BrowserToolGate.evaluatePromptIntent("Open the page in browser"))
        assertTrue(BrowserToolGate.evaluatePromptIntent("Take a screenshot of the home page"))
        assertTrue(BrowserToolGate.evaluatePromptIntent("Open preview"))
    }

    @Test
    fun testBrowserToolGate_enforcesGateOnResetForTurn() {
        // Standard code edit turn
        BrowserToolGate.resetForTurn("Please update header styling in style.css")
        assertFalse(BrowserToolGate.userRequestedBrowser)

        // User requests browser turn
        BrowserToolGate.resetForTurn("Can you open preview and check the layout?")
        assertTrue(BrowserToolGate.userRequestedBrowser)
    }
}
