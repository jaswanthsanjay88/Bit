package com.bit.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.bit.agent.harness.model.ResearchSourceItem
import com.bit.agent.harness.model.ResearchTrace
import com.bit.models.messages.Messages
import com.bit.models.messages.ToolChainStepData
import com.bit.ui.icons.TnIcons
import com.bit.ui.screen.home.parseThinkingTags
import com.bit.viewmodel.AgentPhase
import org.json.JSONObject

// ── Data Model ──

/**
 * Granular chronological steps rendered inside a Maivii-style [StepTimeline].
 * Each step holds an ordered execution interval ([startMs] and optional [endMs]).
 */
sealed interface TraceStep {
    val startMs: Long
    val endMs: Long?

    val durationMs: Long
        get() = if (endMs != null && endMs!! >= startMs) endMs!! - startMs else 0L

    data class Thought(
        val text: String,
        override val startMs: Long = 0L,
        override val endMs: Long? = null,
        val tokens: Int? = null
    ) : TraceStep {
        constructor(text: String, durationMs: Long) : this(
            text = text,
            startMs = 0L,
            endMs = durationMs
        )
    }

    data class Search(
        val queries: List<String> = emptyList(),
        val sources: List<ResearchSourceItem> = emptyList(),
        override val startMs: Long = 0L,
        override val endMs: Long? = null
    ) : TraceStep {
        val query: String get() = queries.firstOrNull() ?: ""
        val additionalQueries: List<String> get() = queries.drop(1)

        constructor(
            query: String,
            sources: List<ResearchSourceItem> = emptyList(),
            startMs: Long = 0L,
            endMs: Long? = null,
            additionalQueries: List<String> = emptyList()
        ) : this(
            queries = (listOf(query) + additionalQueries).filter { it.isNotBlank() },
            sources = sources,
            startMs = startMs,
            endMs = endMs
        )

        constructor(
            query: String,
            sources: List<ResearchSourceItem> = emptyList(),
            durationMs: Long = 0L,
            additionalQueries: List<String> = emptyList()
        ) : this(
            queries = (listOf(query) + additionalQueries).filter { it.isNotBlank() },
            sources = sources,
            startMs = 0L,
            endMs = durationMs
        )
    }

    data class Tool(
        val name: String,
        val args: String = "",
        val output: String? = null,
        val success: Boolean = true,
        override val startMs: Long = 0L,
        override val endMs: Long? = null,
        val pluginName: String = ""
    ) : TraceStep {
        constructor(
            name: String,
            pluginName: String = "",
            args: String = "",
            output: String? = null,
            durationMs: Long = 0L,
            success: Boolean = true
        ) : this(
            name = name,
            args = args,
            output = output,
            success = success,
            startMs = 0L,
            endMs = durationMs,
            pluginName = pluginName
        )
    }
}

typealias ToolRun = TraceStep.Tool

/**
 * Merges consecutive back-to-back steps of the same type into a single row.
 */
fun List<TraceStep>.mergeConsecutive(): List<TraceStep> {
    if (size <= 1) return this
    val merged = mutableListOf<TraceStep>()
    for (step in this) {
        val last = merged.lastOrNull()
        if (last != null && last::class == step::class) {
            when {
                last is TraceStep.Thought && step is TraceStep.Thought -> {
                    val mergedText = when {
                        last.text.isBlank() -> step.text
                        step.text.isBlank() -> last.text
                        else -> "${last.text}\n\n${step.text}"
                    }
                    val mergedStart = minOf(last.startMs, step.startMs)
                    val lEnd = last.endMs
                    val sEnd = step.endMs
                    val mergedEnd = if (lEnd == null || sEnd == null) null else maxOf(lEnd, sEnd)
                    merged[merged.lastIndex] = TraceStep.Thought(
                        text = mergedText,
                        startMs = mergedStart,
                        endMs = mergedEnd,
                        tokens = step.tokens ?: last.tokens
                    )
                }
                last is TraceStep.Search && step is TraceStep.Search -> {
                    val mergedQueries = (last.queries + step.queries).filter { it.isNotBlank() }.distinct()
                    val mergedSources = (last.sources + step.sources).distinctBy { it.url }
                    val mergedStart = minOf(last.startMs, step.startMs)
                    val lEnd = last.endMs
                    val sEnd = step.endMs
                    val mergedEnd = if (lEnd == null || sEnd == null) null else maxOf(lEnd, sEnd)
                    merged[merged.lastIndex] = TraceStep.Search(
                        queries = mergedQueries,
                        sources = mergedSources,
                        startMs = mergedStart,
                        endMs = mergedEnd
                    )
                }
                last is TraceStep.Tool && step is TraceStep.Tool -> {
                    val mergedStart = minOf(last.startMs, step.startMs)
                    val lEnd = last.endMs
                    val sEnd = step.endMs
                    val mergedEnd = if (lEnd == null || sEnd == null) null else maxOf(lEnd, sEnd)
                    val combinedName = if (last.name == step.name) last.name else "${last.name}, ${step.name}"
                    val combinedArgs = when {
                        last.args.isBlank() -> step.args
                        step.args.isBlank() -> last.args
                        else -> "${last.args}\n${step.args}"
                    }
                    val combinedOutput = listOfNotNull(last.output?.trim(), step.output?.trim())
                        .filter { it.isNotBlank() }
                        .joinToString("\n\n")
                        .takeIf { it.isNotBlank() }
                    merged[merged.lastIndex] = TraceStep.Tool(
                        name = combinedName,
                        args = combinedArgs,
                        output = combinedOutput,
                        success = last.success && step.success,
                        startMs = mergedStart,
                        endMs = mergedEnd,
                        pluginName = last.pluginName
                    )
                }
                else -> merged.add(step)
            }
        } else {
            merged.add(step)
        }
    }
    return merged
}

// ── Legacy Summary Helper (maintained for test compatibility) ──

data class ActivitySummary(
    val title: String,
    val icon: ImageVector,
    val isRunning: Boolean = false
)

fun summarizeActivity(
    steps: List<TraceStep>,
    elapsedMs: Long,
    isRunning: Boolean = false,
    runningPhase: String? = null
): ActivitySummary {
    if (isRunning) {
        val label = when {
            !runningPhase.isNullOrBlank() -> runningPhase
            steps.any { it is TraceStep.Search } -> "Searching the web…"
            steps.any { it is TraceStep.Tool } -> {
                val lastTool = steps.filterIsInstance<TraceStep.Tool>().lastOrNull()
                if (lastTool != null) {
                    com.bit.agent.harness.event.labelForTool(lastTool.name)
                } else "Executing tool…"
            }
            steps.any { it is TraceStep.Thought } -> "Thinking…"
            else -> "Thinking…"
        }
        val icon = when {
            steps.any { it is TraceStep.Search } -> TnIcons.Search
            steps.any { it is TraceStep.Tool } -> TnIcons.Wrench
            else -> TnIcons.BrainCircuit
        }
        return ActivitySummary(
            title = label,
            icon = icon,
            isRunning = true
        )
    }

    val searches = steps.filterIsInstance<TraceStep.Search>()
    val tools = steps.filterIsInstance<TraceStep.Tool>()
    val thoughts = steps.filterIsInstance<TraceStep.Thought>()
    val totalStepDuration = steps.sumOf { it.durationMs }
    val effectiveElapsedMs = if (elapsedMs > 0L) elapsedMs else totalStepDuration
    val secs = (effectiveElapsedMs / 1000L).coerceAtLeast(1L)

    return when {
        searches.isNotEmpty() -> {
            val totalSources = searches.sumOf { it.sources.size }
            val text = if (totalSources > 0) {
                "Researched ${secs}s · $totalSources source${if (totalSources != 1) "s" else ""}"
            } else {
                "Researched ${secs}s"
            }
            ActivitySummary(text, TnIcons.Search)
        }
        tools.isNotEmpty() -> {
            val toolCount = tools.size
            val text = "Used $toolCount tool${if (toolCount != 1) "s" else ""} · ${secs}s"
            ActivitySummary(text, TnIcons.Wrench)
        }
        thoughts.isNotEmpty() -> {
            val text = "Thought for ${secs}s"
            ActivitySummary(text, TnIcons.BrainCircuit)
        }
        else -> {
            ActivitySummary("Activity completed · ${secs}s", TnIcons.BrainCircuit)
        }
    }
}

// ── Step Extractors ──

/** Strips internal mechanical log lines from thinking blocks. */
fun cleanThinkingContent(raw: String): String {
    return raw.lines()
        .filterNot { line ->
            val l = line.trim()
            l.startsWith("Analyzing task", ignoreCase = true) ||
            l.startsWith("Synthesizing execution plan", ignoreCase = true) ||
            l.startsWith("Executing step", ignoreCase = true) ||
            l.startsWith("Validating output", ignoreCase = true) ||
            l.startsWith("Task Execution Plan", ignoreCase = true) ||
            l.startsWith("- [x]", ignoreCase = true) ||
            l.startsWith("- [ ]", ignoreCase = true)
        }
        .joinToString("\n")
        .trim()
}

/**
 * Converts a persisted [Messages] model into unified [TraceStep] items in real
 * chronological order: Thought (planning) -> Search -> Thought (synthesis).
 */
fun buildTraceStepsFromMessage(message: Messages): List<TraceStep> {
    val result = mutableListOf<TraceStep>()

    val parsed = parseThinkingTags(message.content.content)
    val rawThink = parsed.thinkingContent?.trim().orEmpty()
    val cleanThink = cleanThinkingContent(rawThink)

    val trace = message.researchTrace
    val toolSteps = message.toolChainSteps ?: emptyList()
    val searchToolSteps = toolSteps.filter {
        it.toolName.equals("web_search", ignoreCase = true) ||
        it.toolName.equals("web_fetch", ignoreCase = true) ||
        it.toolName.equals("search_web", ignoreCase = true) ||
        it.toolName.equals("scrape_web", ignoreCase = true) ||
        it.toolName.equals("fetch_page", ignoreCase = true)
    }
    val otherToolSteps = toolSteps.filterNot {
        it.toolName.equals("web_search", ignoreCase = true) ||
        it.toolName.equals("web_fetch", ignoreCase = true) ||
        it.toolName.equals("search_web", ignoreCase = true) ||
        it.toolName.equals("scrape_web", ignoreCase = true) ||
        it.toolName.equals("fetch_page", ignoreCase = true) ||
        it.toolName.equals("direct_answer", ignoreCase = true) ||
        it.toolName.equals("direct_response", ignoreCase = true) ||
        it.toolName.equals("write_file", ignoreCase = true) ||
        it.toolName.equals("edit_file", ignoreCase = true) ||
        it.toolName.equals("multi_edit", ignoreCase = true) ||
        it.toolName.equals("apply_patch", ignoreCase = true) ||
        it.toolName.equals("create_dir", ignoreCase = true) ||
        it.toolName.equals("todo_write", ignoreCase = true) ||
        it.toolName.equals("todo", ignoreCase = true)
    }

    val hasSearch = (trace != null && (trace.phases.isNotEmpty() || trace.durationMs > 0)) || searchToolSteps.isNotEmpty()

    if (hasSearch) {
        val queries = trace?.phases?.flatMap { it.queries }?.filter { it.isNotBlank() }?.distinct()?.ifEmpty { null }
            ?: searchToolSteps.mapNotNull {
                try { JSONObject(it.args).optString("query") } catch (_: Exception) { null }
            }.filter { it.isNotBlank() }
        val sources = if (trace?.phases?.any { it.sources.isNotEmpty() } == true) {
            trace.phases.flatMap { it.sources }.distinctBy { it.url }
        } else {
            extractSourcesFromToolSteps(searchToolSteps)
        }
        val searchDuration = trace?.durationMs?.takeIf { it > 0 }
            ?: searchToolSteps.sumOf { it.executionTimeMs }.coerceAtLeast(1000L)

        // 1. Initial Thought (Planning / Decomposing)
        val planDesc = message.agentPlan?.lines()
            ?.firstOrNull { it.trim().startsWith("-") }
            ?.replace(Regex("""^-\s*\[.*?\]\s*"""), "")
            ?.replace("`", "")?.trim()
        val initialThoughtText = when {
            cleanThink.isNotBlank() -> cleanThink
            rawThink.isNotBlank() -> rawThink
            !planDesc.isNullOrBlank() -> planDesc
            queries.isNotEmpty() -> "Searching: ${queries.joinToString(", ")}"
            else -> null
        }
        val t1Duration = if (initialThoughtText != null) 1000L else 0L
        if (initialThoughtText != null) {
            result.add(
                TraceStep.Thought(
                    text = initialThoughtText,
                    startMs = 0L,
                    endMs = t1Duration
                )
            )
        }

        // 2. Search Step
        val searchStart = t1Duration
        val searchEnd = searchStart + searchDuration
        result.add(
            TraceStep.Search(
                queries = queries,
                sources = sources,
                startMs = searchStart,
                endMs = searchEnd
            )
        )

        // 3. Post-search Thought (Synthesis / Evaluation)
        val synthesisText = when {
            cleanThink.isNotBlank() && cleanThink != initialThoughtText -> cleanThink
            sources.isNotEmpty() -> "Synthesizing findings from ${sources.size} retrieved source${if (sources.size != 1) "s" else ""}."
            else -> null
        }
        if (synthesisText != null) {
            val t2Duration = 1000L
            result.add(
                TraceStep.Thought(
                    text = synthesisText,
                    startMs = searchEnd,
                    endMs = searchEnd + t2Duration
                )
            )
        }
    } else {
        // Non-search tools or thinking-only
        val thoughtText = when {
            cleanThink.isNotBlank() -> cleanThink
            rawThink.isNotBlank() -> rawThink
            else -> ""
        }
        if (thoughtText.isNotBlank()) {
            result.add(
                TraceStep.Thought(
                    text = thoughtText,
                    startMs = 0L,
                    endMs = 1500L
                )
            )
        }

        otherToolSteps.forEach { step ->
            result.add(
                TraceStep.Tool(
                    name = step.toolName,
                    pluginName = step.pluginName,
                    args = step.args,
                    output = step.result,
                    success = step.success,
                    startMs = 0L,
                    endMs = step.executionTimeMs
                )
            )
        }
    }

    val execSteps = message.executionSteps?.steps.orEmpty()
    if (execSteps.isNotEmpty()) {
        execSteps.forEach { step ->
            when (step.kind) {
                com.bit.agent.harness.event.StepKind.Thinking -> {
                    val text = step.detail?.ifBlank { null } ?: rawThink.ifBlank { null }
                    if (!text.isNullOrBlank() && result.none { it is TraceStep.Thought }) {
                        result.add(
                            TraceStep.Thought(
                                text = text,
                                startMs = step.startedAtMs,
                                endMs = step.endedAtMs ?: (step.startedAtMs + 1000L)
                            )
                        )
                    }
                }
                com.bit.agent.harness.event.StepKind.Tool -> {
                    val name = step.toolName ?: step.label
                    if (result.none { it is TraceStep.Tool && (it as TraceStep.Tool).name == name }) {
                        result.add(
                            TraceStep.Tool(
                                name = name,
                                pluginName = "",
                                args = "",
                                output = step.detail.orEmpty(),
                                success = step.status != com.bit.agent.harness.event.StepStatus.Failed,
                                startMs = step.startedAtMs,
                                endMs = step.endedAtMs ?: (step.startedAtMs + 500L)
                            )
                        )
                    }
                }
                else -> {}
            }
        }
    }

    return result.mergeConsecutive()
}

fun extractSourcesFromJson(jsonStr: String): List<ResearchSourceItem> {
    if (jsonStr.isBlank()) return emptyList()
    val items = mutableListOf<ResearchSourceItem>()
    try {
        val json = JSONObject(jsonStr)
        val arr = json.optJSONArray("results")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").ifBlank { obj.optString("domain", "") }
                val url = obj.optString("url", "")
                val domain = obj.optString("domain", "").ifBlank {
                    runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull().orEmpty()
                }
                val snippet = obj.optString("snippet", "").ifBlank { obj.optString("content", "").take(150) }
                val isHttps = url.startsWith("https://", ignoreCase = true)
                if (url.isNotBlank()) {
                    items.add(ResearchSourceItem(title = title, domain = domain, url = url, isHttps = isHttps, fetched = true, snippet = snippet))
                }
            }
        }
    } catch (_: Exception) {}
    return items.distinctBy { it.url }
}

fun extractSourcesFromToolSteps(steps: List<ToolChainStepData>): List<ResearchSourceItem> {
    val items = mutableListOf<ResearchSourceItem>()
    for (step in steps) {
        val fromResult = extractSourcesFromJson(step.result)
        items.addAll(fromResult)
    }
    return items.distinctBy { it.url }
}

/** Extension property for direct access on Messages. */
val Messages.traceSteps: List<TraceStep> get() = buildTraceStepsFromMessage(this)

/**
 * Builds live [TraceStep] items during streaming generation.
 */
fun buildLiveTraceSteps(
    liveResearchTrace: ResearchTrace,
    toolChainSteps: List<ToolChainStepData>,
    agentPhase: AgentPhase = AgentPhase.Executing
): List<TraceStep> {
    val result = mutableListOf<TraceStep>()

    val searchToolSteps = toolChainSteps.filter {
        it.toolName.equals("web_search", ignoreCase = true) ||
        it.toolName.equals("web_fetch", ignoreCase = true) ||
        it.toolName.equals("search_web", ignoreCase = true) ||
        it.toolName.equals("scrape_web", ignoreCase = true) ||
        it.toolName.equals("fetch_page", ignoreCase = true)
    }
    val otherToolSteps = toolChainSteps.filterNot {
        it.toolName.equals("web_search", ignoreCase = true) ||
        it.toolName.equals("web_fetch", ignoreCase = true) ||
        it.toolName.equals("search_web", ignoreCase = true) ||
        it.toolName.equals("scrape_web", ignoreCase = true) ||
        it.toolName.equals("fetch_page", ignoreCase = true) ||
        it.toolName.equals("direct_answer", ignoreCase = true) ||
        it.toolName.equals("direct_response", ignoreCase = true)
    }

    val hasActualSearch = searchToolSteps.isNotEmpty() ||
            liveResearchTrace.phases.any { it.queries.isNotEmpty() || it.sources.isNotEmpty() }

    if (hasActualSearch) {
        val queries = liveResearchTrace.phases.flatMap { it.queries }.filter { it.isNotBlank() }.distinct().ifEmpty {
            searchToolSteps.mapNotNull {
                try { JSONObject(it.args).optString("query") } catch (_: Exception) { null }
            }.filter { it.isNotBlank() }
        }
        val sources = if (liveResearchTrace.phases.any { it.sources.isNotEmpty() }) {
            liveResearchTrace.phases.flatMap { it.sources }.distinctBy { it.url }
        } else {
            extractSourcesFromToolSteps(searchToolSteps)
        }

        // Phase 1: Search planning
        val t1Duration = 1000L
        val searchThought = if (queries.isNotEmpty()) "Searching: ${queries.joinToString(", ")}" else "Searching the web"
        result.add(
            TraceStep.Thought(
                text = searchThought,
                startMs = 0L,
                endMs = t1Duration
            )
        )

        // Phase 2: Search step
        val isSearchRunning = liveResearchTrace.isRunning && searchToolSteps.none { it.success }
        val searchDuration = liveResearchTrace.durationMs.coerceAtLeast(searchToolSteps.sumOf { it.executionTimeMs })
        val searchStart = t1Duration
        val searchEnd = if (isSearchRunning) null else (searchStart + searchDuration.coerceAtLeast(1000L))
        result.add(
            TraceStep.Search(
                queries = queries,
                sources = sources,
                startMs = searchStart,
                endMs = searchEnd
            )
        )

        // Phase 3: Synthesis thought
        if (!isSearchRunning) {
            val synthStart = searchEnd ?: (searchStart + 1000L)
            val synthEnd = if (agentPhase == AgentPhase.Complete) synthStart + 1000L else null
            val synthLabel = if (sources.isNotEmpty()) "Synthesizing findings from ${sources.size} retrieved source${if (sources.size != 1) "s" else ""}." else "Synthesizing findings."
            result.add(
                TraceStep.Thought(
                    text = synthLabel,
                    startMs = synthStart,
                    endMs = synthEnd
                )
            )
        }
    } else {
        if (agentPhase == AgentPhase.Planning || (otherToolSteps.isEmpty() && agentPhase != AgentPhase.Complete)) {
            result.add(
                TraceStep.Thought(
                    text = "Thinking…",
                    startMs = 0L,
                    endMs = if (agentPhase == AgentPhase.Complete) 1000L else null
                )
            )
        }

        otherToolSteps.forEach { step ->
            result.add(
                TraceStep.Tool(
                    name = step.toolName,
                    pluginName = step.pluginName,
                    args = step.args,
                    output = step.result,
                    success = step.success,
                    startMs = 0L,
                    endMs = step.executionTimeMs
                )
            )
        }
    }

    return result.mergeConsecutive()
}

// ── Maivii Vertical Step Timeline ──

/**
 * Maivii's design: a vertical timeline of collapsed step rows connected by a 1dp rail via [drawBehind].
 * Each row is `icon · "Thought for 6s" · chevron`, and the answer sits directly below.
 * - Collapsed by default. Only one row expanded at a time.
 * - Once answer starts streaming, all rows stay collapsed.
 * - Plain replies with no thinking or tools show no rows at all.
 */
@Composable
fun StepTimeline(
    steps: List<TraceStep>,
    elapsedMs: Long = 0L,
    isRunning: Boolean = false,
    runningPhase: String? = null,
    isStreamingAnswer: Boolean = false,
    onOpenSourcesSheet: ((List<ResearchSourceItem>) -> Unit)? = null,
    modifier: Modifier = Modifier,
    stateKey: String? = null
) {
    val mergedSteps = remember(steps) { steps.mergeConsecutive() }
    if (mergedSteps.isEmpty() && !isRunning) return

    val resolvedKey = stateKey ?: "timeline_${mergedSteps.firstOrNull()?.startMs ?: 0L}_${mergedSteps.size}"
    var isExpanded by rememberSaveable(resolvedKey) { mutableStateOf(false) }
    var internalSheetSources by remember { mutableStateOf<List<ResearchSourceItem>?>(null) }
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion

    // Auto-collapse when answer starts streaming
    LaunchedEffect(isStreamingAnswer) {
        if (isStreamingAnswer) {
            isExpanded = false
        }
    }

    val summary = remember(mergedSteps, elapsedMs, isRunning, runningPhase) {
        summarizeActivity(mergedSteps, elapsedMs, isRunning, runningPhase)
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "chevron_rotation"
    )
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
    ) {
        val cleanTitle = remember(summary.title, isRunning) {
            val t = summary.title.trim()
            if (isRunning && t.startsWith("Thinking", ignoreCase = true)) {
                "Thinking"
            } else {
                t.removeSuffix("…")
            }
        }

        // Collapsed row: accessible >=48dp touch height and readable contrast
        Row(
            modifier = Modifier
                .wrapContentWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    haptics.selection()
                    isExpanded = !isExpanded
                }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = cleanTitle,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (isExpanded) "Collapse steps" else "Expand steps",
                modifier = Modifier
                    .size(14.dp)
                    .rotate(chevronRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Expanded content: shows thoughts/steps with smooth fluid expansion
        androidx.compose.animation.AnimatedVisibility(
            visible = isExpanded,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                if (mergedSteps.size == 1 && mergedSteps[0] is TraceStep.Thought) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                    ) {
                        ExpandedThoughtContent(step = mergedSteps[0] as TraceStep.Thought)
                    }
                } else {
                    mergedSteps.forEachIndexed { index, step ->
                        StepRow(
                            step = step,
                            index = index,
                            totalSteps = mergedSteps.size,
                            isExpanded = true,
                            onToggleExpand = {},
                            onOpenSourcesSheet = { s ->
                                if (onOpenSourcesSheet != null) onOpenSourcesSheet(s) else internalSheetSources = s
                            }
                        )
                    }
                }
            }
        }
    }

    internalSheetSources?.let { sources ->
        SourcesBottomSheet(
            sources = sources,
            onDismiss = { internalSheetSources = null }
        )
    }
}

/** Wrapper for backward-compatibility with [ActivityBlock] call sites. */
@Composable
fun ActivityBlock(
    steps: List<TraceStep>,
    elapsedMs: Long = 0L,
    isRunning: Boolean = false,
    runningPhase: String? = null,
    isStreamingAnswer: Boolean = false,
    onOpenSourcesSheet: ((List<ResearchSourceItem>) -> Unit)? = null,
    modifier: Modifier = Modifier,
    stateKey: String? = null
) {
    StepTimeline(
        steps = steps,
        elapsedMs = elapsedMs,
        isRunning = isRunning,
        runningPhase = runningPhase,
        isStreamingAnswer = isStreamingAnswer,
        onOpenSourcesSheet = onOpenSourcesSheet,
        modifier = modifier,
        stateKey = stateKey
    )
}

/**
 * Direct composable for rendering a [TurnUi] event-driven trace.
 */
@Composable
fun TurnTraceView(
    turnUi: com.bit.agent.harness.event.TurnUi,
    onToggleExpand: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val steps = remember(turnUi) {
        val list = mutableListOf<TraceStep>()
        if (turnUi.reasoning.isNotBlank()) {
            list.add(TraceStep.Thought(text = turnUi.reasoning, durationMs = turnUi.thinkMs))
        }
        turnUi.steps.forEach { s ->
            if (s.tool.contains("search", ignoreCase = true)) {
                val sources = extractSourcesFromJson(s.output.orEmpty())
                list.add(TraceStep.Search(query = s.label, sources = sources, durationMs = s.durationMs))
            } else {
                list.add(TraceStep.Tool(name = s.tool, output = s.summary, success = s.success, durationMs = s.durationMs))
            }
        }
        list
    }
    StepTimeline(
        steps = steps,
        elapsedMs = turnUi.thinkMs,
        isRunning = !turnUi.finished,
        runningPhase = turnUi.activeToolLabel,
        isStreamingAnswer = turnUi.answer.isNotEmpty(),
        modifier = modifier
    )
}

// ── Step Row Composable ──

@Composable
private fun StepRow(
    step: TraceStep,
    index: Int,
    totalSteps: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenSourcesSheet: (List<ResearchSourceItem>) -> Unit,
    modifier: Modifier = Modifier
) {
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val isRunning = step.endMs == null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isRunning) 1.0f else 0.65f)
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            .drawBehind {
                if (totalSteps > 1) {
                    val iconCenterX = 24.dp.toPx()
                    val iconCenterY = 16.dp.toPx()
                    val railColor = outlineVariantColor.copy(alpha = 0.22f)
                    val strokeWidth = 0.75.dp.toPx()

                    // Vertical rail from top of row to icon center (all rows except first)
                    if (index > 0) {
                        drawLine(
                            color = railColor,
                            start = Offset(iconCenterX, 0f),
                            end = Offset(iconCenterX, iconCenterY),
                            strokeWidth = strokeWidth
                        )
                    }

                    // Vertical rail from icon center to bottom of row (all rows except last)
                    if (index < totalSteps - 1) {
                        drawLine(
                            color = railColor,
                            start = Offset(iconCenterX, iconCenterY),
                            end = Offset(iconCenterX, size.height),
                            strokeWidth = strokeWidth
                        )
                    }
                }
            }
    ) {
        val chevronRotation by animateFloatAsState(
            targetValue = if (isExpanded) 90f else 0f,
            label = "chevron_rotation"
        )

        // Compact Header Row (>=48dp touch height, compliant contrast)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    onToggleExpand()
                }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Node: unified light 16dp icon
            Box(
                modifier = Modifier.size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                when (step) {
                    is TraceStep.Thought -> Icon(
                        imageVector = TnIcons.Bulb,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is TraceStep.Search -> Icon(
                        imageVector = TnIcons.World,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is TraceStep.Tool -> {
                        val toolIcon = when {
                            step.name.contains("edit", ignoreCase = true) || step.name.contains("write", ignoreCase = true) -> TnIcons.Edit
                            step.name.contains("read", ignoreCase = true) -> TnIcons.FileText
                            else -> TnIcons.Wrench
                        }
                        Icon(
                            imageVector = toolIcon,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (step.success) MaterialTheme.colorScheme.onSurfaceVariant
                                   else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            // Label in secondary text color: "Thought for 6s", "Searched the web for 2s", "Ran {tool} for 1s"
            StepLabel(
                step = step,
                isRunning = isRunning,
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.width(6.dp))

            // Right: rotating chevron
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (isExpanded) "Collapse step" else "Expand step",
                modifier = Modifier
                    .size(14.dp)
                    .rotate(chevronRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (step is TraceStep.Tool && isRunning) {
            ToolCallProgress(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)
            )
        }

        // Expanded Content
        if (isExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp, end = 16.dp, bottom = 8.dp)
            ) {
                when (step) {
                    is TraceStep.Thought -> ExpandedThoughtContent(step = step)
                    is TraceStep.Search -> ExpandedSearchContent(step = step, onOpenSourcesSheet = onOpenSourcesSheet)
                    is TraceStep.Tool -> ExpandedToolRunContent(step = step)
                }
            }
        }
    }
}

@Composable
private fun StepLabel(
    step: TraceStep,
    isRunning: Boolean,
    modifier: Modifier = Modifier
) {
    val reduceMotion = com.bit.ui.motion.LocalBitMotionPolicy.current.reduceMotion
    val infiniteTransition = rememberInfiniteTransition(label = "step_shimmer")
    val animatedShimmer by infiniteTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer_alpha"
    )
    val shimmerAlpha = if (reduceMotion) 1f else animatedShimmer

    val labelText = if (isRunning) {
        when (step) {
            is TraceStep.Thought -> {
                val tokenSuffix = step.tokens?.takeIf { it > 0 }?.let { " · $it tokens" }.orEmpty()
                "Thinking…$tokenSuffix"
            }
            is TraceStep.Search -> {
                val q = step.queries.firstOrNull()
                if (!q.isNullOrBlank()) "Searching for \"$q\"…" else "Searching the web…"
            }
            is TraceStep.Tool -> "Running ${step.name}…"
        }
    } else {
        when (step) {
            is TraceStep.Thought -> {
                val secs = (step.durationMs / 1000L).coerceAtLeast(1L)
                val tokenSuffix = step.tokens?.takeIf { it > 0 }?.let { " · $it tokens" }.orEmpty()
                "Thought for ${secs}s$tokenSuffix"
            }
            is TraceStep.Search -> {
                val count = step.sources.size
                if (count > 0) "Searched the web · $count source${if (count != 1) "s" else ""}"
                else "Searched the web"
            }
            is TraceStep.Tool -> formatToolSummary(step)
        }
    }

    Text(
        text = labelText,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
            alpha = if (isRunning) shimmerAlpha else 0.9f
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

// ── Expanded Content Renderers ──

private fun copyThoughtToClipboard(context: android.content.Context, text: String) {
    try {
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("Thinking", text)
        clipboard.setPrimaryClip(clip)
        android.widget.Toast.makeText(context, "Copied thinking", android.widget.Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpandedThoughtContent(step: TraceStep.Thought) {
    val context = LocalContext.current
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(
                    color = outlineVariant,
                    start = Offset(0f, 0f),
                    end = Offset(0f, size.height),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = {
                    haptics.selection()
                    copyThoughtToClipboard(context, step.text)
                }
            )
            .padding(start = 10.dp, top = 2.dp, bottom = 2.dp, end = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Text(
                    text = step.text.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Default
                )
            }
            IconButton(
                onClick = {
                    haptics.selection()
                    copyThoughtToClipboard(context, step.text)
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Copy,
                    contentDescription = "Copy thinking",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExpandedSearchContent(
    step: TraceStep.Search,
    onOpenSourcesSheet: (List<ResearchSourceItem>) -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Query rows
        step.queries.forEach { q ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Search,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
                Text(
                    text = "\"$q\"",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Horizontal scroll of source cards with staggered fade-in
        if (step.sources.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(
                    count = step.sources.size,
                    key = { idx -> step.sources[idx].url.ifBlank { "src_$idx" } }
                ) { idx ->
                    val source = step.sources[idx]
                    var visible by remember { mutableStateOf(false) }
                    LaunchedEffect(source.url) {
                        kotlinx.coroutines.delay(idx * 40L)
                        visible = true
                    }
                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn(animationSpec = tween(220)) +
                                slideInHorizontally(animationSpec = tween(220)) { it / 3 }
                    ) {
                        SearchSourceCard(source = source)
                    }
                }
            }
        }
    }
}

private fun formatToolSummary(step: TraceStep.Tool): String {
    val secs = (step.durationMs / 1000L).coerceAtLeast(1L)
    return when {
        step.name.contains("search", ignoreCase = true) -> {
            val sources = extractSourcesFromJson(step.output.orEmpty())
            if (sources.isNotEmpty()) "Searched the web · ${sources.size} sources"
            else "Searched the web · ${secs}s"
        }
        step.name.equals("read_file", ignoreCase = true) -> {
            val path = extractArgValue(step.args, "path", "file_path", "Path")
            val name = path.substringAfterLast('/').substringAfterLast('\\')
            if (name.isNotBlank()) "Read $name" else "Read file"
        }
        step.name.equals("write_file", ignoreCase = true) -> {
            val path = extractArgValue(step.args, "path", "file_path", "Path")
            val name = path.substringAfterLast('/').substringAfterLast('\\')
            if (name.isNotBlank()) "Wrote $name" else "Wrote file"
        }
        step.name.equals("edit_file", ignoreCase = true) -> {
            val path = extractArgValue(step.args, "path", "file_path", "Path")
            val name = path.substringAfterLast('/').substringAfterLast('\\')
            if (name.isNotBlank()) "Edited $name" else "Edited file"
        }
        step.name.equals("run_command", ignoreCase = true) || step.name.equals("bash", ignoreCase = true) -> {
            val cmd = extractArgValue(step.args, "command", "cmd", "CommandLine")
            if (cmd.isNotBlank()) "Ran ${cmd.take(28)}" else "Ran command"
        }
        else -> {
            val label = com.bit.agent.harness.event.labelForTool(step.name)
            "Ran $label · ${secs}s"
        }
    }
}

private fun extractArgValue(jsonStr: String, vararg keys: String): String {
    if (jsonStr.isBlank()) return ""
    return try {
        val obj = JSONObject(jsonStr)
        keys.firstNotNullOfOrNull { k -> obj.optString(k, "").takeIf { it.isNotBlank() } } ?: ""
    } catch (_: Exception) {
        keys.firstNotNullOfOrNull { k ->
            val regex = Regex("\"$k\"\\s*:\\s*\"([^\"]+)\"")
            regex.find(jsonStr)?.groupValues?.get(1)
        } ?: ""
    }
}

@Composable
private fun SearchSourceCard(
    source: ResearchSourceItem,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        onClick = {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(source.url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        },
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
            .width(180.dp)
            .padding(vertical = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SourceAvatar(source = source)
                Text(
                    text = source.domain,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = source.title.ifBlank { source.domain },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (source.snippet.isNotBlank()) {
                Text(
                    text = source.snippet,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.sp
                )
            }
        }
    }
}

@Composable
private fun ExpandedToolRunContent(step: TraceStep.Tool) {
    val isSearchTool = step.name.equals("web_search", ignoreCase = true) ||
            step.name.equals("search_web", ignoreCase = true) ||
            step.name.equals("web_fetch", ignoreCase = true)
    val parsedSources = remember(step.output) {
        if (isSearchTool && !step.output.isNullOrBlank()) {
            extractSourcesFromJson(step.output)
        } else emptyList()
    }

    if (isSearchTool && parsedSources.isNotEmpty()) {
        val query = remember(step.args) {
            try { JSONObject(step.args).optString("query") } catch (_: Exception) { "" }
        }
        ExpandedSearchContent(
            step = TraceStep.Search(
                query = query,
                sources = parsedSources,
                startMs = step.startMs,
                endMs = step.endMs
            ),
            onOpenSourcesSheet = {}
        )
        return
    }

    var showDetails by remember { mutableStateOf(false) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Clean summary row
        val summaryLabel = remember(step.name, step.args, step.output) {
            formatToolSummary(step)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (step.success) TnIcons.Wrench else TnIcons.AlertCircle,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (step.success) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                           else MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
                Text(
                    text = summaryLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // "Details ›" toggle for raw JSON (collapsed by default)
            val hasJsonDetails = step.args.isNotBlank() || !step.output.isNullOrBlank()
            if (hasJsonDetails) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            haptics.selection()
                            showDetails = !showDetails
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (showDetails) "Hide" else "Details",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        fontWeight = FontWeight.Medium
                    )
                    Icon(
                        imageVector = if (showDetails) TnIcons.ChevronUp else TnIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(10.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                    )
                }
            }
        }

        // Raw JSON only visible under Details toggle (collapsed by default)
        AnimatedVisibility(
            visible = showDetails,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (step.args.isNotBlank()) {
                    Column {
                        Text(
                            text = "PARAMETERS",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            letterSpacing = 0.5.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        ) {
                            SelectionContainer {
                                Text(
                                    text = step.args.trim(),
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }
                }

                val outputText = step.output?.trim()
                if (!outputText.isNullOrBlank()) {
                    Column {
                        Text(
                            text = "OUTPUT",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            letterSpacing = 0.5.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                            border = BorderStroke(
                                0.5.dp,
                                if (!step.success) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                            )
                        ) {
                            SelectionContainer {
                                Text(
                                    text = outputText,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (!step.success) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(8.dp),
                                    maxLines = 15,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Source Row & Avatar ──

@Composable
private fun ResearchSourceRow(source: ResearchSourceItem) {
    val context = LocalContext.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(source.url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {}
            }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SourceAvatar(source = source)

        Spacer(Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = source.title.ifBlank { source.domain },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (source.snippet.isNotBlank()) {
                Text(
                    text = source.snippet,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (source.isHttps) {
                    Icon(
                        imageVector = TnIcons.Lock,
                        contentDescription = "HTTPS",
                        modifier = Modifier.size(9.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    text = source.domain,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SourceAvatar(source: ResearchSourceItem) {
    val initial = remember(source.domain) {
        source.domain.removePrefix("www.").firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    }
    var loadFailed by remember(source.domain) { mutableStateOf(false) }

    if (source.domain.isNotBlank() && !loadFailed) {
        val faviconUrl = "https://${source.domain}/favicon.ico"
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = faviconUrl,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                onError = { loadFailed = true }
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

// ── Modal Sources Bottom Sheet ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesBottomSheet(
    sources: List<ResearchSourceItem>,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Sources (${sources.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                thickness = 0.8.dp
            )

            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                sources.forEachIndexed { index, source ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(20.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${index + 1}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            ResearchSourceRow(source = source)
                        }
                    }
                }
            }
        }
    }
}
