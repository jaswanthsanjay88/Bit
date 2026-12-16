package com.bit.ui.components.markdown

internal const val STREAM_FENCE_CAP = 1_500
internal const val STREAM_INLINE_CAP = 4_000

internal class MarkdownStreamTracker {
    data class Window(val stableEnd: Int, val openFenceStart: Int?, val fenceBodyStart: Int?, val revision: Int)

    private var revision = 0
    private var previous = ""
    private var scanned = 0
    private var stableEnd = 0
    private var fenceLength = 0
    private var fenceStart: Int? = null
    private var bodyStart: Int? = null
    private var math: String? = null

    fun update(text: String): Window {
        if (!text.startsWith(previous)) {
            revision++
            scanned = 0
            stableEnd = 0
            fenceLength = 0
            fenceStart = null
            bodyStart = null
            math = null
        }
        while (true) {
            val end = text.indexOf('\n', scanned)
            if (end < 0) break
            val line = text.substring(scanned, end).trim()
            val ticks = line.takeWhile { it == '`' }.length
            when {
                fenceLength > 0 -> if (ticks >= fenceLength && line.drop(ticks).isBlank()) {
                    fenceLength = 0
                    fenceStart = null
                    bodyStart = null
                }
                math != null -> if (line.contains(if (math == "$$") "$$" else "\\]")) math = null
                ticks >= 3 -> {
                    fenceLength = ticks
                    fenceStart = scanned
                    bodyStart = end + 1
                }
                line.startsWith("$$") && !line.drop(2).contains("$$") -> math = "$$"
                line.startsWith("\\[") && !line.drop(2).contains("\\]") -> math = "\\["
                line.isBlank() -> stableEnd = end + 1
            }
            scanned = end + 1
        }
        previous = text
        var pos = scanned
        while (pos < text.length && text[pos].isWhitespace()) pos++
        val firstTick = pos
        while (pos < text.length && text[pos] == '`') pos++
        val closedTail = fenceLength > 0 && pos - firstTick >= fenceLength && text.substring(pos).isBlank()
        return Window(stableEnd, if (closedTail) null else fenceStart, if (closedTail) null else bodyStart, revision)
    }
}

internal fun stabilizeLiveTail(tail: String): String {
    if (tail.isEmpty()) return tail
    val lineStart = tail.lastIndexOf('\n') + 1
    val head = tail.substring(0, lineStart)
    val line = tail.substring(lineStart)
    val trimmed = line.trim()
    if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) return tail
    if (trimmed.isEmpty() || trimmed.startsWith('|')) return withoutHeaderOnlyTable(head)
    if (BARE_MARKER.matches(trimmed)) return head
    return head + closeInlineMarkers(line)
}

private val BARE_MARKER = Regex("""(#{1,6}|[-*+_]{1,2}|\d{1,3}[.)]|>|`{1,2}|~{1,2}|:{1,2}|\$)""")

private fun withoutHeaderOnlyTable(head: String): String {
    val body = head.removeSuffix("\n")
    val lastStart = body.lastIndexOf('\n') + 1
    val last = body.substring(lastStart).trim()
    if (!last.startsWith('|')) return head
    val previous = body.substring(0, maxOf(0, lastStart - 1)).substringAfterLast('\n').trim()
    return if (lastStart > 0 && previous.startsWith('|')) head else body.substring(0, lastStart)
}

private fun closeInlineMarkers(line: String): String {
    if (line.isBlank()) return line
    val ticks = line.count { it == '`' }
    if (ticks % 2 == 1) {
        val open = line.lastIndexOf('`')
        return if (line.substring(open + 1).isBlank()) line.substring(0, open) else closeAt(line, "`")
    }
    val outside = Regex("`[^`]*`").replace(line) { " ".repeat(it.value.length) }
    var out = line
    for (marker in listOf("**", "~~")) {
        if (countMarker(outside, marker) % 2 == 0) continue
        val open = outside.lastIndexOf(marker)
        val after = out.substring(open + marker.length)
        out = when {
            after.isBlank() -> out.substring(0, open)
            after.trimEnd().endsWith(marker[0]) -> closeAt(out.trimEnd().dropLast(1), marker)
            else -> closeAt(out, marker)
        }
    }
    return out
}

private fun countMarker(text: String, marker: String): Int {
    var count = 0
    var at = text.indexOf(marker)
    while (at >= 0) {
        count++
        at = text.indexOf(marker, at + marker.length)
    }
    return count
}

private fun closeAt(text: String, marker: String): String {
    val end = text.trimEnd().length
    return text.substring(0, end) + marker + text.substring(end)
}
