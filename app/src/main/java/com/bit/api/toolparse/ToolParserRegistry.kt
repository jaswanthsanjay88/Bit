/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Inspired by vLLM tool_parsers architecture (ToolParserManager registry).
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.api.toolparse

import android.util.Log
import com.bit.api.toolparse.parsers.CompositeToolParser
import com.bit.api.toolparse.parsers.DeepSeekDsmlParser
import com.bit.api.toolparse.parsers.DeepSeekV3Parser
import com.bit.api.toolparse.parsers.FencedJsonParser
import com.bit.api.toolparse.parsers.HarmonyParser
import com.bit.api.toolparse.parsers.HermesQwenParser
import com.bit.api.toolparse.parsers.LlamaParser
import com.bit.api.toolparse.parsers.MistralParser
import com.bit.api.toolparse.parsers.PythonicParser
import java.util.concurrent.ConcurrentHashMap

/**
 * Model-family tool parser registry (inspired by vLLM's ToolParserManager).
 *
 * Supports lazy registration of parser factories, model-specific dispatch,
 * and dynamic buffer sniffing for auto-detection.
 */
object ToolParserRegistry {

    private const val TAG = "ToolParser"

    private val factories = ConcurrentHashMap<String, () -> ToolCallParser>()
    private val modelMappings = ConcurrentHashMap<String, String>()

    init {
        registerBuiltins()
    }

    private fun registerBuiltins() {
        register("deepseek_dsml") { DeepSeekDsmlParser() }
        register("deepseek_v3") { DeepSeekV3Parser() }
        register("hermes_qwen") { HermesQwenParser() }
        register("mistral") { MistralParser() }
        register("llama") { LlamaParser() }
        register("harmony") { HarmonyParser() }
        register("fenced_json") { FencedJsonParser() }
        register("pythonic") { PythonicParser() }
    }

    /**
     * Registers a tool parser factory by name.
     */
    fun register(name: String, factory: () -> ToolCallParser) {
        factories[name.lowercase()] = factory
    }

    /**
     * Maps an explicit model id pattern to a registered parser name.
     */
    fun mapModel(modelPattern: String, parserName: String) {
        modelMappings[modelPattern.lowercase()] = parserName.lowercase()
    }

    /**
     * Resolves the appropriate tool call parser for a given model ID.
     * Logs `[ToolParser] matched <id> for model <modelId>`.
     */
    fun forModel(modelId: String?): ToolCallParser {
        val mid = modelId?.trim()?.lowercase().orEmpty()

        // 1. Check explicit mappings
        for ((pattern, parserName) in modelMappings) {
            if (mid.contains(pattern)) {
                val factory = factories[parserName]
                if (factory != null) {
                    val p = factory()
                    Log.d(TAG, "[ToolParser] matched ${p.id} for model $modelId")
                    return p
                }
            }
        }

        // 2. Pattern matching based on model family
        val parser: ToolCallParser = when {
            mid.contains("deepseek-v3") || mid.contains("deepseek_v3") -> DeepSeekV3Parser()
            mid.contains("deepseek") || mid.contains("deep-seek") -> DeepSeekDsmlParser()
            mid.contains("qwen") || mid.contains("hermes") -> HermesQwenParser()
            mid.contains("mistral") || mid.contains("mixtral") -> MistralParser()
            mid.contains("llama") -> LlamaParser()
            mid.contains("gpt-oss") || mid.contains("harmony") -> HarmonyParser()
            else -> CompositeToolParser()
        }

        Log.d(TAG, "[ToolParser] matched ${parser.id} for model $modelId")
        return parser
    }

    /**
     * Inspects a raw text buffer and returns the first registered parser that sniffs a match.
     */
    fun autoDetect(buffer: String): ToolCallParser? {
        val priorityOrder = listOf(
            "deepseek_dsml",
            "deepseek_v3",
            "hermes_qwen",
            "mistral",
            "llama",
            "harmony",
            "fenced_json",
            "pythonic"
        )
        for (name in priorityOrder) {
            val factory = factories[name] ?: continue
            val parser = factory()
            if (parser.sniff(buffer)) {
                Log.d(TAG, "[ToolParser] matched ${parser.id} via autoDetect")
                return parser
            }
        }
        return null
    }

    /**
     * Returns all registered parser instances.
     */
    fun all(): List<ToolCallParser> {
        return factories.values.map { it() }
    }
}
