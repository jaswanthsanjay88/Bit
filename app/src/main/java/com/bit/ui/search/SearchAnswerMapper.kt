package com.bit.ui.search

import com.bit.agent.harness.event.ToolStep
import com.bit.agent.harness.model.ResearchTrace
import com.bit.agent.presentation.ToolResultPresenter
import com.bit.agent.presentation.ToolUiModel
import com.bit.models.messages.MessageExecutionStatus
import com.bit.models.messages.Messages
import com.bit.models.messages.ToolChainStepData
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.json.JSONObject
import java.net.URI

/**
 * Pure presentation mapper translating existing Messages / ResearchTrace / ToolChainStepData
 * into immutable [SearchAnswerUi] models. Degrades gracefully when optional structured fields
 * (sources, chart blocks, summary splits) are absent.
 */
object SearchAnswerMapper {

    private val SEARCH_TOOLS = setOf("web_search", "search_web", "web_fetch", "fetch_url", "browser_fetch")
    private val WORKSPACE_ACTION_KEYWORDS = listOf(
        "write", "edit", "patch", "shell", "terminal", "exec", "command",
        "read_file", "list_dir", "grep", "search_files", "subagent", "todo"
    )

    private val CHART_FENCE_REGEX = Regex("""(?s)```(?:chart|bit-chart)\s*\r?\n(.*?)\r?\n```""")
    private val SUMMARY_HEADING_REGEX = Regex("""(?im)^#{1,3}\s+summary\.?\s*$""")
    private val RECOMMENDATION_HEADING_REGEX = Regex("""(?im)^#{1,3}\s+recommendations?\.?\s*$""")
    private val PERCENT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*%""")

    fun isWebSearchMessage(message: Messages): Boolean {
        val steps = message.toolChainSteps.orEmpty()
        val hasWorkspaceTools = steps.any { s ->
            val n = s.toolName.lowercase()
            WORKSPACE_ACTION_KEYWORDS.any { n.contains(it) }
        }
        if (hasWorkspaceTools) return false

        val hasSearchTool = steps.any { s ->
            val n = s.toolName.lowercase()
            SEARCH_TOOLS.any { n.contains(it) }
        }
        val hasTraceData = message.researchTrace?.phases?.any {
            it.queries.isNotEmpty() || it.sources.isNotEmpty() || it.activeFetchingUrl != null
        } == true

        return hasSearchTool || hasTraceData
    }

    fun isLiveWebSearch(
        liveTrace: ResearchTrace?,
        liveSteps: List<ToolStep>
    ): Boolean {
        val hasWorkspaceTools = liveSteps.any { s ->
            val n = s.tool.lowercase()
            WORKSPACE_ACTION_KEYWORDS.any { n.contains(it) }
        }
        if (hasWorkspaceTools) return false

        val hasSearchStep = liveSteps.any { s ->
            val n = s.tool.lowercase()
            SEARCH_TOOLS.any { n.contains(it) }
        }
        val hasTrace = liveTrace?.phases?.any {
            it.queries.isNotEmpty() || it.sources.isNotEmpty() || it.activeFetchingUrl != null
        } == true

        return hasSearchStep || hasTrace
    }

    fun mapCompleted(
        userQuestion: String,
        assistantMsg: Messages
    ): SearchAnswerUi {
        val rawBody = stripThinkAndArtifacts(assistantMsg.content.content)
        val sources = collectSources(
            trace = assistantMsg.researchTrace,
            steps = assistantMsg.toolChainSteps.orEmpty()
        )
        val parsed = extractBodyChartAndSummary(rawBody)
        val query = assistantMsg.researchTrace?.phases
            ?.flatMap { it.queries }
            ?.firstOrNull { it.isNotBlank() }
            ?: extractQueryFromSteps(assistantMsg.toolChainSteps.orEmpty())

        val failedReason = (assistantMsg.executionStatus as? MessageExecutionStatus.Failed)?.reason
            ?.takeIf { it.isNotBlank() }
        val isError = failedReason != null || (parsed.bodyMarkdown.isBlank() && assistantMsg.executionStatus != null)

        val phase = when {
            isError -> SearchPhaseState.Error
            parsed.bodyMarkdown.isBlank() && sources.isEmpty() -> SearchPhaseState.Error
            else -> SearchPhaseState.Done
        }

        return SearchAnswerUi(
            id = assistantMsg.msgId.ifBlank { "search-${assistantMsg.hashCode()}" },
            questionText = userQuestion.trim(),
            phase = phase,
            activeQuery = query,
            bodyMarkdown = parsed.bodyMarkdown,
            sources = sources,
            chart = parsed.chart,
            summary = parsed.summary,
            errorMessage = if (phase == SearchPhaseState.Error) {
                failedReason ?: "No search results found for this query."
            } else null,
            isStreaming = false
        )
    }

    fun mapLive(
        runId: String,
        userQuestion: String,
        liveTrace: ResearchTrace?,
        liveSteps: List<ToolStep>,
        streamingText: String,
        isGenerating: Boolean,
        errorText: String?
    ): SearchAnswerUi {
        val cleanStreaming = stripThinkAndArtifacts(streamingText)
        val syntheticSteps = liveSteps.mapIndexed { idx, s ->
            ToolChainStepData(
                round = idx + 1,
                toolName = s.tool,
                pluginName = "Web",
                args = s.rawArgs,
                result = s.summary.orEmpty(),
                executionTimeMs = s.durationMs,
                success = s.success,
                toolCallId = s.id
            )
        }
        val sources = collectSources(trace = liveTrace, steps = syntheticSteps)
        val query = liveTrace?.phases?.flatMap { it.queries }?.lastOrNull { it.isNotBlank() }
            ?: extractQueryFromSteps(syntheticSteps)
            ?: userQuestion.trim().takeIf { it.isNotBlank() }
        val readingUrl = liveTrace?.phases?.firstNotNullOfOrNull { it.activeFetchingUrl }
            ?: sources.lastOrNull()?.siteName
        val readingSite = readingUrl?.let { siteNameFromUrl(it) }

        val parsed = if (cleanStreaming.isNotBlank()) extractBodyChartAndSummary(cleanStreaming) else ParsedAnswerParts("")

        val phase = when {
            !isGenerating && errorText != null -> SearchPhaseState.Error
            cleanStreaming.isNotBlank() -> if (isGenerating) SearchPhaseState.Writing else SearchPhaseState.Done
            sources.isNotEmpty() || liveTrace?.phases?.any { it.activeFetchingUrl != null } == true ->
                SearchPhaseState.ReadingSources
            isGenerating -> SearchPhaseState.Searching
            errorText != null -> SearchPhaseState.Error
            else -> SearchPhaseState.Searching
        }

        return SearchAnswerUi(
            id = "live-search-$runId",
            questionText = userQuestion.trim(),
            phase = phase,
            activeQuery = query,
            currentReadingSite = readingSite,
            bodyMarkdown = parsed.bodyMarkdown,
            sources = sources,
            chart = if (!isGenerating) parsed.chart else null,
            summary = if (!isGenerating) parsed.summary else null,
            errorMessage = errorText,
            isStreaming = isGenerating
        )
    }

    internal data class ParsedAnswerParts(
        val bodyMarkdown: String,
        val chart: SearchChartData? = null,
        val summary: SearchSummaryBlock? = null
    )

    internal fun extractBodyChartAndSummary(rawMarkdown: String): ParsedAnswerParts {
        if (rawMarkdown.isBlank()) return ParsedAnswerParts("")

        var working = rawMarkdown.trim()
        var chartData: SearchChartData? = null

        val fenceMatch = CHART_FENCE_REGEX.find(working)
        if (fenceMatch != null) {
            chartData = parseJsonChart(fenceMatch.groupValues[1].trim())
            if (chartData != null) {
                working = (working.substring(0, fenceMatch.range.first) + working.substring(fenceMatch.range.last + 1))
                    .trim()
            }
        }

        if (chartData == null) {
            chartData = extractPercentTableChart(working)
        }

        val summaryMatch = SUMMARY_HEADING_REGEX.find(working)
        val summaryBlock = if (summaryMatch != null) {
            val mainBody = working.substring(0, summaryMatch.range.first).trim()
            val tail = working.substring(summaryMatch.range.last + 1).trim()
            val recMatch = RECOMMENDATION_HEADING_REGEX.find(tail)
            val (paragraph, recList) = if (recMatch != null) {
                val p = tail.substring(0, recMatch.range.first).trim()
                val recRaw = tail.substring(recMatch.range.last + 1).trim()
                val items = recRaw.lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .map { line ->
                        line.removePrefix("- [x]")
                            .removePrefix("- [X]")
                            .removePrefix("- [ ]")
                            .removePrefix("- ")
                            .removePrefix("* ")
                            .replace(Regex("""^\d+\.\s+"""), "")
                            .trim()
                    }
                    .filter { it.isNotEmpty() }
                    .toImmutableList()
                p to items
            } else {
                tail to persistentListOf()
            }
            if (paragraph.isNotBlank() || recList.isNotEmpty()) {
                working = mainBody
                SearchSummaryBlock(
                    heading = "Summary",
                    paragraphMarkdown = paragraph,
                    recommendationsHeading = "Recommendation",
                    recommendations = recList
                )
            } else null
        } else null

        return ParsedAnswerParts(
            bodyMarkdown = working,
            chart = chartData,
            summary = summaryBlock
        )
    }

    private fun parseJsonChart(jsonText: String): SearchChartData? {
        return runCatching {
            val obj = JSONObject(jsonText)
            val title = obj.optString("title", "Comparison").ifBlank { "Comparison" }
            val typeStr = obj.optString("type", "bar").lowercase()
            val catsArr = obj.optJSONArray("categories") ?: return@runCatching null
            val categories = buildList {
                for (i in 0 until catsArr.length()) {
                    val label = catsArr.optString(i).trim()
                    if (label.isNotEmpty()) add(label)
                }
            }.toImmutableList()
            if (categories.size < 2) return@runCatching null

            val seriesArr = obj.optJSONArray("series")
            val seriesList = if (seriesArr != null && seriesArr.length() > 0) {
                buildList {
                    for (i in 0 until seriesArr.length()) {
                        val sObj = seriesArr.optJSONObject(i) ?: continue
                        val sName = sObj.optString("name", "Share").ifBlank { "Share" }
                        val valsArr = sObj.optJSONArray("values") ?: continue
                        val values = buildList {
                            for (j in 0 until categories.size) {
                                add(valsArr.optDouble(j, 0.0).toFloat().coerceIn(0f, 100f))
                            }
                        }.toImmutableList()
                        add(SearchChartSeries(name = sName, values = values))
                    }
                }
            } else {
                val valsArr = obj.optJSONArray("values") ?: return@runCatching null
                val values = buildList {
                    for (j in 0 until categories.size) {
                        add(valsArr.optDouble(j, 0.0).toFloat().coerceIn(0f, 100f))
                    }
                }.toImmutableList()
                listOf(SearchChartSeries(name = obj.optString("unit", "%"), values = values))
            }

            if (seriesList.isEmpty()) return@runCatching null
            SearchChartData(
                id = "chart-${title.hashCode()}",
                title = title,
                categories = categories,
                series = seriesList.toImmutableList(),
                preferredType = if (typeStr == "line" || seriesList.size > 1) ChartType.MultiLine else ChartType.HorizontalBar
            )
        }.getOrNull()
    }

    private fun extractPercentTableChart(markdown: String): SearchChartData? {
        val lines = markdown.lines()
        var i = 0
        while (i + 2 < lines.size) {
            val headerLine = lines[i].trim()
            val sepLine = lines[i + 1].trim()
            if (headerLine.startsWith("|") && sepLine.contains("|") && sepLine.contains("-")) {
                val headers = headerLine.split("|").map { it.trim() }.filter { it.isNotEmpty() }
                if (headers.size >= 2) {
                    val categories = mutableListOf<String>()
                    val values = mutableListOf<Float>()
                    var j = i + 2
                    while (j < lines.size && lines[j].trim().startsWith("|")) {
                        val cells = lines[j].trim().split("|").map { it.trim() }.filter { it.isNotEmpty() }
                        val pctMatch = cells.drop(1).firstNotNullOfOrNull { PERCENT_REGEX.find(it) }
                        val num = pctMatch?.groupValues?.get(1)?.toFloatOrNull()
                        if (cells.isNotEmpty() && num != null) {
                            categories.add(cells.first())
                            values.add(num.coerceIn(0f, 100f))
                        }
                        j++
                    }
                    if (categories.size >= 2) {
                        return SearchChartData(
                            id = "table-chart-${headers.first().hashCode()}",
                            title = headers.drop(1).firstOrNull()?.takeIf { it.isNotBlank() } ?: headers.first(),
                            categories = categories.toImmutableList(),
                            series = persistentListOf(SearchChartSeries(headers.last(), values.toImmutableList())),
                            preferredType = ChartType.HorizontalBar
                        )
                    }
                }
            }
            i++
        }
        return null
    }

    private fun collectSources(
        trace: ResearchTrace?,
        steps: List<ToolChainStepData>
    ): ImmutableList<SearchSourceUi> {
        val seenUrls = linkedSetOf<String>()
        val result = mutableListOf<SearchSourceUi>()

        fun addSource(title: String, domain: String, url: String, snippet: String) {
            val normalizedUrl = url.trim()
            if (normalizedUrl.isEmpty() || !seenUrls.add(normalizedUrl)) return
            val resolvedDomain = domain.ifBlank { domainFromUrl(normalizedUrl) }
            val resolvedSite = siteNameFromDomain(resolvedDomain)
            val cleanTitle = title.trim().takeIf {
                it.isNotEmpty() && !it.startsWith("http://", ignoreCase = true) && !it.startsWith("https://", ignoreCase = true)
            } ?: resolvedSite
            val favicon = resolvedDomain.takeIf { it.contains('.') }?.let {
                "https://www.google.com/s2/favicons?domain=$it&sz=64"
            }
            result += SearchSourceUi(
                id = "src-${result.size + 1}-${resolvedDomain.hashCode()}",
                index = result.size + 1,
                siteName = resolvedSite,
                title = cleanTitle,
                domain = resolvedDomain,
                url = normalizedUrl,
                snippet = snippet.trim(),
                supportingPoint = snippet.trim().takeIf { it.isNotBlank() },
                faviconUrl = favicon
            )
        }

        trace?.phases.orEmpty().forEach { phase ->
            phase.sources.forEach { s ->
                addSource(s.title, s.domain, s.url, s.snippet)
            }
        }

        steps.forEach { step ->
            val presented = ToolResultPresenter.present(step.toolName, step.result, step.args)
            when (presented) {
                is ToolUiModel.WebSearchUi -> presented.results.forEach { item ->
                    addSource(item.title, item.domain, item.url, item.snippet)
                }
                is ToolUiModel.WebFetchUi -> {
                    if (presented.url.isNotBlank()) {
                        addSource(presented.pageTitle, presented.domain, presented.url, presented.contentSnippet)
                    }
                }
                else -> Unit
            }
        }

        return result.toImmutableList()
    }

    private fun extractQueryFromSteps(steps: List<ToolChainStepData>): String? {
        steps.forEach { step ->
            val raw = step.args.trim()
            if (raw.startsWith("{")) {
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                if (obj != null) {
                    val q = (obj.opt("query") ?: obj.opt("q") ?: obj.opt("search_query"))?.toString()?.trim()
                    if (!q.isNullOrBlank() && q != "null") return q
                }
            }
        }
        return null
    }

    private fun stripThinkAndArtifacts(raw: String): String {
        return raw
            .replace(Regex("""(?s)<(?:think|thought)>.*?</(?:think|thought)>"""), "")
            .replace(Regex("""(?s)<(?:think|thought)>.*$"""), "")
            .replace("<context_summary>", "")
            .replace("</context_summary>", "")
            .removeSuffix("\n\n_Stopped_")
            .removeSuffix("_Stopped_")
            .trim()
    }

    private fun domainFromUrl(url: String): String {
        return runCatching {
            URI(url).host?.removePrefix("www.") ?: url
        }.getOrElse { url }
    }

    private fun siteNameFromUrl(url: String): String = siteNameFromDomain(domainFromUrl(url))

    private fun siteNameFromDomain(domain: String): String {
        val clean = domain.removePrefix("www.").substringBefore('/')
        val base = clean.substringBefore('.').trim()
        return if (base.isNotEmpty()) {
            base.replaceFirstChar { it.uppercase() }
        } else {
            clean
        }
    }
}
