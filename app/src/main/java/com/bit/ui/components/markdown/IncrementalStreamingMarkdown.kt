package com.bit.ui.components.markdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Immutable snapshot representing parsed markdown content split into frozen prefix blocks
 * and the single live tail block receiving character updates.
 */
@Immutable
data class StreamingSnapshot(
    val stableBlocks: ImmutableList<String> = persistentListOf(),
    val liveBlock: String = "",
    val fullText: String = "",
    val isStreaming: Boolean = true
)

/**
 * Off-main-thread two-buffer streaming renderer state.
 * Freezes completed prefix blocks so only the live tail parses and recomposes (~50 ms cadence).
 */
class StreamingMarkdownRenderState {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _snapshotFlow = MutableStateFlow(StreamingSnapshot())
    val snapshotFlow: StateFlow<StreamingSnapshot> = _snapshotFlow.asStateFlow()

    private val inputFlow = MutableSharedFlow<Pair<String, Boolean>>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var workerJob: Job? = null
    private var cachedStableCount = 0
    private var cachedStableBlocks: ImmutableList<String> = persistentListOf()

    fun start() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            var lastEmittedText = ""
            val throttleMs = 50L

            inputFlow.collect { (rawContent, isStreaming) ->
                if (rawContent == lastEmittedText && isStreaming == _snapshotFlow.value.isStreaming) return@collect
                lastEmittedText = rawContent

                val preprocessed = MarkdownPreprocessor.toRenderableMarkdownTextPreservingStreaming(rawContent)
                val snapshot = parseIntoSnapshot(preprocessed, rawContent, isStreaming)

                _snapshotFlow.value = snapshot

                if (isStreaming) {
                    delay(throttleMs)
                }
            }
        }
    }

    fun offer(content: String, isStreaming: Boolean) {
        inputFlow.tryEmit(Pair(content, isStreaming))
    }

    fun close() {
        scope.cancel()
    }

    private fun parseIntoSnapshot(preprocessed: String, rawText: String, isStreaming: Boolean): StreamingSnapshot {
        val (blocks, unclosedFenceTail) = splitMarkdownBlocks(preprocessed, keepOpenFenceInLiveTail = isStreaming)

        return if (blocks.isEmpty() && unclosedFenceTail.isEmpty()) {
            cachedStableCount = 0
            cachedStableBlocks = persistentListOf()
            StreamingSnapshot(fullText = rawText, isStreaming = isStreaming)
        } else if (!isStreaming) {
            val stable = blocks.toImmutableList()
            cachedStableCount = stable.size
            cachedStableBlocks = stable
            StreamingSnapshot(
                stableBlocks = stable,
                liveBlock = "",
                fullText = rawText,
                isStreaming = false
            )
        } else if (unclosedFenceTail.isNotEmpty()) {
            val stable = blocks.toImmutableList()
            cachedStableCount = stable.size
            cachedStableBlocks = stable
            StreamingSnapshot(
                stableBlocks = stable,
                liveBlock = unclosedFenceTail,
                fullText = rawText,
                isStreaming = true
            )
        } else if (blocks.size == 1) {
            cachedStableCount = 0
            cachedStableBlocks = persistentListOf()
            StreamingSnapshot(
                stableBlocks = persistentListOf(),
                liveBlock = blocks.last(),
                fullText = rawText,
                isStreaming = true
            )
        } else {
            val stablePrefixCount = blocks.size - 1
            val stable = if (stablePrefixCount == cachedStableCount &&
                cachedStableBlocks.isNotEmpty() &&
                cachedStableBlocks.lastOrNull() == blocks[stablePrefixCount - 1]
            ) {
                cachedStableBlocks
            } else {
                blocks.dropLast(1).toImmutableList().also {
                    cachedStableCount = it.size
                    cachedStableBlocks = it
                }
            }
            StreamingSnapshot(
                stableBlocks = stable,
                liveBlock = blocks.last(),
                fullText = rawText,
                isStreaming = true
            )
        }
    }

    private fun splitMarkdownBlocks(
        text: String,
        keepOpenFenceInLiveTail: Boolean = false
    ): Pair<List<String>, String> {
        val lines = text.lines()
        val blocks = mutableListOf<String>()
        val current = StringBuilder()
        var insideCode = false
        var fenceStartOffsetInCurrent = -1

        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                if (!insideCode) {
                    if (current.isNotBlank()) {
                        blocks.add(current.toString())
                        current.clear()
                    }
                    insideCode = true
                    fenceStartOffsetInCurrent = 0
                } else {
                    insideCode = false
                    fenceStartOffsetInCurrent = -1
                }
            }
            if (!insideCode && line.isBlank()) {
                if (current.isNotBlank()) {
                    blocks.add(current.toString())
                    current.clear()
                }
            } else {
                if (current.isNotEmpty()) current.append("\n")
                current.append(line)
            }
        }
        if (current.isNotEmpty()) {
            if (insideCode && keepOpenFenceInLiveTail && fenceStartOffsetInCurrent >= 0) {
                return blocks to current.toString()
            }
            blocks.add(current.toString())
        }
        return blocks to ""
    }
}

/**
 * Two-buffer streaming Markdown Composable with settled Markdown prefix and plain-text live tail.
 */
@Composable
fun IncrementalStreamingMarkdownView(
    state: StreamingMarkdownRenderState,
    modifier: Modifier = Modifier,
    renderLiveTail: (@Composable (String) -> Unit)? = null,
    renderBlock: @Composable (String) -> Unit
) {
    val snapshot by state.snapshotFlow.collectAsStateWithLifecycle()

    LaunchedEffect(state) {
        state.start()
    }

    DisposableEffect(state) {
        onDispose { state.close() }
    }

    // No animation on text streaming itself (BIT v2 Performance & Motion rules)
    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        snapshot.stableBlocks.forEachIndexed { index, block ->
            key(index, block) {
                renderBlock(block)
                Spacer(Modifier.height(8.dp))
            }
        }

        if (snapshot.liveBlock.isNotEmpty()) {
            key("live-tail") {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (renderLiveTail != null) {
                        renderLiveTail(snapshot.liveBlock)
                    } else {
                        renderBlock(snapshot.liveBlock)
                    }
                }
            }
        }
    }
}
