package com.bit.ui.search

import com.bit.agent.harness.event.ToolStep
import com.bit.agent.harness.model.ResearchPhase
import com.bit.agent.harness.model.ResearchSourceItem
import com.bit.agent.harness.model.ResearchTrace
import com.bit.models.messages.ContentType
import com.bit.models.messages.MessageContent
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.messages.Messages
import com.bit.models.messages.Role
import com.bit.models.messages.ToolChainStepData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAnswerMapperTest {

    @Test
    fun routingDistinguishesPureSearchFromWorkspaceRun() {
        val searchOnly = Messages(
            msgId = "m1",
            role = Role.Assistant,
            content = MessageContent(ContentType.Text, "Answer"),
            toolChainSteps = listOf(
                ToolChainStepData(1, "web_search", "Web", """{"query":"kotlin"}""", "ok", 400L, true)
            )
        )
        val workspaceRun = Messages(
            msgId = "m2",
            role = Role.Assistant,
            content = MessageContent(ContentType.Text, "Done"),
            toolChainSteps = listOf(
                ToolChainStepData(1, "web_search", "Web", """{"query":"docs"}""", "ok", 200L, true),
                ToolChainStepData(2, "write_file", "Workspace", """{"path":"index.html"}""", "ok", 100L, true)
            )
        )

        assertTrue(SearchAnswerMapper.isWebSearchMessage(searchOnly))
        assertFalse(SearchAnswerMapper.isWebSearchMessage(workspaceRun))
    }

    @Test
    fun mapCompletedExtractsSourcesChartAndSummaryGracefully() {
        val markdown = """
            ## Overview.
            
            **Local inference** saves memory [1].
            
            ```chart
            {
              "title": "Memory Reduction",
              "categories": ["Q4_K_M", "Q8_0"],
              "values": [70, 48]
            }
            ```
            
            ## Summary
            
            **Balanced choice** is 4-bit quantization.
            
            ## Recommendation
            
            - [x] Use Q4_K_M for 8 GB phones
            - Prefer Vulkan GPU offload
        """.trimIndent()

        val msg = Messages(
            msgId = "m3",
            role = Role.Assistant,
            content = MessageContent(ContentType.Text, markdown),
            researchTrace = ResearchTrace(
                phases = listOf(
                    ResearchPhase(
                        id = "p1",
                        title = "Searching",
                        queries = listOf("local llm memory"),
                        sources = listOf(
                            ResearchSourceItem("Llama.cpp Docs", "github.com", "https://github.com/ggerganov/llama.cpp", true, true, "Benchmark snippet"),
                            ResearchSourceItem("https://example.org/raw", "example.org", "https://example.org/raw", true, true, "Secondary note")
                        )
                    )
                ),
                isRunning = false,
                durationMs = 1800L
            )
        )

        val mapped = SearchAnswerMapper.mapCompleted("Compare quantization formats", msg)
        assertEquals(SearchPhaseState.Done, mapped.phase)
        assertEquals(2, mapped.sources.size)
        assertEquals("Github", mapped.sources[0].siteName)
        assertEquals("Llama.cpp Docs", mapped.sources[0].title)
        // Never display raw URL as heading/title
        assertEquals("Example", mapped.sources[1].title)

        assertNotNull(mapped.chart)
        assertEquals("Memory Reduction", mapped.chart?.title)
        assertEquals(listOf("Q4_K_M", "Q8_0"), mapped.chart?.categories)
        assertEquals(listOf(70f, 48f), mapped.chart?.series?.first()?.values)

        assertNotNull(mapped.summary)
        assertEquals(listOf("Use Q4_K_M for 8 GB phones", "Prefer Vulkan GPU offload"), mapped.summary?.recommendations)
        assertFalse(mapped.bodyMarkdown.contains("```chart"))
    }

    @Test
    fun missingSourcesChartAndSummaryDegradeToNulls() {
        val msg = Messages(
            msgId = "m4",
            role = Role.Assistant,
            content = MessageContent(ContentType.Text, "Plain answer with no structured metadata."),
            toolChainSteps = listOf(
                ToolChainStepData(1, "web_search", "Web", """{"query":"plain"}""", "empty", 100L, true)
            )
        )
        val mapped = SearchAnswerMapper.mapCompleted("Plain query", msg)
        assertEquals(SearchPhaseState.Done, mapped.phase)
        assertTrue(mapped.sources.isEmpty())
        assertNull(mapped.chart)
        assertNull(mapped.summary)
    }

    @Test
    fun liveStatesProgressCleanlyWithoutRegression() {
        val searching = SearchAnswerMapper.mapLive(
            runId = "r1",
            userQuestion = "Best Android benchmark",
            liveTrace = ResearchTrace(
                phases = listOf(ResearchPhase("p1", "Searching", queries = listOf("android benchmark"))),
                isRunning = true
            ),
            liveSteps = emptyList(),
            streamingText = "",
            isGenerating = true,
            errorText = null
        )
        assertEquals(SearchPhaseState.Searching, searching.phase)
        assertEquals("android benchmark", searching.activeQuery)

        val reading = SearchAnswerMapper.mapLive(
            runId = "r1",
            userQuestion = "Best Android benchmark",
            liveTrace = ResearchTrace(
                phases = listOf(
                    ResearchPhase(
                        id = "p1",
                        title = "Reading",
                        sources = listOf(ResearchSourceItem("Android Developers", "developer.android.com", "https://developer.android.com/benchmark", true)),
                        activeFetchingUrl = "https://developer.android.com/benchmark"
                    )
                ),
                isRunning = true
            ),
            liveSteps = listOf(ToolStep(id = "s1", tool = "web_search", label = "Web", rawArgs = "{}")),
            streamingText = "",
            isGenerating = true,
            errorText = null
        )
        assertEquals(SearchPhaseState.ReadingSources, reading.phase)
        assertEquals(1, reading.sources.size)

        val writing = SearchAnswerMapper.mapLive(
            runId = "r1",
            userQuestion = "Best Android benchmark",
            liveTrace = reading.let { null },
            liveSteps = listOf(ToolStep(id = "s1", tool = "web_search", label = "Web", rawArgs = "{}")),
            streamingText = "Writing answer now...",
            isGenerating = true,
            errorText = null
        )
        assertEquals(SearchPhaseState.Writing, writing.phase)
        assertNull(writing.chart)

        val failed = SearchAnswerMapper.mapCompleted(
            "Broken query",
            Messages(
                msgId = "m_err",
                role = Role.Assistant,
                content = MessageContent(ContentType.Text, ""),
                executionStatus = MessageExecutionStatus.Failed("Network timeout"),
                toolChainSteps = listOf(ToolChainStepData(1, "web_search", "Web", "{}", "", 10L, false))
            )
        )
        assertEquals(SearchPhaseState.Error, failed.phase)
        assertEquals("Network timeout", failed.errorMessage)
    }
}
