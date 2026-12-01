/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Inspired by vLLM tool_parsers architecture.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.api.toolparse.parsers

import android.util.Log
import com.bit.api.toolparse.MarkerSet
import com.bit.api.toolparse.ParseEvent
import com.bit.api.toolparse.ParseResult
import com.bit.api.toolparse.ParsedCall
import com.bit.api.toolparse.ToolCallParser

/**
 * Composite auto-detecting parser with a generic stream leak guard.
 *
 * Holds back potential tool tag prefixes matching `<[/]?[ |｜]name[ |｜]...>` or any
 * registered marker until:
 * (a) A child parser claims it as a tool call (in which case tool markup is parsed and stripped), or
 * (b) It is confirmed to be regular user text and released as a TextDelta.
 */
class CompositeToolParser(
    private val candidateParsers: List<ToolCallParser> = listOf(
        DeepSeekDsmlParser(),
        DeepSeekV3Parser(),
        HermesQwenParser(),
        MistralParser(),
        LlamaParser(),
        HarmonyParser(),
        FencedJsonParser(),
        PythonicParser()
    )
) : ToolCallParser {

    override val id: String = "composite"

    private var activeParser: ToolCallParser? = null
    private val holdBuffer = StringBuilder()

    companion object {
        private const val TAG = "ToolParser"

        // Generic stream leak guard: `<[/]?[ |｜]name[ |｜]...>` or `<...`
        private val GENERIC_LEAK_GUARD_REGEX = Regex(
            """</?[\s]*[|｜]?[\s]*[a-zA-Z0-9_\-]+[\s]*[|｜]?[\s]*.*$""",
            RegexOption.IGNORE_CASE
        )
    }

    fun setActive(parser: ToolCallParser) {
        this.activeParser = parser
    }

    override fun sniff(buffer: String): Boolean {
        return candidateParsers.any { it.sniff(buffer) }
    }

    override fun markers(): MarkerSet {
        val allOpen = candidateParsers.flatMap { it.markers().openMarkers }.distinct()
        val allClose = candidateParsers.flatMap { it.markers().closeMarkers }.distinct()
        return MarkerSet(allOpen, allClose)
    }

    override fun feed(chunk: String): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()

        if (activeParser != null) {
            return activeParser!!.feed(chunk)
        }

        holdBuffer.append(chunk)

        // Check if any candidate parser sniffs a match in the holdBuffer
        val matched = candidateParsers.firstOrNull { it.sniff(holdBuffer.toString()) }
        if (matched != null) {
            activeParser = matched
            Log.d(TAG, "[ToolParser] matched ${matched.id} during streaming auto-detect")
            val buffered = holdBuffer.toString()
            holdBuffer.setLength(0)
            return matched.feed(buffered)
        }

        // Generic stream leak guard: check if buffer ends with a potential opening or closing tool tag
        val str = holdBuffer.toString()
        val lastOpenAngle = str.lastIndexOf('<')
        val lastOpenBracket = str.lastIndexOf('[')
        val lastFence = str.lastIndexOf("```")

        val markerIdx = maxOf(lastOpenAngle, maxOf(lastOpenBracket, lastFence))

        if (markerIdx == -1) {
            // No tag starters in buffer, safe to emit entire hold buffer
            events.add(ParseEvent.TextDelta(str))
            holdBuffer.setLength(0)
        } else {
            // Check if the suffix after markerIdx looks like an incomplete tag
            val suffix = str.substring(markerIdx)
            val isPotentialTag = isPotentialMarkerPrefix(suffix)

            if (isPotentialTag) {
                // Emit everything before markerIdx as TextDelta, hold the suffix
                if (markerIdx > 0) {
                    val safePrefix = str.substring(0, markerIdx)
                    events.add(ParseEvent.TextDelta(safePrefix))
                    holdBuffer.delete(0, markerIdx)
                }
            } else if (suffix.contains('>') || suffix.length > 100) {
                // Suffix was completed (e.g. `<p>` or `<br>`) and not claimed by any tool parser
                events.add(ParseEvent.TextDelta(str))
                holdBuffer.setLength(0)
            }
        }

        return events
    }

    private fun isPotentialMarkerPrefix(suffix: String): Boolean {
        if (suffix.startsWith("<") && (suffix.contains("|") || suffix.contains("｜") || suffix.length < 30)) {
            return true
        }
        val allMarkers = markers().openMarkers + markers().closeMarkers
        return allMarkers.any { it.startsWith(suffix) } || GENERIC_LEAK_GUARD_REGEX.containsMatchIn(suffix)
    }

    override fun finish(): List<ParseEvent> {
        val events = mutableListOf<ParseEvent>()
        if (activeParser != null) {
            events.addAll(activeParser!!.finish())
        } else {
            // If any candidate matches on full text, route to it
            val matched = candidateParsers.firstOrNull { it.sniff(holdBuffer.toString()) }
            if (matched != null) {
                Log.d(TAG, "[ToolParser] matched ${matched.id} on stream finish")
                events.addAll(matched.feed(holdBuffer.toString()))
                events.addAll(matched.finish())
                holdBuffer.setLength(0)
            } else if (holdBuffer.isNotEmpty()) {
                events.add(ParseEvent.TextDelta(holdBuffer.toString()))
                holdBuffer.setLength(0)
            }
        }
        return events
    }

    override fun extract(full: String): ParseResult {
        val matched = candidateParsers.firstOrNull { it.sniff(full) } ?: candidateParsers.first()
        return matched.extract(full)
    }

    /**
     * Streaming-safe extraction: strips recognized tool call markup without trimming leading/trailing
     * whitespace from surrounding prose deltas.
     */
    fun extractPreservingWhitespace(full: String): String {
        if (full.isEmpty()) return ""
        val matched = candidateParsers.firstOrNull { it.sniff(full) } ?: return full
        val parser = when (matched) {
            is DeepSeekDsmlParser -> DeepSeekDsmlParser()
            is DeepSeekV3Parser -> DeepSeekV3Parser()
            is HermesQwenParser -> HermesQwenParser()
            is MistralParser -> MistralParser()
            is LlamaParser -> LlamaParser()
            is HarmonyParser -> HarmonyParser()
            is FencedJsonParser -> FencedJsonParser()
            is PythonicParser -> PythonicParser()
            else -> return full
        }
        val events = parser.feed(full) + parser.finish()
        val sb = StringBuilder()
        for (event in events) {
            if (event is ParseEvent.TextDelta) {
                sb.append(event.text)
            }
        }
        return sb.toString()
    }
}
