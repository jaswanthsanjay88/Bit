/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Inspired by vLLM tool_parsers architecture (ToolParser abstract base and manager registry).
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.api.toolparse

/**
 * Incremental parsing events emitted while feeding stream chunks.
 */
sealed class ParseEvent {
    /** Plain text delta intended for user/UI streaming. */
    data class TextDelta(val text: String) : ParseEvent()

    /** Notification that a tool call has begun. */
    data class ToolStart(
        val id: String,
        val name: String
    ) : ParseEvent()

    /** Incremental argument chunk for an active tool call. */
    data class ArgsDelta(
        val id: String,
        val delta: String
    ) : ParseEvent()

    /** Notification that a tool call has completed with its parsed/repaired JSON arguments. */
    data class ToolEnd(
        val id: String,
        val name: String = "",
        val arguments: String = "{}"
    ) : ParseEvent()

    /** Internal or buffer holding event when input may be an incomplete tag. */
    data class Hold(val buffer: String) : ParseEvent()
}

/**
 * Representation of an extracted tool call.
 */
data class ParsedCall(
    val id: String,
    val name: String,
    val arguments: String
)

/**
 * Non-streaming extraction result containing prose text and list of parsed tool calls.
 */
data class ParseResult(
    val text: String,
    val calls: List<ParsedCall>
)

/**
 * Set of opening and closing syntax markers owned by a parser.
 */
data class MarkerSet(
    val openMarkers: List<String>,
    val closeMarkers: List<String>
)

/**
 * Model-family tool call parser interface.
 * Implements sniff, streaming feed with hold-back, flush finish with recovery, and static extract.
 */
interface ToolCallParser {
    /** Unique parser identifier (e.g. "deepseek_dsml", "deepseek_v3", "hermes_qwen"). */
    val id: String

    /** Returns true if the buffer starts or contains a tool call in this parser's format. */
    fun sniff(buffer: String): Boolean

    /** Incrementally feeds a text chunk, returning parsed events. */
    fun feed(chunk: String): List<ParseEvent>

    /** Flushes any remaining buffer and recovers truncated or unclosed tool calls. */
    fun finish(): List<ParseEvent>

    /** One-pass non-streaming extraction: extracts prose text and complete tool calls. */
    fun extract(full: String): ParseResult

    /** Set of opening and closing tags/markers owned by this parser. */
    fun markers(): MarkerSet
}
