package com.bit.ui.components

import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.max

/**
 * Pure Kotlin + Compose Canvas LaTeX math parser, box-layout engine, and vector renderer.
 * Eliminates Chromium WebView / index.html overhead for synchronous, 120fps+ inline and block math.
 */
internal sealed interface MathNode {
    data class Row(val items: List<MathNode>) : MathNode
    data class TextRun(
        val text: String,
        val italic: Boolean = false,
        val bold: Boolean = false,
        val monospace: Boolean = false,
        val extraLeadSpaceEm: Float = 0f,
        val extraTrailSpaceEm: Float = 0f
    ) : MathNode

    data class Space(val em: Float) : MathNode
    data class Fraction(val num: MathNode, val den: MathNode, val showRule: Boolean = true) : MathNode
    data class Sqrt(val body: MathNode, val index: MathNode? = null) : MathNode
    data class Scripts(val base: MathNode, val sub: MathNode?, val sup: MathNode?) : MathNode
    data class BigOp(
        val symbol: String,
        val isIntegral: Boolean,
        val isWord: Boolean,
        val sub: MathNode?,
        val sup: MathNode?,
        val stackLimits: Boolean
    ) : MathNode

    data class Delimited(val left: String, val right: String, val inner: MathNode) : MathNode
    data class Boxed(val inner: MathNode) : MathNode
    data class Accent(val body: MathNode, val kind: AccentKind) : MathNode
    data class Matrix(
        val rows: List<List<MathNode>>,
        val leftDelim: String,
        val rightDelim: String,
        val leftAlign: Boolean = false
    ) : MathNode
}

internal enum class AccentKind {
    OVERLINE, UNDERLINE, HAT, VEC, BAR, TILDE, DOT, DDOT
}

internal class MeasuredMathBox(
    val width: Float,
    val ascent: Float,
    val descent: Float,
    private val drawer: DrawScope.(originX: Float, baselineY: Float) -> Unit
) {
    val height: Float get() = ascent + descent

    fun draw(scope: DrawScope, originX: Float, baselineY: Float) {
        scope.drawer(originX, baselineY)
    }
}

internal data class MathRenderStyle(
    val baseFontSizeSp: Float,
    val color: Color,
    val displayMode: Boolean
)

internal object MathAstCache {
    private val cache = LruCache<String, MathNode>(512)

    fun parse(tex: String): MathNode {
        val key = tex.trim()
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        val parsed = TexParser(key).parseRoot()
        synchronized(cache) {
            cache.put(key, parsed)
        }
        return parsed
    }
}

// ── Symbol & Function Tables ──────────────────────────────────────────────────

private val TEX_SYMBOLS: Map<String, String> = mapOf(
    "alpha" to "\u03B1", "beta" to "\u03B2", "gamma" to "\u03B3", "delta" to "\u03B4",
    "epsilon" to "\u03F5", "varepsilon" to "\u03B5", "zeta" to "\u03B6", "eta" to "\u03B7",
    "theta" to "\u03B8", "vartheta" to "\u03D1", "iota" to "\u03B9", "kappa" to "\u03BA",
    "lambda" to "\u03BB", "mu" to "\u03BC", "nu" to "\u03BD", "xi" to "\u03BE",
    "omicron" to "\u03BF", "pi" to "\u03C0", "varpi" to "\u03D6", "rho" to "\u03C1",
    "varrho" to "\u03F1", "sigma" to "\u03C3", "varsigma" to "\u03C2", "tau" to "\u03C4",
    "upsilon" to "\u03C5", "phi" to "\u03D5", "varphi" to "\u03C6", "chi" to "\u03C7",
    "psi" to "\u03C8", "omega" to "\u03C9",
    "Alpha" to "\u0391", "Beta" to "\u0392", "Gamma" to "\u0393", "Delta" to "\u0394",
    "Epsilon" to "\u0395", "Zeta" to "\u0396", "Eta" to "\u0397", "Theta" to "\u0398",
    "Iota" to "\u0399", "Kappa" to "\u039A", "Lambda" to "\u039B", "Mu" to "\u039C",
    "Nu" to "\u039D", "Xi" to "\u039E", "Omicron" to "\u039F", "Pi" to "\u03A0",
    "Rho" to "\u03A1", "Sigma" to "\u03A3", "Tau" to "\u03A4", "Upsilon" to "\u03A5",
    "Phi" to "\u03A6", "Chi" to "\u03A7", "Psi" to "\u03A8", "Omega" to "\u03A9",
    "pm" to "\u00B1", "mp" to "\u2213", "times" to "\u00D7", "div" to "\u00F7",
    "cdot" to "\u22C5", "ast" to "\u2217", "star" to "\u22C6", "circ" to "\u2218",
    "bullet" to "\u2022", "oplus" to "\u2295", "ominus" to "\u2296", "otimes" to "\u2297",
    "oslash" to "\u2298", "odot" to "\u2299", "dagger" to "\u2020", "ddagger" to "\u2021",
    "leq" to "\u2264", "le" to "\u2264", "geq" to "\u2265", "ge" to "\u2265",
    "neq" to "\u2260", "ne" to "\u2260", "equiv" to "\u2261", "approx" to "\u2248",
    "sim" to "\u223C", "simeq" to "\u2243", "cong" to "\u2245", "propto" to "\u221D",
    "ll" to "\u226A", "gg" to "\u226B", "subset" to "\u2282", "supset" to "\u2283",
    "subseteq" to "\u2286", "supseteq" to "\u2287", "nsubseteq" to "\u2288", "nsupseteq" to "\u2289",
    "in" to "\u2208", "notin" to "\u2209", "ni" to "\u220B", "perp" to "\u22A5",
    "parallel" to "\u2225", "mid" to "\u2223", "nmid" to "\u2224",
    "triangleq" to "\u225C", "doteq" to "\u2250", "models" to "\u22A8", "vdash" to "\u22A2",
    "leqslant" to "\u2A7D", "geqslant" to "\u2A7E", "lesssim" to "\u2272", "gtrsim" to "\u2273",
    "leftarrow" to "\u2190", "rightarrow" to "\u2192", "to" to "\u2192", "gets" to "\u2190",
    "uparrow" to "\u2191", "downarrow" to "\u2193", "leftrightarrow" to "\u2194",
    "Leftarrow" to "\u21D0", "Rightarrow" to "\u21D2", "Leftrightarrow" to "\u21D4",
    "longrightarrow" to "\u27F6", "longleftarrow" to "\u27F5", "longleftrightarrow" to "\u27F7",
    "implies" to "\u27F9", "impliedby" to "\u27F8", "iff" to "\u27FA",
    "mapsto" to "\u21A6", "longmapsto" to "\u27FC", "nearrow" to "\u2197", "searrow" to "\u2198",
    "top" to "\u22A4", "bot" to "\u22A5", "therefore" to "\u2234", "because" to "\u2235",
    "forall" to "\u2200", "exists" to "\u2203", "nexists" to "\u2204",
    "neg" to "\u00AC", "lnot" to "\u00AC", "land" to "\u2227", "lor" to "\u2228",
    "wedge" to "\u2227", "vee" to "\u2228", "cap" to "\u2229", "cup" to "\u222A",
    "setminus" to "\u2216", "emptyset" to "\u2205", "varnothing" to "\u2205",
    "infty" to "\u221E", "partial" to "\u2202", "nabla" to "\u2207",
    "ell" to "\u2113", "hbar" to "\u210F", "Re" to "\u211C", "Im" to "\u2111", "wp" to "\u2118",
    "aleph" to "\u2135", "angle" to "\u2220", "triangle" to "\u25B3", "square" to "\u25A1",
    "prime" to "\u2032", "degree" to "\u00B0", "checkmark" to "\u2713",
    "ldots" to "\u2026", "dots" to "\u2026", "cdots" to "\u22EF", "vdots" to "\u22EE", "ddots" to "\u22F1",
    "langle" to "\u27E8", "rangle" to "\u27E9", "lceil" to "\u2308", "rceil" to "\u2309",
    "lfloor" to "\u230A", "rfloor" to "\u230B", "lbrace" to "{", "rbrace" to "}",
    "lvert" to "|", "rvert" to "|", "vert" to "|", "lVert" to "\u2016", "rVert" to "\u2016", "Vert" to "\u2016",
    "{" to "{", "}" to "}", "%" to "%", "$" to "$", "&" to "&", "#" to "#", "_" to "_", "|" to "\u2016"
)

private val BIG_OPS: Map<String, Pair<String, Boolean>> = mapOf(
    "int" to ("\u222B" to true),
    "iint" to ("\u222C" to true),
    "iiint" to ("\u222D" to true),
    "oint" to ("\u222E" to true),
    "sum" to ("\u2211" to false),
    "prod" to ("\u220F" to false),
    "coprod" to ("\u2210" to false),
    "bigcup" to ("\u22C3" to false),
    "bigcap" to ("\u22C2" to false),
    "bigoplus" to ("\u2A01" to false),
    "bigotimes" to ("\u2A02" to false),
    "bigvee" to ("\u22C1" to false),
    "bigwedge" to ("\u22C0" to false)
)

private val LIMIT_WORD_OPS: Set<String> = setOf(
    "lim", "limsup", "liminf", "max", "min", "sup", "inf", "argmax", "argmin"
)

private val UPRIGHT_FUNCTIONS: Set<String> = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc",
    "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "coth",
    "log", "ln", "lg", "exp", "det", "dim", "ker", "gcd", "deg", "arg", "Pr", "hom", "mod", "pmod"
)

private val BLACKBOARD_CHARS: Map<Char, String> = mapOf(
    'A' to "\uD835\uDD38", 'B' to "\uD835\uDD39", 'C' to "\u2102", 'D' to "\uD835\uDD3B",
    'E' to "\uD835\uDD3C", 'F' to "\uD835\uDD3D", 'G' to "\uD835\uDD3E", 'H' to "\u210D",
    'I' to "\uD835\uDD40", 'J' to "\uD835\uDD41", 'K' to "\uD835\uDD42", 'L' to "\uD835\uDD43",
    'M' to "\uD835\uDD44", 'N' to "\u2115", 'O' to "\uD835\uDD46", 'P' to "\u2119",
    'Q' to "\u211A", 'R' to "\u211D", 'S' to "\uD835\uDD4A", 'T' to "\uD835\uDD4B",
    'U' to "\uD835\uDD4C", 'V' to "\uD835\uDD4D", 'W' to "\uD835\uDD4E", 'X' to "\uD835\uDD4F",
    'Y' to "\uD835\uDD50", 'Z' to "\u2124"
)

private val SPACED_BINARY_OPS: Set<String> = setOf(
    "+", "=", "<", ">", "\u2264", "\u2265", "\u2260", "\u2248", "\u2261", "\u223C",
    "\u2243", "\u2245", "\u221D", "\u00D7", "\u00F7", "\u00B1", "\u2213", "\u22C5",
    "\u2192", "\u2190", "\u2194", "\u21D2", "\u21D0", "\u21D4", "\u27F9", "\u27F8", "\u27FA",
    "\u2208", "\u2209", "\u2282", "\u2283", "\u2286", "\u2287", "\u2229", "\u222A", "\u2227", "\u2228"
)

// ── Recursive Descent LaTeX Parser ────────────────────────────────────────────

private class TexParser(private val src: String) {
    private var pos = 0

    fun parseRoot(): MathNode {
        val nodes = parseSequence(stopTokens = emptySet())
        return wrapRow(nodes)
    }

    private fun parseSequence(stopTokens: Set<String>, stopOnRight: Boolean = false): List<MathNode> {
        val out = mutableListOf<MathNode>()
        while (pos < src.length) {
            skipWhitespace()
            if (pos >= src.length) break
            if (stopTokens.any { src.startsWith(it, pos) }) break
            if (stopOnRight && src.startsWith("\\right", pos)) break
            if (src[pos] == '}') break

            val atom = parseAtomWithScripts() ?: break
            if (atom is MathNode.Row && atom.items.isEmpty()) continue
            out.add(atom)
        }
        return out
    }

    private fun parseAtomWithScripts(): MathNode? {
        val base = parseAtom() ?: return null
        var sub: MathNode? = null
        var sup: MathNode? = null

        while (true) {
            skipWhitespace()
            if (pos >= src.length) break
            when (src[pos]) {
                '_' -> {
                    pos++
                    sub = parseRequiredArg()
                }
                '^' -> {
                    pos++
                    sup = parseRequiredArg()
                }
                '\'' -> {
                    var primes = ""
                    while (pos < src.length && src[pos] == '\'') {
                        primes += "\u2032"
                        pos++
                    }
                    val primeNode = MathNode.TextRun(primes, italic = false)
                    sup = if (sup == null) primeNode else MathNode.Row(listOf(sup, primeNode))
                }
                else -> break
            }
        }

        if (sub == null && sup == null) return base
        return when (base) {
            is MathNode.BigOp -> base.copy(
                sub = sub ?: base.sub,
                sup = sup ?: base.sup
            )
            else -> MathNode.Scripts(base, sub, sup)
        }
    }

    private fun parseAtom(): MathNode? {
        skipWhitespace()
        if (pos >= src.length) return null
        val c = src[pos]
        return when {
            c == '{' -> {
                pos++
                val inner = parseSequence(emptySet())
                if (pos < src.length && src[pos] == '}') pos++
                wrapRow(inner)
            }
            c == '\\' -> parseCommand()
            c == '-' -> {
                pos++
                MathNode.TextRun("-", italic = false, extraLeadSpaceEm = 0.16f, extraTrailSpaceEm = 0.16f)
            }
            c.isDigit() -> {
                val start = pos
                while (pos < src.length && (src[pos].isDigit() || (src[pos] == '.' && pos + 1 < src.length && src[pos + 1].isDigit()))) {
                    pos++
                }
                MathNode.TextRun(src.substring(start, pos), italic = false)
            }
            c.isLetter() -> {
                pos++
                MathNode.TextRun(c.toString(), italic = true)
            }
            else -> {
                pos++
                val s = c.toString()
                val isOp = s in SPACED_BINARY_OPS
                val trail = if (isOp) 0.18f else if (s == "," || s == ";") 0.12f else 0f
                val lead = if (isOp) 0.18f else 0f
                MathNode.TextRun(s, italic = false, extraLeadSpaceEm = lead, extraTrailSpaceEm = trail)
            }
        }
    }

    private fun parseCommand(): MathNode? {
        if (pos >= src.length || src[pos] != '\\') return null
        pos++
        if (pos >= src.length) return null

        val first = src[pos]
        if (!first.isLetter()) {
            pos++
            return when (first) {
                ',' -> MathNode.Space(0.16f)
                ':' -> MathNode.Space(0.22f)
                '>' -> MathNode.Space(0.22f)
                ';' -> MathNode.Space(0.28f)
                '!' -> MathNode.Space(-0.08f)
                ' ' -> MathNode.Space(0.25f)
                '\\' -> MathNode.Space(0.35f)
                else -> MathNode.TextRun(TEX_SYMBOLS[first.toString()] ?: first.toString(), italic = false)
            }
        }

        val start = pos
        while (pos < src.length && src[pos].isLetter()) pos++
        val cmd = src.substring(start, pos)

        return when (cmd) {
            "displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle", "limits", "nolimits" ->
                MathNode.Row(emptyList())
            "quad" -> MathNode.Space(0.9f)
            "qquad" -> MathNode.Space(1.8f)
            "enspace" -> MathNode.Space(0.5f)
            "thinspace" -> MathNode.Space(0.16f)
            "frac", "dfrac", "tfrac", "cfrac" -> {
                val num = parseRequiredArg()
                val den = parseRequiredArg()
                MathNode.Fraction(num, den, showRule = true)
            }
            "binom", "dbinom", "tbinom" -> {
                val n = parseRequiredArg()
                val k = parseRequiredArg()
                MathNode.Delimited("(", ")", MathNode.Fraction(n, k, showRule = false))
            }
            "sqrt" -> {
                val index = parseOptionalBracketArg()
                val body = parseRequiredArg()
                MathNode.Sqrt(body, index)
            }
            "boxed" -> MathNode.Boxed(parseRequiredArg())
            "overline" -> MathNode.Accent(parseRequiredArg(), AccentKind.OVERLINE)
            "underline" -> MathNode.Accent(parseRequiredArg(), AccentKind.UNDERLINE)
            "hat", "widehat" -> MathNode.Accent(parseRequiredArg(), AccentKind.HAT)
            "vec", "overrightarrow" -> MathNode.Accent(parseRequiredArg(), AccentKind.VEC)
            "bar" -> MathNode.Accent(parseRequiredArg(), AccentKind.BAR)
            "tilde", "widetilde" -> MathNode.Accent(parseRequiredArg(), AccentKind.TILDE)
            "dot" -> MathNode.Accent(parseRequiredArg(), AccentKind.DOT)
            "ddot" -> MathNode.Accent(parseRequiredArg(), AccentKind.DDOT)
            "text", "textrm", "textsf", "mathrm", "operatorname" -> {
                MathNode.TextRun(readRawBraceGroup(), italic = false)
            }
            "textbf", "mathbf", "boldsymbol", "bm" -> {
                MathNode.TextRun(readRawBraceGroup(), italic = cmd == "boldsymbol" || cmd == "bm", bold = true)
            }
            "textit", "mathit" -> MathNode.TextRun(readRawBraceGroup(), italic = true)
            "texttt" -> MathNode.TextRun(readRawBraceGroup(), italic = false, monospace = true)
            "mathbb" -> {
                val raw = readRawBraceGroup()
                MathNode.TextRun(raw.map { BLACKBOARD_CHARS[it] ?: it.toString() }.joinToString(""), italic = false)
            }
            "mathcal" -> MathNode.TextRun(readRawBraceGroup(), italic = true)
            "left" -> {
                val leftDelim = readDelimiterToken()
                val inner = parseSequence(stopTokens = emptySet(), stopOnRight = true)
                val rightDelim = if (src.startsWith("\\right", pos)) {
                    pos += "\\right".length
                    readDelimiterToken()
                } else ""
                MathNode.Delimited(leftDelim, rightDelim, wrapRow(inner))
            }
            "right" -> null
            "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr" -> {
                val d = readDelimiterToken()
                MathNode.TextRun(d, italic = false)
            }
            "begin" -> parseEnvironment()
            in BIG_OPS -> {
                val (sym, isInt) = BIG_OPS.getValue(cmd)
                MathNode.BigOp(sym, isIntegral = isInt, isWord = false, sub = null, sup = null, stackLimits = !isInt)
            }
            in LIMIT_WORD_OPS -> MathNode.BigOp(cmd, isIntegral = false, isWord = true, sub = null, sup = null, stackLimits = true)
            in UPRIGHT_FUNCTIONS -> MathNode.TextRun(cmd, italic = false, extraTrailSpaceEm = 0.14f)
            in TEX_SYMBOLS -> {
                val sym = TEX_SYMBOLS.getValue(cmd)
                val isOp = sym in SPACED_BINARY_OPS
                MathNode.TextRun(
                    sym,
                    italic = false,
                    extraLeadSpaceEm = if (isOp) 0.18f else 0f,
                    extraTrailSpaceEm = if (isOp) 0.18f else 0f
                )
            }
            else -> MathNode.TextRun(cmd, italic = cmd.length == 1)
        }
    }

    private fun parseEnvironment(): MathNode {
        val env = readRawBraceGroup().trim().removeSuffix("*")
        val endTag = "\\end{$env}"
        val endTagStar = "\\end{$env*}"
        val bodyStart = pos
        val endIdx = listOf(src.indexOf(endTag, bodyStart), src.indexOf(endTagStar, bodyStart))
            .filter { it >= 0 }
            .minOrNull()
        val body = if (endIdx != null) {
            val tagLen = if (src.startsWith(endTagStar, endIdx)) endTagStar.length else endTag.length
            src.substring(bodyStart, endIdx).also { pos = endIdx + tagLen }
        } else {
            src.substring(bodyStart).also { pos = src.length }
        }

        val rawRows = splitTopLevel(body, "\\\\")
        val rows = rawRows.map { rowStr ->
            splitTopLevel(rowStr, "&").map { cellStr ->
                TexParser(cellStr.trim().replace("&", "")).parseRoot()
            }
        }.filter { it.isNotEmpty() }

        val (l, r, leftAlign) = when (env) {
            "pmatrix" -> Triple("(", ")", false)
            "bmatrix" -> Triple("[", "]", false)
            "Bmatrix" -> Triple("{", "}", false)
            "vmatrix" -> Triple("|", "|", false)
            "Vmatrix" -> Triple("\u2016", "\u2016", false)
            "cases" -> Triple("{", "", true)
            "aligned", "align", "gathered", "gather", "split" -> Triple("", "", true)
            else -> Triple("", "", false)
        }
        return MathNode.Matrix(rows, l, r, leftAlign)
    }

    private fun splitTopLevel(input: String, delimiter: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        var last = 0
        var i = 0
        while (i < input.length) {
            when {
                input[i] == '{' -> { depth++; i++ }
                input[i] == '}' -> { if (depth > 0) depth--; i++ }
                depth == 0 && input.startsWith(delimiter, i) -> {
                    parts.add(input.substring(last, i))
                    i += delimiter.length
                    last = i
                }
                else -> i++
            }
        }
        parts.add(input.substring(last))
        return parts
    }

    private fun readDelimiterToken(): String {
        skipWhitespace()
        if (pos >= src.length) return ""
        val c = src[pos]
        if (c == '.') {
            pos++
            return ""
        }
        if (c != '\\') {
            pos++
            return c.toString()
        }
        pos++
        if (pos >= src.length) return ""
        val next = src[pos]
        if (!next.isLetter()) {
            pos++
            return when (next) {
                '|' -> "\u2016"
                '{' -> "{"
                '}' -> "}"
                else -> next.toString()
            }
        }
        val start = pos
        while (pos < src.length && src[pos].isLetter()) pos++
        val name = src.substring(start, pos)
        return TEX_SYMBOLS[name] ?: name
    }

    private fun parseOptionalBracketArg(): MathNode? {
        skipWhitespace()
        if (pos >= src.length || src[pos] != '[') return null
        pos++
        val start = pos
        var depth = 0
        while (pos < src.length) {
            val ch = src[pos]
            if (ch == '{') depth++
            else if (ch == '}' && depth > 0) depth--
            else if (ch == ']' && depth == 0) {
                val inner = src.substring(start, pos)
                pos++
                return TexParser(inner).parseRoot()
            }
            pos++
        }
        return TexParser(src.substring(start)).parseRoot()
    }

    private fun parseRequiredArg(): MathNode {
        skipWhitespace()
        if (pos >= src.length) return MathNode.Row(emptyList())
        if (src[pos] == '{') {
            pos++
            val inner = parseSequence(emptySet())
            if (pos < src.length && src[pos] == '}') pos++
            return wrapRow(inner)
        }
        return parseAtom() ?: MathNode.Row(emptyList())
    }

    private fun readRawBraceGroup(): String {
        skipWhitespace()
        if (pos >= src.length) return ""
        if (src[pos] != '{') {
            val ch = src[pos]
            pos++
            return ch.toString()
        }
        pos++
        val start = pos
        var depth = 1
        while (pos < src.length && depth > 0) {
            when (src[pos]) {
                '{' -> depth++
                '}' -> depth--
            }
            if (depth > 0) pos++
        }
        val content = src.substring(start, pos)
        if (pos < src.length && src[pos] == '}') pos++
        return content
    }

    private fun skipWhitespace() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun wrapRow(items: List<MathNode>): MathNode =
        if (items.size == 1) items[0] else MathNode.Row(items)
}

// ── Synchronous Box Measurement & Vector Canvas Layout Engine ─────────────────

internal fun measureMathNode(
    node: MathNode,
    style: MathRenderStyle,
    textMeasurer: TextMeasurer,
    fontScaleFactor: Float = 1f
): MeasuredMathBox {
    val sizeSp = style.baseFontSizeSp * fontScaleFactor
    val densityAdjustedEmPx = measureSingleCharWidth("M", sizeSp, style.color, textMeasurer)
    val axisOffset = densityAdjustedEmPx * 0.28f

    return when (node) {
        is MathNode.Space -> MeasuredMathBox(
            width = max(0f, node.em * densityAdjustedEmPx),
            ascent = densityAdjustedEmPx * 0.6f,
            descent = densityAdjustedEmPx * 0.2f
        ) { _, _ -> }

        is MathNode.TextRun -> {
            val textStyle = TextStyle(
                color = style.color,
                fontSize = sizeSp.sp,
                fontFamily = if (node.monospace) FontFamily.Monospace else FontFamily.Serif,
                fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
                fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal
            )
            val result = textMeasurer.measure(node.text, style = textStyle, maxLines = 1, softWrap = false)
            val leadPx = node.extraLeadSpaceEm * densityAdjustedEmPx
            val trailPx = node.extraTrailSpaceEm * densityAdjustedEmPx
            val baseline = result.firstBaseline.coerceAtLeast(result.size.height * 0.78f)
            val ascent = baseline
            val descent = (result.size.height - baseline).coerceAtLeast(densityAdjustedEmPx * 0.18f)
            MeasuredMathBox(
                width = leadPx + result.size.width.toFloat() + trailPx,
                ascent = ascent,
                descent = descent
            ) { ox, by ->
                drawText(
                    textLayoutResult = result,
                    topLeft = Offset(ox + leadPx, by - baseline)
                )
            }
        }

        is MathNode.Row -> {
            if (node.items.isEmpty()) {
                return MeasuredMathBox(0f, densityAdjustedEmPx * 0.5f, densityAdjustedEmPx * 0.2f) { _, _ -> }
            }
            val boxes = node.items.map { measureMathNode(it, style, textMeasurer, fontScaleFactor) }
            val totalW = boxes.sumOf { it.width.toDouble() }.toFloat()
            val maxAsc = boxes.maxOf { it.ascent }
            val maxDesc = boxes.maxOf { it.descent }
            MeasuredMathBox(totalW, maxAsc, maxDesc) { ox, by ->
                var x = ox
                for (b in boxes) {
                    b.draw(this, x, by)
                    x += b.width
                }
            }
        }

        is MathNode.Fraction -> {
            val childScale = if (style.displayMode && fontScaleFactor >= 0.95f) fontScaleFactor * 0.86f else fontScaleFactor * 0.76f
            val numBox = measureMathNode(node.num, style, textMeasurer, childScale)
            val denBox = measureMathNode(node.den, style, textMeasurer, childScale)
            val padX = densityAdjustedEmPx * 0.16f
            val innerW = max(numBox.width, denBox.width) + padX * 2f
            val gap = densityAdjustedEmPx * 0.16f
            val ruleThickness = max(1.2f, densityAdjustedEmPx * 0.065f)
            val ascent = axisOffset + gap + numBox.height + ruleThickness * 0.5f
            val descent = (denBox.height + gap + ruleThickness * 0.5f - axisOffset).coerceAtLeast(densityAdjustedEmPx * 0.45f)
            MeasuredMathBox(innerW, ascent, descent) { ox, by ->
                val axisY = by - axisOffset
                val numBaseline = axisY - gap - numBox.descent
                val denBaseline = axisY + gap + denBox.ascent
                numBox.draw(this, ox + (innerW - numBox.width) / 2f, numBaseline)
                if (node.showRule) {
                    drawLine(
                        color = style.color,
                        start = Offset(ox + padX * 0.25f, axisY),
                        end = Offset(ox + innerW - padX * 0.25f, axisY),
                        strokeWidth = ruleThickness
                    )
                }
                denBox.draw(this, ox + (innerW - denBox.width) / 2f, denBaseline)
            }
        }

        is MathNode.Sqrt -> {
            val bodyBox = measureMathNode(node.body, style, textMeasurer, fontScaleFactor)
            val idxBox = node.index?.let {
                measureMathNode(it, style, textMeasurer, fontScaleFactor * 0.56f)
            }
            val hookW = densityAdjustedEmPx * 0.62f
            val leadPad = if (idxBox != null) max(0f, idxBox.width - hookW * 0.3f) else 0f
            val topPad = densityAdjustedEmPx * 0.22f
            val strokeW = max(1.3f, densityAdjustedEmPx * 0.07f)
            val ascent = bodyBox.ascent + topPad
            val descent = bodyBox.descent
            val totalW = leadPad + hookW + bodyBox.width + densityAdjustedEmPx * 0.12f
            MeasuredMathBox(totalW, ascent, descent) { ox, by ->
                val topY = by - ascent + strokeW * 0.5f
                val bottomY = by + descent - strokeW
                val midY = by + descent * 0.25f
                val rx = ox + leadPad
                val path = Path().apply {
                    moveTo(rx + hookW * 0.08f, midY)
                    lineTo(rx + hookW * 0.30f, midY - densityAdjustedEmPx * 0.08f)
                    lineTo(rx + hookW * 0.56f, bottomY)
                    lineTo(rx + hookW * 0.96f, topY)
                    lineTo(ox + totalW - densityAdjustedEmPx * 0.04f, topY)
                }
                drawPath(
                    path = path,
                    color = style.color,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                idxBox?.draw(this, ox, midY - idxBox.descent - densityAdjustedEmPx * 0.06f)
                bodyBox.draw(this, rx + hookW, by)
            }
        }

        is MathNode.Scripts -> {
            val baseBox = measureMathNode(node.base, style, textMeasurer, fontScaleFactor)
            val scriptScale = (fontScaleFactor * 0.68f).coerceAtLeast(0.54f)
            val subBox = node.sub?.let { measureMathNode(it, style, textMeasurer, scriptScale) }
            val supBox = node.sup?.let { measureMathNode(it, style, textMeasurer, scriptScale) }
            val scriptPad = densityAdjustedEmPx * 0.06f
            val supBaselineShift = max(baseBox.ascent * 0.62f, densityAdjustedEmPx * 0.42f)
            val subBaselineShift = max(baseBox.descent * 0.55f, densityAdjustedEmPx * 0.24f)
            val supAscent = supBox?.let { supBaselineShift + it.ascent } ?: 0f
            val subDescent = subBox?.let { subBaselineShift + it.descent } ?: 0f
            val scriptsW = max(subBox?.width ?: 0f, supBox?.width ?: 0f)
            MeasuredMathBox(
                width = baseBox.width + scriptPad + scriptsW,
                ascent = max(baseBox.ascent, supAscent),
                descent = max(baseBox.descent, subDescent)
            ) { ox, by ->
                baseBox.draw(this, ox, by)
                val sx = ox + baseBox.width + scriptPad
                supBox?.draw(this, sx, by - supBaselineShift)
                subBox?.draw(this, sx, by + subBaselineShift)
            }
        }

        is MathNode.BigOp -> {
            val opScale = when {
                node.isIntegral && style.displayMode -> fontScaleFactor * 1.65f
                node.isIntegral -> fontScaleFactor * 1.18f
                node.isWord -> fontScaleFactor * 0.96f
                style.displayMode -> fontScaleFactor * 1.42f
                else -> fontScaleFactor * 1.08f
            }
            val opStyle = TextStyle(
                color = style.color,
                fontSize = (style.baseFontSizeSp * opScale).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal
            )
            val opLayout = textMeasurer.measure(node.symbol, style = opStyle, maxLines = 1, softWrap = false)
            val opW = opLayout.size.width.toFloat()
            val opH = opLayout.size.height.toFloat()
            val opAscent = if (node.isWord) opLayout.firstBaseline else opH * 0.5f + axisOffset
            val opDescent = (opH - opAscent).coerceAtLeast(densityAdjustedEmPx * 0.2f)

            val limitScale = (fontScaleFactor * 0.66f).coerceAtLeast(0.54f)
            val subBox = node.sub?.let { measureMathNode(it, style, textMeasurer, limitScale) }
            val supBox = node.sup?.let { measureMathNode(it, style, textMeasurer, limitScale) }
            val stack = node.stackLimits && style.displayMode && (subBox != null || supBox != null)

            if (stack) {
                val gap = densityAdjustedEmPx * 0.10f
                val maxW = max(opW, max(subBox?.width ?: 0f, supBox?.width ?: 0f)) + densityAdjustedEmPx * 0.14f
                val totalAsc = opAscent + (supBox?.let { gap + it.height } ?: 0f)
                val totalDesc = opDescent + (subBox?.let { gap + it.height } ?: 0f)
                MeasuredMathBox(maxW, totalAsc, totalDesc) { ox, by ->
                    val opTop = by - opAscent
                    drawText(opLayout, topLeft = Offset(ox + (maxW - opW) / 2f, opTop))
                    supBox?.let {
                        val sb = opTop - gap - it.descent
                        it.draw(this, ox + (maxW - it.width) / 2f, sb)
                    }
                    subBox?.let {
                        val sb = opTop + opH + gap + it.ascent
                        it.draw(this, ox + (maxW - it.width) / 2f, sb)
                    }
                }
            } else {
                val trailOpGap = densityAdjustedEmPx * 0.08f
                val supShift = if (node.isIntegral) opAscent * 0.72f else opAscent * 0.62f
                val subShift = if (node.isIntegral) opDescent * 0.64f else opDescent * 0.52f
                val scriptW = max(subBox?.width ?: 0f, supBox?.width ?: 0f)
                val endGap = densityAdjustedEmPx * 0.12f
                val totalAsc = max(opAscent, supBox?.let { supShift + it.ascent } ?: 0f)
                val totalDesc = max(opDescent, subBox?.let { subShift + it.descent } ?: 0f)
                MeasuredMathBox(opW + trailOpGap + scriptW + endGap, totalAsc, totalDesc) { ox, by ->
                    val opTop = by - opAscent
                    drawText(opLayout, topLeft = Offset(ox, opTop))
                    val sx = ox + opW + trailOpGap
                    supBox?.draw(this, sx, by - supShift)
                    subBox?.draw(this, sx, by + subShift)
                }
            }
        }

        is MathNode.Delimited -> {
            val innerBox = measureMathNode(node.inner, style, textMeasurer, fontScaleFactor)
            val padV = densityAdjustedEmPx * 0.08f
            val asc = innerBox.ascent + padV
            val desc = innerBox.descent + padV
            val delimH = asc + desc
            val lw = measureDelimiterWidth(node.left, delimH, densityAdjustedEmPx)
            val rw = measureDelimiterWidth(node.right, delimH, densityAdjustedEmPx)
            val gap = densityAdjustedEmPx * 0.08f
            MeasuredMathBox(lw + gap * 2f + innerBox.width + rw, asc, desc) { ox, by ->
                val topY = by - asc
                val botY = by + desc
                val strokeW = max(1.3f, densityAdjustedEmPx * 0.075f)
                if (node.left.isNotEmpty()) {
                    drawScaledDelimiter(node.left, isLeft = true, ox, topY, lw, delimH, style.color, strokeW, textMeasurer)
                }
                innerBox.draw(this, ox + lw + gap, by)
                if (node.right.isNotEmpty()) {
                    drawScaledDelimiter(node.right, isLeft = false, ox + lw + gap * 2f + innerBox.width, topY, rw, delimH, style.color, strokeW, textMeasurer)
                }
            }
        }

        is MathNode.Boxed -> {
            val innerBox = measureMathNode(node.inner, style, textMeasurer, fontScaleFactor)
            val padH = densityAdjustedEmPx * 0.34f
            val padV = densityAdjustedEmPx * 0.28f
            val strokeW = max(1.2f, densityAdjustedEmPx * 0.065f)
            val totalW = innerBox.width + padH * 2f
            val totalAsc = innerBox.ascent + padV
            val totalDesc = innerBox.descent + padV
            MeasuredMathBox(totalW, totalAsc, totalDesc) { ox, by ->
                drawRect(
                    color = style.color,
                    topLeft = Offset(ox + strokeW * 0.5f, by - totalAsc + strokeW * 0.5f),
                    size = Size(totalW - strokeW, totalAsc + totalDesc - strokeW),
                    style = Stroke(width = strokeW)
                )
                innerBox.draw(this, ox + padH, by)
            }
        }

        is MathNode.Accent -> {
            val bodyBox = measureMathNode(node.body, style, textMeasurer, fontScaleFactor)
            val strokeW = max(1.2f, densityAdjustedEmPx * 0.06f)
            val pad = densityAdjustedEmPx * 0.18f
            val isUnder = node.kind == AccentKind.UNDERLINE
            val asc = if (isUnder) bodyBox.ascent else bodyBox.ascent + pad
            val desc = if (isUnder) bodyBox.descent + pad else bodyBox.descent
            MeasuredMathBox(bodyBox.width, asc, desc) { ox, by ->
                bodyBox.draw(this, ox, by)
                val barY = by - bodyBox.ascent - pad * 0.45f
                when (node.kind) {
                    AccentKind.OVERLINE, AccentKind.BAR -> {
                        drawLine(style.color, Offset(ox, barY), Offset(ox + bodyBox.width, barY), strokeWidth = strokeW)
                    }
                    AccentKind.UNDERLINE -> {
                        val uY = by + bodyBox.descent + pad * 0.35f
                        drawLine(style.color, Offset(ox, uY), Offset(ox + bodyBox.width, uY), strokeWidth = strokeW)
                    }
                    AccentKind.HAT -> {
                        val mid = ox + bodyBox.width / 2f
                        val hw = max(densityAdjustedEmPx * 0.24f, bodyBox.width * 0.45f)
                        val hatP = Path().apply {
                            moveTo(mid - hw, barY + pad * 0.3f)
                            lineTo(mid, barY - pad * 0.25f)
                            lineTo(mid + hw, barY + pad * 0.3f)
                        }
                        drawPath(hatP, style.color, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    AccentKind.VEC -> {
                        val arrowY = barY
                        drawLine(style.color, Offset(ox, arrowY), Offset(ox + bodyBox.width, arrowY), strokeWidth = strokeW)
                        val tip = ox + bodyBox.width
                        drawLine(style.color, Offset(tip - pad * 0.35f, arrowY - pad * 0.25f), Offset(tip, arrowY), strokeWidth = strokeW)
                        drawLine(style.color, Offset(tip - pad * 0.35f, arrowY + pad * 0.25f), Offset(tip, arrowY), strokeWidth = strokeW)
                    }
                    AccentKind.TILDE -> {
                        val mid = ox + bodyBox.width / 2f
                        val hw = max(densityAdjustedEmPx * 0.24f, bodyBox.width * 0.45f)
                        val p = Path().apply {
                            moveTo(mid - hw, barY)
                            cubicTo(mid - hw * 0.3f, barY - pad * 0.4f, mid + hw * 0.3f, barY + pad * 0.4f, mid + hw, barY)
                        }
                        drawPath(p, style.color, style = Stroke(width = strokeW, cap = StrokeCap.Round))
                    }
                    AccentKind.DOT -> {
                        drawCircle(style.color, radius = strokeW * 1.1f, center = Offset(ox + bodyBox.width / 2f, barY))
                    }
                    AccentKind.DDOT -> {
                        val mid = ox + bodyBox.width / 2f
                        val dx = strokeW * 2.1f
                        drawCircle(style.color, radius = strokeW * 1.0f, center = Offset(mid - dx, barY))
                        drawCircle(style.color, radius = strokeW * 1.0f, center = Offset(mid + dx, barY))
                    }
                }
            }
        }

        is MathNode.Matrix -> {
            if (node.rows.isEmpty()) {
                return MeasuredMathBox(0f, densityAdjustedEmPx * 0.6f, densityAdjustedEmPx * 0.2f) { _, _ -> }
            }
            val cellBoxes = node.rows.map { r -> r.map { measureMathNode(it, style, textMeasurer, fontScaleFactor) } }
            val colCount = cellBoxes.maxOf { it.size }
            val colWidths = FloatArray(colCount) { c ->
                cellBoxes.maxOfOrNull { row -> row.getOrNull(c)?.width ?: 0f } ?: 0f
            }
            val rowAscents = cellBoxes.map { r -> r.maxOfOrNull { it.ascent } ?: densityAdjustedEmPx * 0.6f }
            val rowDescents = cellBoxes.map { r -> r.maxOfOrNull { it.descent } ?: densityAdjustedEmPx * 0.25f }
            val colGap = densityAdjustedEmPx * 0.55f
            val rowGap = densityAdjustedEmPx * 0.35f
            val gridW = colWidths.sum() + (colCount - 1).coerceAtLeast(0) * colGap
            val gridH = (rowAscents.indices).sumOf { (rowAscents[it] + rowDescents[it]).toDouble() }.toFloat() +
                (node.rows.size - 1).coerceAtLeast(0) * rowGap
            val asc = gridH * 0.5f + axisOffset
            val desc = gridH - asc
            val lw = measureDelimiterWidth(node.leftDelim, gridH, densityAdjustedEmPx)
            val rw = measureDelimiterWidth(node.rightDelim, gridH, densityAdjustedEmPx)
            val dGap = densityAdjustedEmPx * 0.10f
            MeasuredMathBox(lw + (if (lw > 0f) dGap else 0f) + gridW + (if (rw > 0f) dGap else 0f) + rw, asc, desc) { ox, by ->
                val topY = by - asc
                val strokeW = max(1.3f, densityAdjustedEmPx * 0.07f)
                if (lw > 0f) {
                    drawScaledDelimiter(node.leftDelim, true, ox, topY, lw, gridH, style.color, strokeW, textMeasurer)
                }
                val startX = ox + lw + if (lw > 0f) dGap else 0f
                var rowTop = topY
                for (rIdx in cellBoxes.indices) {
                    val rb = rowTop + rowAscents[rIdx]
                    var cx = startX
                    for (cIdx in 0 until colCount) {
                        val cell = cellBoxes[rIdx].getOrNull(cIdx)
                        if (cell != null) {
                            val drawX = if (node.leftAlign) cx else cx + (colWidths[cIdx] - cell.width) / 2f
                            cell.draw(this, drawX, rb)
                        }
                        cx += colWidths[cIdx] + colGap
                    }
                    rowTop += rowAscents[rIdx] + rowDescents[rIdx] + rowGap
                }
                if (rw > 0f) {
                    drawScaledDelimiter(node.rightDelim, false, startX + gridW + dGap, topY, rw, gridH, style.color, strokeW, textMeasurer)
                }
            }
        }
    }
}

private fun measureSingleCharWidth(ch: String, fontSizeSp: Float, color: Color, measurer: TextMeasurer): Float {
    val res = measurer.measure(
        text = ch,
        style = TextStyle(color = color, fontSize = fontSizeSp.sp, fontFamily = FontFamily.Serif),
        maxLines = 1,
        softWrap = false
    )
    return res.size.width.toFloat().coerceAtLeast(fontSizeSp)
}

private fun measureDelimiterWidth(delim: String, heightPx: Float, emPx: Float): Float {
    if (delim.isEmpty()) return 0f
    return when (delim) {
        "|", "\u2016" -> emPx * if (delim == "\u2016") 0.36f else 0.22f
        else -> (emPx * 0.34f + (heightPx - emPx).coerceAtLeast(0f) * 0.06f).coerceIn(emPx * 0.32f, emPx * 0.68f)
    }
}

private fun DrawScope.drawScaledDelimiter(
    delim: String,
    isLeft: Boolean,
    x: Float,
    topY: Float,
    w: Float,
    h: Float,
    color: Color,
    strokeW: Float,
    textMeasurer: TextMeasurer
) {
    val botY = topY + h
    val midY = topY + h * 0.5f
    val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (delim) {
        "(", ")" -> {
            val openLeft = delim == "("
            val startX = if (openLeft) x + w * 0.85f else x + w * 0.15f
            val ctrlX = if (openLeft) x + w * 0.05f else x + w * 0.95f
            val p = Path().apply {
                moveTo(startX, topY + strokeW)
                quadraticTo(ctrlX, midY, startX, botY - strokeW)
            }
            drawPath(p, color, style = stroke)
        }
        "[", "]" -> {
            val openLeft = delim == "["
            val spineX = if (openLeft) x + w * 0.25f else x + w * 0.75f
            val tipX = if (openLeft) x + w * 0.85f else x + w * 0.15f
            val p = Path().apply {
                moveTo(tipX, topY + strokeW)
                lineTo(spineX, topY + strokeW)
                lineTo(spineX, botY - strokeW)
                lineTo(tipX, botY - strokeW)
            }
            drawPath(p, color, style = stroke)
        }
        "{", "}" -> {
            val openLeft = delim == "{"
            val outerX = if (openLeft) x + w * 0.85f else x + w * 0.15f
            val midX = x + w * 0.5f
            val pointX = if (openLeft) x + w * 0.10f else x + w * 0.90f
            val r = minOf(h * 0.14f, w * 0.45f)
            val p = Path().apply {
                moveTo(outerX, topY + strokeW)
                quadraticTo(midX, topY + strokeW, midX, topY + strokeW + r)
                lineTo(midX, midY - r)
                quadraticTo(midX, midY, pointX, midY)
                quadraticTo(midX, midY, midX, midY + r)
                lineTo(midX, botY - strokeW - r)
                quadraticTo(midX, botY - strokeW, outerX, botY - strokeW)
            }
            drawPath(p, color, style = stroke)
        }
        "|" -> {
            val lx = x + w * 0.5f
            drawLine(color, Offset(lx, topY + strokeW), Offset(lx, botY - strokeW), strokeWidth = strokeW)
        }
        "\u2016" -> {
            val dx = w * 0.24f
            val cx = x + w * 0.5f
            drawLine(color, Offset(cx - dx, topY + strokeW), Offset(cx - dx, botY - strokeW), strokeWidth = strokeW)
            drawLine(color, Offset(cx + dx, topY + strokeW), Offset(cx + dx, botY - strokeW), strokeWidth = strokeW)
        }
        "\u27E8", "\u27E9" -> {
            val openLeft = delim == "\u27E8"
            val startX = if (openLeft) x + w * 0.85f else x + w * 0.15f
            val apexX = if (openLeft) x + w * 0.15f else x + w * 0.85f
            val p = Path().apply {
                moveTo(startX, topY + strokeW)
                lineTo(apexX, midY)
                lineTo(startX, botY - strokeW)
            }
            drawPath(p, color, style = stroke)
        }
        else -> {
            val layout = textMeasurer.measure(
                delim,
                style = TextStyle(color = color, fontSize = 16.sp, fontFamily = FontFamily.Serif),
                maxLines = 1,
                softWrap = false
            )
            drawText(layout, topLeft = Offset(x, topY + (h - layout.size.height) / 2f))
        }
    }
}
