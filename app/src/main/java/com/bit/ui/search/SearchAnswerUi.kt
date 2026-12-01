package com.bit.ui.search

import android.content.ClipData
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.bit.models.messages.MessageVersionInfo
import com.bit.ui.components.ExpressiveDropdownMenu
import com.bit.ui.components.ExpressiveDropdownMenuItem
import com.bit.ui.components.LocalCitationHandler
import com.bit.ui.components.LocalOpenBrowser
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.Spacing
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch

/**
 * Full Web Search Answer Experience implementing BIT UI Spec v3.
 * Renders cleanly from [SearchAnswerUi] with graceful fallback when sources/chart/summary are absent.
 */
@Composable
fun SearchAnswerView(
    answer: SearchAnswerUi,
    onRetry: () -> Unit = {},
    onRephrase: () -> Unit = {},
    onSpeak: () -> Unit = {},
    onStopTts: () -> Unit = {},
    isTtsPlaying: Boolean = false,
    feedbackVote: Int = 0, // -1 down, 0 none, 1 up
    onFeedbackVote: (Int) -> Unit = {},
    versionInfo: MessageVersionInfo? = null,
    onSelectVersion: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val openBrowser = LocalOpenBrowser.current
    val haptics = LocalBitHaptics.current

    var expandedSourceId by remember(answer.id) { mutableStateOf<String?>(null) }
    var showSourcesSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.screen, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        // 1. User question row + right-aligned "Try again" with tertiary icon
        if (answer.questionText.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Text(
                    text = answer.questionText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = Spacing.xxl)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            haptics.selection()
                            onRetry()
                        }
                        .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    Icon(
                        imageVector = TnIcons.Refresh,
                        contentDescription = null,
                        tint = scheme.tertiary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Try again",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Search progress or error states
        when (answer.phase) {
            SearchPhaseState.Searching -> {
                SearchingProgressRow(query = answer.activeQuery)
                SearchSkeletonBlock()
            }

            SearchPhaseState.ReadingSources -> {
                ReadingSourcesProgressRow(
                    sources = answer.sources,
                    currentSite = answer.currentReadingSite
                )
                SearchSkeletonBlock()
            }

            SearchPhaseState.Error -> {
                SearchErrorState(
                    message = answer.errorMessage ?: "No results found for this search.",
                    onRetry = onRetry,
                    onRephrase = onRephrase
                )
            }

            SearchPhaseState.Writing,
            SearchPhaseState.Done -> {
                // 3. Muted Answer Body with bold lead-ins, 1.6 line height, and tappable citations
                if (answer.bodyMarkdown.isNotBlank()) {
                    val citationHandler = remember(answer.sources) {
                        { citationNum: Int ->
                            val target = answer.sources.firstOrNull { it.index == citationNum }
                            if (target != null) {
                                expandedSourceId = target.id
                            } else if (answer.sources.isNotEmpty()) {
                                showSourcesSheet = true
                            }
                        }
                    }
                    SelectionContainer {
                        CompositionLocalProvider(LocalCitationHandler provides citationHandler) {
                            MarkdownText(
                                text = answer.bodyMarkdown,
                                mutedBody = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 4. Collapsible Source Accordions (at most one expanded at a time)
                if (answer.phase == SearchPhaseState.Done && answer.sources.isNotEmpty()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        answer.sources.forEachIndexed { idx, source ->
                            if (idx > 0) {
                                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.6f))
                            }
                            SourceAccordionRow(
                                source = source,
                                expanded = expandedSourceId == source.id,
                                onToggle = {
                                    expandedSourceId = if (expandedSourceId == source.id) null else source.id
                                },
                                onOpenUrl = { openBrowser(source.url) }
                            )
                        }
                    }
                }

                // 5. Optional Canvas Chart Card (hidden when no chartable data exists)
                if (answer.phase == SearchPhaseState.Done && answer.chart != null) {
                    SearchChartCard(data = answer.chart)
                }

                // 6. Optional Summary + Recommendation check-mark list
                if (answer.phase == SearchPhaseState.Done && answer.summary != null) {
                    SearchSummarySection(summary = answer.summary)
                }

                // 7. Action Row + overlapping favicons ("N sources")
                if (answer.phase == SearchPhaseState.Done) {
                    SearchActionRow(
                        copyText = buildString {
                            append(answer.bodyMarkdown)
                            answer.summary?.let { s ->
                                if (s.paragraphMarkdown.isNotBlank()) append("\n\n").append(s.paragraphMarkdown)
                            }
                        }.trim(),
                        sources = answer.sources,
                        feedbackVote = feedbackVote,
                        isTtsPlaying = isTtsPlaying,
                        versionInfo = versionInfo,
                        onRetry = onRetry,
                        onFeedbackVote = onFeedbackVote,
                        onSpeak = onSpeak,
                        onStopTts = onStopTts,
                        onSelectVersion = onSelectVersion,
                        onOpenSourcesSheet = { showSourcesSheet = true }
                    )
                }
            }
        }
    }

    if (showSourcesSheet && answer.sources.isNotEmpty()) {
        SearchSourcesBottomSheet(
            sources = answer.sources,
            onOpenSource = { url ->
                showSourcesSheet = false
                openBrowser(url)
            },
            onDismiss = { showSourcesSheet = false }
        )
    }
}

@Composable
private fun SearchingProgressRow(query: String?) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val chipColor = if (isDark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Icon(
            imageVector = TnIcons.Search,
            contentDescription = null,
            tint = scheme.tertiary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = "Searching the web",
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
        if (!query.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = chipColor,
                border = BorderStroke(0.5.dp, scheme.outlineVariant),
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = query,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Spacing.smMd, vertical = Spacing.xs)
                )
            }
        }
    }
}

@Composable
private fun ReadingSourcesProgressRow(
    sources: ImmutableList<SearchSourceUi>,
    currentSite: String?
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            if (sources.isNotEmpty()) {
                FaviconStack(sources = sources)
                Text(
                    text = "${sources.size} ${if (sources.size == 1) "source" else "sources"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface
                )
            }
            if (!currentSite.isNullOrBlank()) {
                Text(
                    text = "Reading $currentSite…",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SearchSkeletonBlock() {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val alpha = if (reduceMotion) {
        0.7f
    } else {
        val transition = rememberInfiniteTransition(label = "search_skeleton")
        val anim by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        anim
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(alpha),
        verticalArrangement = Arrangement.spacedBy(Spacing.smMd)
    ) {
        listOf(0.92f, 1.0f, 0.78f, 0.56f).forEach { fraction ->
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(14.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(scheme.surfaceContainerHigh)
            )
        }
    }
}

@Composable
private fun SearchErrorState(
    message: String,
    onRetry: () -> Unit,
    onRephrase: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = scheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FilledTonalButton(
                onClick = onRetry,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = Spacing.xxl)
            ) {
                Text("Try again", style = MaterialTheme.typography.labelLarge)
            }
            TextButton(
                onClick = onRephrase,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = Spacing.xxl)
            ) {
                Text("Rephrase", style = MaterialTheme.typography.labelLarge, color = scheme.tertiary)
            }
        }
    }
}

@Composable
private fun SourceAccordionRow(
    source: SearchSourceUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenUrl: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "source_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Spacing.xxl)
                .clickable(onClick = onToggle)
                .padding(vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.smMd)
        ) {
            SourceFaviconCircle(source = source, sizeDp = 24.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.siteName,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (source.title != source.siteName) {
                    Text(
                        text = source.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (expanded) "Collapse source" else "Expand source",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(if (reduceMotion) (if (expanded) 90f else 0f) else chevronRot)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(150)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 36.dp, bottom = Spacing.smMd),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                val snippetText = source.supportingPoint?.takeIf { it.isNotBlank() } ?: source.snippet
                if (snippetText.isNotBlank()) {
                    Text(
                        text = "[${source.index}] $snippetText",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = source.domain,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onOpenUrl,
                        modifier = Modifier.heightIn(min = Spacing.xxl),
                        contentPadding = PaddingValues(horizontal = Spacing.sm)
                    ) {
                        Text("Open", style = MaterialTheme.typography.labelLarge, color = scheme.tertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSummarySection(summary: SearchSummaryBlock) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(
            text = summary.heading,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = scheme.onSurface
        )
        if (summary.paragraphMarkdown.isNotBlank()) {
            MarkdownText(
                text = summary.paragraphMarkdown,
                mutedBody = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (summary.recommendations.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.xs))
            Text(
                text = summary.recommendationsHeading,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface
            )
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                summary.recommendations.forEach { rec ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.smMd)
                    ) {
                        Icon(
                            imageVector = TnIcons.Check,
                            contentDescription = null,
                            tint = scheme.tertiary,
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .size(16.dp)
                        )
                        Text(
                            text = rec,
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchActionRow(
    copyText: String,
    sources: ImmutableList<SearchSourceUi>,
    feedbackVote: Int,
    isTtsPlaying: Boolean,
    versionInfo: MessageVersionInfo?,
    onRetry: () -> Unit,
    onFeedbackVote: (Int) -> Unit,
    onSpeak: () -> Unit,
    onStopTts: () -> Unit,
    onSelectVersion: ((String) -> Unit)?,
    onOpenSourcesSheet: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            modifier = Modifier.weight(1f)
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("answer", copyText)))
                        copied = true
                    }
                },
                modifier = Modifier.size(Spacing.xxl)
            ) {
                Icon(
                    imageVector = if (copied) TnIcons.Check else TnIcons.Copy,
                    contentDescription = "Copy answer",
                    tint = if (copied) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(onClick = onRetry, modifier = Modifier.size(Spacing.xxl)) {
                Icon(
                    imageVector = TnIcons.Refresh,
                    contentDescription = "Regenerate",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { showOverflow = true },
                    modifier = Modifier.size(Spacing.xxl)
                ) {
                    Icon(
                        imageVector = TnIcons.DotsHorizontal,
                        contentDescription = "More actions",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                ExpressiveDropdownMenu(
                    expanded = showOverflow,
                    onDismissRequest = { showOverflow = false }
                ) {
                    ExpressiveDropdownMenuItem(
                        text = { Text(if (isTtsPlaying) "Stop reading" else "Read aloud") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isTtsPlaying) TnIcons.PlayerStop else TnIcons.Volume,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showOverflow = false
                            if (isTtsPlaying) onStopTts() else onSpeak()
                        }
                    )
                    if (versionInfo != null && versionInfo.totalVersions > 1 && onSelectVersion != null) {
                        ExpressiveDropdownMenuItem(
                            text = { Text("Response ${versionInfo.currentVersion}/${versionInfo.totalVersions}") },
                            onClick = {
                                showOverflow = false
                                val nextIdx = (versionInfo.currentVersion) % versionInfo.siblingIds.size
                                versionInfo.siblingIds.getOrNull(nextIdx)?.let(onSelectVersion)
                            }
                        )
                    }
                }
            }
        }

        if (sources.isNotEmpty()) {
            Surface(
                onClick = onOpenSourcesSheet,
                shape = MaterialTheme.shapes.medium,
                color = scheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, scheme.outlineVariant),
                modifier = Modifier.heightIn(min = 36.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = Spacing.smMd, vertical = Spacing.xs + 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    FaviconStack(sources = sources)
                    Text(
                        text = "${sources.size} ${if (sources.size == 1) "source" else "sources"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FaviconStack(sources: ImmutableList<SearchSourceUi>) {
    val visible = remember(sources) { sources.take(3) }
    val widthDp = if (visible.isEmpty()) 0.dp else (20 + (visible.size - 1) * 12).dp
    Box(modifier = Modifier.width(widthDp).height(20.dp)) {
        visible.forEachIndexed { idx, src ->
            SourceFaviconCircle(
                source = src,
                sizeDp = 20.dp,
                modifier = Modifier.offset(x = (idx * 12).dp)
            )
        }
    }
}

@Composable
fun SourceFaviconCircle(
    source: SearchSourceUi,
    sizeDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    var loadFailed by remember(source.faviconUrl) { mutableStateOf(false) }
    val letter = remember(source.siteName, source.domain) {
        (source.siteName.ifBlank { source.domain }.firstOrNull() ?: 'W').uppercaseChar().toString()
    }

    Surface(
        shape = CircleShape,
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.surface),
        modifier = modifier.size(sizeDp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (!loadFailed && !source.faviconUrl.isNullOrBlank()) {
                AsyncImage(
                    model = source.faviconUrl,
                    contentDescription = source.siteName,
                    modifier = Modifier.size(sizeDp * 0.68f),
                    onError = { loadFailed = true }
                )
            } else {
                Text(
                    text = letter,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchSourcesBottomSheet(
    sources: ImmutableList<SearchSourceUi>,
    onOpenSource: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainer,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screen)
                .padding(bottom = Spacing.lg)
        ) {
            Text(
                text = "Sources (${sources.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                modifier = Modifier.padding(vertical = Spacing.sm)
            )
            HorizontalDivider(color = scheme.outlineVariant)
            Spacer(Modifier.height(Spacing.sm))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                sources.forEachIndexed { idx, src ->
                    if (idx > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSource(src.url) }
                            .padding(vertical = Spacing.smMd),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.smMd)
                    ) {
                        SourceFaviconCircle(source = src, sizeDp = 28.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                        ) {
                            Text(
                                text = "${src.index}. ${src.title}",
                                style = MaterialTheme.typography.titleSmall,
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = src.domain,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.tertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (src.snippet.isNotBlank()) {
                                Text(
                                    text = src.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 3,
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

// ── Previews for Web Search States, Themes, Font Scale, and Widths ──

private fun sampleDoneSearchAnswer(): SearchAnswerUi = SearchAnswerUi(
    id = "preview-done",
    questionText = "Compare mobile local LLM runtimes in 2026",
    phase = SearchPhaseState.Done,
    activeQuery = "mobile local LLM runtimes benchmark 2026",
    bodyMarkdown = """
        ## Key findings.
        
        **On-device quantization** now cuts memory use by 55% while preserving reasoning quality [1].
        
        **Metal and Vulkan delegates** reduce prefill latency across Snapdragon and Apple Silicon [2].
    """.trimIndent(),
    sources = persistentListOf(
        SearchSourceUi("s1", 1, "Llama.cpp", "llama.cpp Mobile Quantization Benchmarks", "github.com", "https://github.com/ggerganov/llama.cpp", "Q4_K_M reduces RAM footprint by ~55% with minimal perplexity loss."),
        SearchSourceUi("s2", 2, "MLC LLM", "TVM & Vulkan Mobile Inference Guide", "mlc.ai", "https://mlc.ai/docs", "GPU shaders deliver 2.1x faster prefill throughput on flagship Android SoCs.")
    ),
    chart = SearchChartData(
        id = "chart-1",
        title = "Memory Saved vs FP16",
        categories = persistentListOf("Q4_K_M", "IQ3_XS", "Q8_0"),
        series = persistentListOf(SearchChartSeries("Saved", persistentListOf(72f, 81f, 48f))),
        preferredType = ChartType.HorizontalBar
    ),
    summary = SearchSummaryBlock(
        heading = "Summary",
        paragraphMarkdown = "**Balanced setups** favor 4-bit quantization with GPU offload for smooth chat latency.",
        recommendationsHeading = "Recommendation",
        recommendations = persistentListOf(
            "Use Q4_K_M weights for 8 GB devices",
            "Enable Vulkan delegate when temperature is below threshold"
        )
    )
)

@Preview(name = "Search Searching Light", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewSearchSearchingLight() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchAnswerView(
                answer = SearchAnswerUi(
                    id = "s",
                    questionText = "Latest Kotlin Compose Material 3 adaptive guidance",
                    phase = SearchPhaseState.Searching,
                    activeQuery = "Material 3 adaptive compose 2026"
                )
            )
        }
    }
}

@Preview(name = "Search Done Fallback Light", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
private fun PreviewSearchDoneLight() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchAnswerView(sampleDoneSearchAnswer())
        }
    }
}

@Preview(name = "Search Done Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun PreviewSearchDoneDark() {
    BitTheme(darkTheme = true, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchAnswerView(sampleDoneSearchAnswer())
        }
    }
}

@Preview(name = "Search Dynamic B 200% Scale", widthDp = 360, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewSearchScaled() {
    val coral = BitPresetThemes.first { it.id == "sakura_pink" }.lightScheme
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = coral, fontScaleOverride = 2.0f) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchAnswerView(sampleDoneSearchAnswer())
        }
    }
}

@Preview(name = "Search Missing Data Fallback", widthDp = 360, showBackground = true)
@Composable
private fun PreviewSearchMinimal() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            SearchAnswerView(
                SearchAnswerUi(
                    id = "min",
                    questionText = "Quick explanation",
                    phase = SearchPhaseState.Done,
                    bodyMarkdown = "**Clean answer** without external sources or charts."
                )
            )
        }
    }
}

@Preview(name = "Search Expanded 840dp", widthDp = 840, showBackground = true)
@Composable
private fun PreviewSearchExpanded() {
    BitTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                SearchAnswerView(sampleDoneSearchAnswer(), modifier = Modifier.widthIn(max = 640.dp))
            }
        }
    }
}
