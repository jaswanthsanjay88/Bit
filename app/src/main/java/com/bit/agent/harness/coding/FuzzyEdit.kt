/*
 * MIT License
 *
 * Copyright (c) 2026 Sanuu7
 * Ported from AndroidHarness for BIT
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package com.bit.agent.harness.coding

/**
 * Whitespace-tolerant string replacement for edit tools.
 *
 * Models frequently reproduce code with drifted whitespace: trailing spaces
 * dropped, indentation off by a level, CRLF read as LF. An exact match then
 * fails and the turn is wasted on a re-read loop. This matcher retries at
 * increasingly tolerant levels, each only accepted when the match is
 * unambiguous, and replaces using the ORIGINAL text span, so surrounding
 * formatting is never rewritten.
 *
 * Deliberately whitespace-only: no typo/Levenshtein tolerance. Wrong-but-
 * similar code must fail, not silently corrupt a file.
 */
object FuzzyEdit {

    /** How loose the match that succeeded was. */
    enum class Level { EXACT, LINE_ENDINGS, INDENTATION }

    sealed interface Result {
        /** [newText] has [count] replacement(s) applied. */
        data class Ok(
            val newText: String,
            val count: Int,
            val level: Level,
        ) : Result

        data class NotFound(
            val detail: String,
            val nearbySnippet: String? = null,
            val closestRegion: String? = null,
            val startLine: Int = 1,
            val endLine: Int = 1,
            val startByte: Int = 0,
            val endByte: Int = 0
        ) : Result

        data class Ambiguous(val count: Int) : Result
    }

    /** One concrete occurrence in [text]: [start] inclusive, [end] exclusive. */
    data class Match(val start: Int, val end: Int)

    data class MatchingRegion(
        val startLine: Int,
        val endLine: Int,
        val startByte: Int,
        val endByte: Int,
        val rawText: String,
        val formattedSnippet: String
    )

    /**
     * Strips leading line-number prefixes (e.g. " 12: ", "12 | ") if present on lines.
     */
    fun stripLineNumberPrefixes(input: String): String {
        val lines = splitLines(input)
        val prefixRegex = Regex("""^\s*\d+[:|]\s?""")
        if (lines.none { prefixRegex.containsMatchIn(it) }) return input
        return lines.joinToString("\n") { it.replace(prefixRegex, "") }
    }

    /**
     * Replaces occurrences of [old] with [new]. Tries exact substring first,
     * then line-ending/trailing-space tolerant, then indentation tolerant.
     * Falls through to the next level when the current one finds NOTHING,
     * never when it is ambiguous (ambiguity at a stricter level is a real
     * error the caller must see).
     */
    fun replace(text: String, old: String, new: String, replaceAll: Boolean = false): Result {
        if (old.isEmpty()) return Result.NotFound("Target text is empty.")

        // L0: plain substring match.
        val exact = findAllExact(text, old)
        if (exact.isNotEmpty()) return finish(text, exact, old, new, replaceAll, Level.EXACT)

        // L1: same lines, ignoring trailing whitespace and line terminators.
        val l1 = findNormalized(text, old, Level.LINE_ENDINGS)
        if (l1.isNotEmpty()) {
            return finish(text, l1, old, new, replaceAll, Level.LINE_ENDINGS)
        }

        // L2: additionally ignore leading whitespace per line.
        val l2 = findNormalized(text, old, Level.INDENTATION)
        if (l2.isNotEmpty()) {
            return finish(text, l2, old, new, replaceAll, Level.INDENTATION)
        }

        // L3: Check if old had line-number prefixes (from read_slice copy-paste)
        val strippedOld = stripLineNumberPrefixes(old)
        if (strippedOld != old && strippedOld.isNotBlank()) {
            val exactStripped = findAllExact(text, strippedOld)
            if (exactStripped.isNotEmpty()) return finish(text, exactStripped, strippedOld, new, replaceAll, Level.EXACT)
            val l1Stripped = findNormalized(text, strippedOld, Level.LINE_ENDINGS)
            if (l1Stripped.isNotEmpty()) return finish(text, l1Stripped, strippedOld, new, replaceAll, Level.LINE_ENDINGS)
            val l2Stripped = findNormalized(text, strippedOld, Level.INDENTATION)
            if (l2Stripped.isNotEmpty()) return finish(text, l2Stripped, strippedOld, new, replaceAll, Level.INDENTATION)
        }

        // Match failed across all levels. Compute closest matching region with exact bytes & line numbers.
        val totalLines = splitLines(text).size
        val region = findClosestMatchingRegion(text, old)
        val snippet = region?.formattedSnippet ?: findNearbySnippet(text, old)

        val detail = buildString {
            append("Target text not found (tried exact, line-endings, and indentation tolerance).")
            if (region != null) {
                append("\n\nClosest matching region in file (lines ${region.startLine}..${region.endLine}, bytes ${region.startByte}..${region.endByte}):\n```\n")
                append(region.rawText)
                append("\n```\n\nTo retry: copy the exact lines from the code block above into target_chunk / old_str.")
            } else if (snippet != null) {
                append("\n\n").append(snippet)
            }
            if (totalLines <= 300) {
                append("\n\nFallback: This file has only $totalLines lines (<= 300). Prefer rewriting the entire file using write_file over patching.")
            } else {
                append("\n\nFallback: If patching continues to fail, rewrite the file using write_file.")
            }
        }

        return Result.NotFound(
            detail = detail,
            nearbySnippet = snippet,
            closestRegion = region?.rawText,
            startLine = region?.startLine ?: 1,
            endLine = region?.endLine ?: 1,
            startByte = region?.startByte ?: 0,
            endByte = region?.endByte ?: 0
        )
    }

    private fun finish(
        text: String,
        matches: List<Match>,
        old: String,
        new: String,
        replaceAll: Boolean,
        level: Level,
    ): Result {
        if (matches.size > 1 && !replaceAll) return Result.Ambiguous(matches.size)
        val out = StringBuilder(text.length)
        var cursor = 0
        val use = if (replaceAll) matches else matches.take(1)
        for ((start, end) in use) {
            out.append(text, cursor, start)
            val separator = lineEnding(text, start, end) ?: lineEnding(text, 0, text.length)
            // A normalized match consumes the entire first line, unlike a substring
            // match. Rebase its leading whitespace so omitted/drifted indentation
            // does not silently move the replacement out of its enclosing block.
            val oldIndent = old.takeWhile { it == ' ' || it == '\t' }
            val replacement = if (level != Level.EXACT && new.isNotEmpty() && new.startsWith(oldIndent)) {
                text.substring(start, end).takeWhile { it == ' ' || it == '\t' } + new.removePrefix(oldIndent)
            } else new
            out.append(if (separator == null) replacement else replacement.replace("\r\n", "\n").replace('\r', '\n').replace("\n", separator))
            cursor = end
        }
        out.append(text, cursor, text.length)
        return Result.Ok(out.toString(), use.size, level)
    }

    private fun findAllExact(text: String, old: String): List<Match> {
        val out = ArrayList<Match>()
        var i = text.indexOf(old)
        while (i >= 0) {
            out += Match(i, i + old.length)
            i = text.indexOf(old, i + old.length.coerceAtLeast(1))
        }
        return out
    }

    /**
     * Line-window matcher for tolerant levels. Splits both texts into lines,
     * then slides a window of old.lines().size across text.lines() comparing normalized lines.
     * Overlapping windows from a shared start are collapsed so a run of
     * identical blank lines yields one match, not several.
     */
    private fun findNormalized(text: String, old: String, level: Level): List<Match> {
        val textLines = splitLines(text)
        val oldLines = splitLines(old)
        if (oldLines.isEmpty() || oldLines.size > textLines.size) return emptyList()

        val starts = lineStarts(text)
        val norm: (String) -> String = when (level) {
            Level.LINE_ENDINGS -> { s -> s.trimEnd() }
            Level.INDENTATION -> { s -> s.trim() }
            Level.EXACT -> { s -> s }
        }
        val normOld = oldLines.map(norm)

        val out = ArrayList<Match>()
        var i = 0
        outer@ while (i + oldLines.size <= textLines.size) {
            for (j in oldLines.indices) {
                if (norm(textLines[i + j]) != normOld[j]) {
                    i++
                    continue@outer
                }
            }
            val startIdx = starts[i]
            var endIdx = starts[i + oldLines.size - 1] + textLines[i + oldLines.size - 1].length
            if (old.endsWith('\n') || old.endsWith('\r')) {
                if (endIdx < text.length && text[endIdx] == '\r') endIdx++
                if (endIdx < text.length && text[endIdx] == '\n') endIdx++
            }
            out += Match(startIdx, endIdx)
            i += oldLines.size
        }
        return out
    }

    private fun lineStarts(text: String): IntArray {
        val starts = IntArray(text.length + 1)
        var count = 0
        starts[count++] = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\r' || c == '\n') {
                i += if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') 2 else 1
                starts[count++] = i
            } else i++
        }
        return starts.copyOf(count)
    }

    private fun lineEnding(text: String, start: Int, end: Int): String? {
        for (i in start until end) when (text[i]) {
            '\r' -> return if (i + 1 < text.length && text[i + 1] == '\n') "\r\n" else "\r"
            '\n' -> return "\n"
        }
        return null
    }

    /**
     * Line equality for patch-hunk context matching: [line] from the file vs
     * [expected] from the patch, at the given tolerance [level].
     */
    fun lineEquals(line: String, expected: String, level: Level): Boolean = when (level) {
        Level.EXACT -> line == expected
        Level.LINE_ENDINGS -> line.trimEnd() == expected.trimEnd()
        Level.INDENTATION -> line.trim() == expected.trim()
    }

    /**
     * Finds the closest matching region in [text] for [old], computing exact 1-indexed
     * lines and 0-indexed byte offsets for safe retries.
     */
    fun findClosestMatchingRegion(text: String, old: String): MatchingRegion? {
        if (text.isEmpty() || old.isEmpty()) return null
        val textLines = splitLines(text)
        if (textLines.isEmpty()) return null

        val cleanOld = stripLineNumberPrefixes(old)
        val oldLines = splitLines(cleanOld)
        if (oldLines.isEmpty()) return null

        val starts = lineStarts(text)
        val windowSize = oldLines.size.coerceIn(1, textLines.size)

        // Find the line in text with highest substantive similarity to old
        val targetNormLines = oldLines.map { it.trim() }.filter { it.isNotEmpty() && (it.length > 2 || it.any { c -> c.isLetterOrDigit() }) }
        val targetTokens = oldLines.flatMap { it.trim().split(Regex("[^a-zA-Z0-9_]+")).filter { t -> t.length >= 2 } }.toSet()

        val (bestAnchorLine, bestOldLineIdx) = findBestLineAnchor(textLines, targetNormLines, targetTokens)

        var bestStartIdx = 0
        var bestEndIdx = (bestStartIdx + windowSize - 1).coerceAtMost(textLines.lastIndex)

        if (bestAnchorLine >= 0) {
            val anchorOffset = bestOldLineIdx.coerceAtLeast(0)
            bestStartIdx = (bestAnchorLine - anchorOffset).coerceIn(0, (textLines.size - windowSize).coerceAtLeast(0))
            bestEndIdx = (bestStartIdx + windowSize - 1).coerceAtMost(textLines.lastIndex)
        } else {
            var bestScore = -1.0
            for (i in 0..(textLines.size - windowSize)) {
                val candidateSlice = textLines.subList(i, i + windowSize)
                var score = 0.0
                for (j in candidateSlice.indices) {
                    val cLine = candidateSlice[j].trim()
                    val oLine = if (j < oldLines.size) oldLines[j].trim() else ""
                    val isSubstantive = cLine.length > 2 || cLine.any { it.isLetterOrDigit() }
                    if (isSubstantive && cLine == oLine) {
                        score += 100.0
                    } else if (isSubstantive && (cLine.contains(oLine) || oLine.contains(cLine))) {
                        score += 40.0
                    }
                }
                val candidateTokens = candidateSlice.flatMap { it.trim().split(Regex("[^a-zA-Z0-9_]+")).filter { t -> t.length >= 2 } }.toSet()
                score += targetTokens.intersect(candidateTokens).size * 20.0
                if (score > bestScore) {
                    bestScore = score
                    bestStartIdx = i
                    bestEndIdx = i + windowSize - 1
                }
            }
        }

        val startLineNum = bestStartIdx + 1
        val endLineNum = bestEndIdx + 1
        val startByte = starts.getOrElse(bestStartIdx) { 0 }
        val endByte = if (bestEndIdx + 1 < starts.size) starts[bestEndIdx + 1] else text.length
        val rawRegion = text.substring(startByte, endByte).trimEnd('\r', '\n')

        val highlightedAnchor = if (bestAnchorLine in bestStartIdx..bestEndIdx) bestAnchorLine else bestStartIdx
        val snippet = "Nearest matching line ${highlightedAnchor + 1}:\n" + (bestStartIdx..bestEndIdx).map { idx ->
            val pointer = if (idx == highlightedAnchor) ">" else " "
            val lineNum = (idx + 1).toString().padStart(4, ' ')
            "$pointer   $lineNum | ${textLines[idx]}"
        }.joinToString("\n")

        return MatchingRegion(
            startLine = startLineNum,
            endLine = endLineNum,
            startByte = startByte,
            endByte = endByte,
            rawText = rawRegion,
            formattedSnippet = snippet
        )
    }

    private fun findBestLineAnchor(
        textLines: List<String>,
        targetNormLines: List<String>,
        targetTokens: Set<String>
    ): Pair<Int, Int> {
        var bestTextIdx = -1
        var bestOldIdx = 0
        var bestScore = 0.0
        for ((i, tLineRaw) in textLines.withIndex()) {
            val tLine = tLineRaw.trim()
            if (tLine.isEmpty()) continue
            for ((j, oLine) in targetNormLines.withIndex()) {
                if (tLine == oLine) {
                    val s = oLine.length * 10.0
                    if (s > bestScore) {
                        bestScore = s
                        bestTextIdx = i
                        bestOldIdx = j
                    }
                } else if (tLine.contains(oLine) || oLine.contains(tLine)) {
                    val s = minOf(tLine.length, oLine.length) * 5.0
                    if (s > bestScore) {
                        bestScore = s
                        bestTextIdx = i
                        bestOldIdx = j
                    }
                } else if (targetTokens.isNotEmpty()) {
                    val tTokens = tLine.split(Regex("[^a-zA-Z0-9_]+")).filter { it.length >= 2 }.toSet()
                    val oTokens = oLine.split(Regex("[^a-zA-Z0-9_]+")).filter { it.length >= 2 }.toSet()
                    val common = targetTokens.intersect(tTokens).intersect(oTokens).size
                    val s = common * 20.0
                    if (s > bestScore) {
                        bestScore = s
                        bestTextIdx = i
                        bestOldIdx = j
                    }
                }
            }
        }
        return Pair(bestTextIdx, bestOldIdx)
    }

    /**
     * Finds nearby context snippet in [text] when [old] fails to match.
     * Highlights the line in [text] with the highest similarity to [old].
     */
    fun findNearbySnippet(text: String, old: String, contextRadius: Int = 3): String? {
        if (text.isEmpty() || old.isEmpty()) return null
        val textLines = splitLines(text)
        if (textLines.isEmpty()) return null

        val rawLines = splitLines(old).map { it.trim() }.filter { it.isNotEmpty() }
        if (rawLines.isEmpty()) return null

        val substantive = rawLines.filter { it.length > 2 || it.any { c -> c.isLetterOrDigit() } }
        val targetLines = if (substantive.isNotEmpty()) substantive else rawLines

        var bestIdx = -1
        var bestScore = 0.0

        for ((i, tLineRaw) in textLines.withIndex()) {
            val tLine = tLineRaw.trim()
            if (tLine.isEmpty()) continue

            for (oLine in targetLines) {
                if (tLine == oLine) {
                    val score = oLine.length * 10.0
                    if (score > bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                } else if (tLine.contains(oLine) || oLine.contains(tLine)) {
                    val overlapLen = minOf(tLine.length, oLine.length)
                    val score = overlapLen * 5.0
                    if (score > bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                } else {
                    val tTokens = tLine.split(Regex("[^a-zA-Z0-9_]+")).filter { it.length >= 2 }.toSet()
                    val oTokens = oLine.split(Regex("[^a-zA-Z0-9_]+")).filter { it.length >= 2 }.toSet()
                    if (tTokens.isNotEmpty() && oTokens.isNotEmpty()) {
                        val common = tTokens.intersect(oTokens).size
                        val score = common * 30.0 + (common.toDouble() / (tTokens.size + oTokens.size - common)) * 20.0
                        if (score > 15.0 && score > bestScore) {
                            bestScore = score
                            bestIdx = i
                        }
                    }
                }
            }
        }

        if (bestIdx == -1) {
            val previewCount = minOf(textLines.size, 5)
            val preview = textLines.take(previewCount).mapIndexed { idx, line ->
                val lineNum = (idx + 1).toString().padStart(4, ' ')
                "     $lineNum | $line"
            }.joinToString("\n")
            return "File has ${textLines.size} lines. Beginning of file:\n$preview"
        }

        val start = (bestIdx - contextRadius).coerceAtLeast(0)
        val end = (bestIdx + contextRadius).coerceAtMost(textLines.lastIndex)
        val snippet = (start..end).map { idx ->
            val pointer = if (idx == bestIdx) ">" else " "
            val lineNum = (idx + 1).toString().padStart(4, ' ')
            "$pointer   $lineNum | ${textLines[idx]}"
        }.joinToString("\n")

        return "Nearest matching line ${bestIdx + 1}:\n$snippet"
    }
}
