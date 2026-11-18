/*
 * Copyright (C) 2024-2026 The Android Open Source Project & BIT Sovereign AI
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.bit.agent.harness.tools

import android.content.Context
import com.bit.agent.harness.model.ToolObservation
import com.bit.api.ToolDefinition
import com.bit.api.ToolFunction
import com.bit.api.ToolParameters
import com.bit.api.ToolProperty
import com.bit.plugins.WebSearchPlugin
import com.dark.gguf_lib.toolcalling.ToolCall
import org.json.JSONObject

/**
 * Native Web Search Tool.
 * Directly grounded via WebSearchPlugin without waiting on dynamic reflection or plugin registration timing.
 */
class WebSearchTool(private val context: Context) : AgentTool {
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = false

    private val plugin = WebSearchPlugin(context)

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "web_search",
            description = "Search the web for current, live information, news, documentation, or facts beyond training knowledge.",
            parameters = ToolParameters(
                properties = mapOf(
                    "query" to ToolProperty(
                        type = "string",
                        description = "The targeted search query"
                    ),
                    "num_results" to ToolProperty(
                        type = "integer",
                        description = "Number of results to return (default 5)"
                    )
                ),
                required = listOf("query")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        return runCatching {
            val args = if (argumentsJson.isNotBlank()) JSONObject(argumentsJson) else JSONObject()
            val toolCall = ToolCall(
                name = "web_search",
                arguments = args
            )
            val res = plugin.executeTool(toolCall)
            if (res.isSuccess) {
                val data = res.getOrThrow()
                ToolObservation.success(
                    summary = "Web search succeeded",
                    payload = plugin.serializeResult(data)
                )
            } else {
                ToolObservation.error(
                    summary = "Web search failed",
                    recoveryHint = res.exceptionOrNull()?.message ?: "Unknown search error"
                )
            }
        }.getOrElse { e ->
            ToolObservation.error(
                summary = "Web search failed with exception",
                recoveryHint = e.message ?: e.toString()
            )
        }
    }
}

/**
 * Native Web Fetch Tool.
 * Fetches and reads clean markdown text from a specific URL.
 */
class WebFetchTool(private val context: Context) : AgentTool {
    override val isDefaultExposure: Boolean = true
    override val requiresApproval: Boolean = false

    private val plugin = WebSearchPlugin(context)

    override val definition: ToolDefinition = ToolDefinition(
        type = "function",
        function = ToolFunction(
            name = "web_fetch",
            description = "Fetch and read the full text content of a web page URL. Use after web_search for deep article details.",
            parameters = ToolParameters(
                properties = mapOf(
                    "url" to ToolProperty(
                        type = "string",
                        description = "The target webpage URL to fetch"
                    ),
                    "maxChars" to ToolProperty(
                        type = "integer",
                        description = "Maximum characters of text to return (default 8000)"
                    )
                ),
                required = listOf("url")
            )
        )
    )

    override suspend fun execute(argumentsJson: String): ToolObservation {
        return runCatching {
            val args = if (argumentsJson.isNotBlank()) JSONObject(argumentsJson) else JSONObject()
            val toolCall = ToolCall(
                name = "web_fetch",
                arguments = args
            )
            val res = plugin.executeTool(toolCall)
            if (res.isSuccess) {
                val data = res.getOrThrow()
                ToolObservation.success(
                    summary = "Web fetch succeeded",
                    payload = plugin.serializeResult(data)
                )
            } else {
                ToolObservation.error(
                    summary = "Web fetch failed",
                    recoveryHint = res.exceptionOrNull()?.message ?: "Unknown fetch error"
                )
            }
        }.getOrElse { e ->
            ToolObservation.error(
                summary = "Web fetch failed with exception",
                recoveryHint = e.message ?: e.toString()
            )
        }
    }
}
