package com.bit.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMathParserTest {

    @Test
    fun `parses stacked fractions, integrals, limits, and boxed expression`() {
        val tex = """\int_{x^2}^{2x} (x + y)\, dy = \left[ xy + \frac{y^2}{2} \right]_{x^2}^{2x} = \boxed{\frac{52}{15}}"""
        val ast = MathAstCache.parse(tex)
        assertTrue(ast is MathNode.Row)
        val items = (ast as MathNode.Row).items

        val integral = items.firstOrNull() as? MathNode.BigOp
        assertNotNull("Expected leading BigOp integral", integral)
        assertTrue(integral!!.isIntegral)
        assertNotNull(integral.sub)
        assertNotNull(integral.sup)

        val bracketScripts = items.filterIsInstance<MathNode.Scripts>().firstOrNull { it.base is MathNode.Delimited }
        assertNotNull("Expected bracketed expression with limits", bracketScripts)
        val delim = bracketScripts!!.base as MathNode.Delimited
        assertEquals("[", delim.left)
        assertEquals("]", delim.right)
        assertNotNull(bracketScripts.sub)
        assertNotNull(bracketScripts.sup)

        val boxed = items.filterIsInstance<MathNode.Boxed>().firstOrNull()
        assertNotNull("Expected boxed expression", boxed)
        assertTrue(boxed!!.inner is MathNode.Fraction)
    }

    @Test
    fun `parses roots, sums, and matrices cleanly`() {
        val sqrtAst = MathAstCache.parse("""\sqrt[3]{x^2 + 1}""")
        assertTrue(sqrtAst is MathNode.Sqrt)
        assertNotNull((sqrtAst as MathNode.Sqrt).index)

        val sumAst = MathAstCache.parse("""\sum_{k=1}^{n} k^2""")
        assertTrue(sumAst is MathNode.Row)
        val sumOp = (sumAst as MathNode.Row).items.firstOrNull() as? MathNode.BigOp
        assertNotNull(sumOp)
        assertEquals("\u2211", sumOp!!.symbol)
        assertTrue(sumOp.stackLimits)

        val matAst = MathAstCache.parse("""\begin{pmatrix} a & b \\ c & d \end{pmatrix}""")
        assertTrue(matAst is MathNode.Matrix)
        val mat = matAst as MathNode.Matrix
        assertEquals("(", mat.leftDelim)
        assertEquals(")", mat.rightDelim)
        assertEquals(2, mat.rows.size)
        assertEquals(2, mat.rows[0].size)
    }
}
