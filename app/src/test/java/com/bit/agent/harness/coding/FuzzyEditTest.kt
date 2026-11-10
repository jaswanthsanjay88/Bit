/*
 * MIT License
 *
 * Copyright (c) 2026 Sanuu7
 * Ported from AndroidHarness for BIT
 */

package com.bit.agent.harness.coding

import com.bit.agent.harness.coding.FuzzyEdit.Level
import com.bit.agent.harness.coding.FuzzyEdit.Result
import org.junit.Assert.*
import org.junit.Test

class FuzzyEditTest {

    private fun ok(r: Result): Result.Ok {
        assertTrue("Expected Ok but got $r", r is Result.Ok)
        return r as Result.Ok
    }

    @Test
    fun testExactMatch() {
        val original = "val a = 1\nval b = 2\n"
        val r = FuzzyEdit.replace(original, "val a = 1", "val a = 42", false)
        val o = ok(r)
        assertEquals(Level.EXACT, o.level)
        assertEquals(1, o.count)
        assertEquals("val a = 42\nval b = 2\n", o.newText)
    }

    @Test
    fun testLineEndingsTolerance() {
        val file = "fun foo() {\r\n    return 1\r\n}\r\n"
        val old = "fun foo() {\n    return 1\n}"
        val r = FuzzyEdit.replace(file, old, "fun foo() {\n    return 2\n}", false)
        val o = ok(r)
        assertEquals(Level.LINE_ENDINGS, o.level)
        assertEquals("fun foo() {\r\n    return 2\r\n}\r\n", o.newText)
    }

    @Test
    fun testIndentationTolerance() {
        val file = "if (x) {\n        doThing()\n    }\n"
        val old = "if (x) {\n    doThing()\n}"
        val r = FuzzyEdit.replace(file, old, "if (x) {\n    doOther()\n}", false)
        val o = ok(r)
        assertEquals(Level.INDENTATION, o.level)
        assertTrue(o.newText.contains("doOther()"))
    }

    @Test
    fun testAmbiguousRejectedUnlessReplaceAll() {
        val file = "val x = 1\nval x = 1\n"
        val old = "val x = 1"
        val r1 = FuzzyEdit.replace(file, old, "val x = 2", replaceAll = false)
        assertTrue(r1 is Result.Ambiguous)
        assertEquals(2, (r1 as Result.Ambiguous).count)

        val r2 = FuzzyEdit.replace(file, old, "val x = 2", replaceAll = true)
        val o = ok(r2)
        assertEquals(2, o.count)
        assertEquals("val x = 2\nval x = 2\n", o.newText)
    }

    @Test
    fun testNotFoundReturnsClearErrorWithNearbySnippet() {
        val file = """
            package com.example

            fun calculateTotal(price: Double, tax: Double): Double {
                val subtotal = price
                return subtotal * (1.0 + tax)
            }
        """.trimIndent()

        val old = """
            fun calculateTotal(price: Double, discount: Double): Double {
                return price - discount
            }
        """.trimIndent()

        val r = FuzzyEdit.replace(file, old, "fun newCalc() = 0.0", false)
        assertTrue(r is Result.NotFound)
        val notFound = r as Result.NotFound
        assertTrue(notFound.detail.contains("Target text not found"))
        assertNotNull(notFound.nearbySnippet)
        assertTrue(notFound.nearbySnippet!!.contains("Nearest matching line"))
        assertTrue(notFound.nearbySnippet!!.contains("calculateTotal"))
    }

    @Test
    fun testEmptyTargetReturnsNotFound() {
        val r = FuzzyEdit.replace("abc", "", "x", false)
        assertTrue(r is Result.NotFound)
    }

    @Test
    fun testLineEqualsLevels() {
        assertTrue(FuzzyEdit.lineEquals("hello", "hello", Level.EXACT))
        assertFalse(FuzzyEdit.lineEquals("hello ", "hello", Level.EXACT))

        assertTrue(FuzzyEdit.lineEquals("hello ", "hello", Level.LINE_ENDINGS))
        assertFalse(FuzzyEdit.lineEquals(" hello", "hello", Level.LINE_ENDINGS))

        assertTrue(FuzzyEdit.lineEquals("  hello ", "hello", Level.INDENTATION))
        assertFalse(FuzzyEdit.lineEquals("hello", "world", Level.INDENTATION))
    }
}
