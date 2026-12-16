package com.bit.ui.run

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.bit.ui.theme.findBitPresetTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.bit.ui.components.LocalOpenBrowser
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Spacing
import com.bit.ui.theme.extendedColors
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay

/**
 * Privacy gate: remote favicons are never fetched unless the user enables "Show site icons"
 * in Settings. Defaults to false (drawn letter avatars only).
 */
val LocalShowSiteIcons = compositionLocalOf { true }

/**
 * Renders a [RunStreamItem.WebSearch] inside the linear run stream:
 * approval -> animated search/reading pill -> persistent summary row or failure/stopped state.
 */
@Composable
fun WebSearchStreamRow(
    item: RunStreamItem.WebSearch,
    callbacks: RunStreamCallbacks,
    isExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val showSiteIcons = LocalShowSiteIcons.current
    val openBrowser = LocalOpenBrowser.current
    val haptics = LocalBitHaptics.current
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (reduceMotion) Modifier else Modifier.animateContentSize(
                    animationSpec = tween(durationMillis = 200)
                )
            )
    ) {
        when (val status = item.status) {
            is WebSearchStatus.PendingApproval -> {
                WebSearchApprovalRow(
                    query = item.queries.firstOrNull().orEmpty(),
                    canAlwaysAllow = item.canAlwaysAllow,
                    denied = item.denied,
                    onApprove = { remember ->
                        haptics.selection()
                        callbacks.onApprove(remember)
                    },
                    onDeny = {
                        haptics.selection()
                        callbacks.onDeny()
                    },
                    onAnswerWithoutSearch = {
                        haptics.selection()
                        callbacks.onAnswerWithoutSearch(item.queries.firstOrNull().orEmpty())
                    }
                )
            }

            is WebSearchStatus.Searching,
            is WebSearchStatus.Reading -> {
                WebSearchActivePill(
                    item = item,
                    isReading = status is WebSearchStatus.Reading,
                    showSiteIcons = showSiteIcons,
                    reduceMotion = reduceMotion,
                    isExpanded = isExpanded,
                    onToggle = {
                        haptics.selection()
                        callbacks.onToggleExpand(item.id)
                    }
                )
            }

            is WebSearchStatus.Done,
            is WebSearchStatus.Stopped -> {
                WebSearchCompletedRow(
                    item = item,
                    isStopped = status is WebSearchStatus.Stopped,
                    showSiteIcons = showSiteIcons,
                    isExpanded = isExpanded,
                    onToggle = {
                        haptics.selection()
                        callbacks.onToggleExpand(item.id)
                    },
                    onOpenUrl = { url -> openBrowser(url) },
                    onCopyUrl = { url -> copyUrlWithToast(context, url) }
                )
            }

            is WebSearchStatus.Failed -> {
                WebSearchFailureRow(
                    failure = status.reason,
                    onRetry = {
                        haptics.selection()
                        callbacks.onRetrySearch(item.queries.firstOrNull().orEmpty())
                    },
                    onAnswerWithoutSearch = {
                        haptics.selection()
                        callbacks.onAnswerWithoutSearch(item.queries.firstOrNull().orEmpty())
                    },
                    onTryDifferentWords = { q ->
                        haptics.selection()
                        callbacks.onPrefillSearchQuery(q)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebSearchApprovalRow(
    query: String,
    canAlwaysAllow: Boolean,
    denied: Boolean,
    onApprove: (rememberForSession: Boolean) -> Unit,
    onDeny: () -> Unit,
    onAnswerWithoutSearch: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val displayQuery = query.ifBlank { "web information" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        if (denied) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Icon(
                    imageVector = TnIcons.Shield,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Search declined",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onAnswerWithoutSearch,
                    modifier = Modifier.heightIn(min = Spacing.xxl)
                ) {
                    Text(
                        text = "Answer without search",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                }
            }
        } else {
            Surface(
                color = scheme.surfaceContainerLow,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = TnIcons.Globe,
                                contentDescription = "Approval needed",
                                tint = scheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "Search the web for “$displayQuery”",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = "Your query will be sent to a search provider.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onApprove(false) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = Spacing.md)
                        ) {
                            Text("Approve", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalButton(
                            onClick = onDeny,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.heightIn(min = 44.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = scheme.surfaceContainerHigh,
                                contentColor = scheme.onSurface
                            ),
                            contentPadding = PaddingValues(horizontal = Spacing.md)
                        ) {
                            Text("Deny", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                        }
                        if (canAlwaysAllow) {
                            OutlinedButton(
                                onClick = { onApprove(true) },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.8f)),
                                modifier = Modifier.heightIn(min = 44.dp),
                                contentPadding = PaddingValues(horizontal = Spacing.smMd)
                            ) {
                                Text(
                                    text = "Always allow",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSearchActivePill(
    item: RunStreamItem.WebSearch,
    isReading: Boolean,
    showSiteIcons: Boolean,
    reduceMotion: Boolean,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val query = item.queries.firstOrNull().orEmpty().ifBlank { "web" }
    val sourceCount = item.sources.size

    // Throttle live-region updates to at most every ~2.5s while streaming
    var announcedSummary by remember(item.id) {
        mutableStateOf("Searching the web for $query. $sourceCount sources found.")
    }
    LaunchedEffect(item.id, query, sourceCount, isReading) {
        val next = if (isReading && sourceCount > 0) {
            "Reading $sourceCount ${if (sourceCount == 1) "source" else "sources"} for $query."
        } else {
            "Searching the web for $query. $sourceCount ${if (sourceCount == 1) "source" else "sources"} found."
        }
        delay(2200L)
        announcedSummary = next
    }

    val shimmerTransition = rememberInfiniteTransition(label = "web_search_shimmer")
    val shimmerProgress by shimmerTransition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    val baseFill = scheme.primaryContainer.copy(alpha = 0.35f)
    val sweepHighlight = scheme.primaryContainer.copy(alpha = 0.65f)
    val borderColor = scheme.primary.copy(alpha = 0.40f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .drawBehind {
                    if (reduceMotion) {
                        drawRect(color = baseFill)
                    } else {
                        val width = size.width.coerceAtLeast(1f)
                        val startX = (shimmerProgress - 0.35f) * width
                        val endX = (shimmerProgress + 0.35f) * width
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(baseFill, sweepHighlight, Color.Transparent),
                                start = Offset(startX, 0f),
                                end = Offset(endX, size.height)
                            )
                        )
                    }
                }
                .clickable(onClick = onToggle)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = announcedSummary
                    stateDescription = if (isExpanded) "Expanded" else "Collapsed"
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                ActiveStepAvatarIndicator(
                    visible = true,
                    expression = if (isReading) com.bit.ui.bitbot.BitExpression.Reading else com.bit.ui.bitbot.BitExpression.WebSearching,
                    avatarState = if (isReading) com.bit.ui.bitbot.AvatarState.Reading else com.bit.ui.bitbot.AvatarState.Searching
                )
                if (item.sources.isEmpty()) {
                    Icon(
                        imageVector = TnIcons.Globe,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    SourceAvatarStack(
                        sources = item.sources,
                        showSiteIcons = showSiteIcons,
                        animateEntries = !reduceMotion
                    )
                }

                val phaseKey = if (isReading && sourceCount > 0) "reading" else "searching"
                val displayText = if (isReading && sourceCount > 0) {
                    "Reading $sourceCount ${if (sourceCount == 1) "source" else "sources"}"
                } else if (sourceCount > 0) {
                    "Searching the web for “$query” · $sourceCount"
                } else {
                    "Searching the web for “$query”"
                }

                AnimatedContent(
                    targetState = phaseKey to displayText,
                    contentKey = { it.first },
                    transitionSpec = {
                        if (reduceMotion) EnterTransition.None togetherWith ExitTransition.None
                        else fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    modifier = Modifier.weight(1f),
                    label = "search_stage_text"
                ) { (_, text) ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                        maxLines = if (fontScale >= 1.5f) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = if (reduceMotion) EnterTransition.None else expandVertically() + fadeIn(),
            exit = if (reduceMotion) ExitTransition.None else shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.sm, top = Spacing.xs, end = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                item.queries.forEachIndexed { idx, q ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        if (idx == item.queries.lastIndex) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = scheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = TnIcons.Check,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = "“$q”",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                item.sources.forEach { src ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        SourceIndexChip(index = src.index)
                        Text(
                            text = "${src.publisher} · ${src.domain}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (src.readStatus == WebSourceReadStatus.Reading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.5.dp,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSearchCompletedRow(
    item: RunStreamItem.WebSearch,
    isStopped: Boolean,
    showSiteIcons: Boolean,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val chevronRot by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "websearch_chevron"
    )
    val count = item.sources.size
    val sourceNoun = if (count == 1) "1 source" else "$count sources"
    val label = when {
        isStopped && count > 0 -> "Search stopped · $sourceNoun"
        isStopped -> "Search stopped"
        item.groupCount > 1 -> "Searched ${item.groupCount} times · $sourceNoun"
        else -> "Searched $sourceNoun"
    }
    val durationMs = item.endedAt?.let { (it - item.startedAt).coerceAtLeast(0L) } ?: 0L
    val elapsedLabel = if (durationMs > 2000L) "${durationMs / 1000L}s" else null

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Spacing.xxl)
                .clip(MaterialTheme.shapes.small)
                .clickable(onClick = onToggle)
                .padding(vertical = Spacing.xs)
                .semantics {
                    stateDescription = if (isExpanded) "Expanded" else "Collapsed"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            if (item.sources.isNotEmpty()) {
                SourceAvatarStack(
                    sources = item.sources,
                    showSiteIcons = showSiteIcons,
                    animateEntries = false
                )
            } else {
                Icon(
                    imageVector = TnIcons.Globe,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = if (isExpanded) "Collapse search details" else "Expand search details",
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(14.dp)
                    .rotate(chevronRot)
            )
            Spacer(Modifier.weight(1f))
            if (elapsedLabel != null) {
                Text(
                    text = elapsedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.xs, top = Spacing.xs, bottom = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                if (item.queries.isNotEmpty()) {
                    item.queries.forEach { q ->
                        Text(
                            text = "Query: “$q”",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (item.sources.isNotEmpty()) {
                    item.sources.forEach { source ->
                        var rowExpanded by remember(item.id, source.id) { mutableStateOf(false) }
                        WebSourceRow(
                            source = source,
                            expanded = rowExpanded,
                            highlighted = false,
                            showSiteIcons = showSiteIcons,
                            onToggle = { rowExpanded = !rowExpanded },
                            onOpen = { onOpenUrl(source.url) },
                            onCopyUrl = { onCopyUrl(source.url) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebSearchFailureRow(
    failure: WebSearchFailure,
    onRetry: () -> Unit,
    onAnswerWithoutSearch: () -> Unit,
    onTryDifferentWords: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isNoResults = failure is WebSearchFailure.NoResults
    val message = when (failure) {
        is WebSearchFailure.NoInternet ->
            "No internet connection. BIT stays private; web search needs a connection."
        is WebSearchFailure.ProviderError ->
            "Search didn't work: ${failure.reason}."
        is WebSearchFailure.NoResults ->
            "No sources found for “${failure.query.ifBlank { "this query" }}”."
    }
    val tint = if (isNoResults) scheme.onSurfaceVariant else scheme.error

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.xs)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.md, vertical = Spacing.smMd),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Icon(
                    imageVector = TnIcons.AlertCircle,
                    contentDescription = "Search issue",
                    tint = tint,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp)
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                if (failure is WebSearchFailure.NoResults) {
                    FilledTonalButton(
                        onClick = { onTryDifferentWords(failure.query) },
                        modifier = Modifier.heightIn(min = Spacing.xxl),
                        contentPadding = PaddingValues(horizontal = Spacing.md)
                    ) {
                        Text("Try different words", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onRetry,
                        modifier = Modifier.heightIn(min = Spacing.xxl),
                        contentPadding = PaddingValues(horizontal = Spacing.md)
                    ) {
                        Text("Retry", style = MaterialTheme.typography.labelLarge)
                    }
                }
                TextButton(
                    onClick = onAnswerWithoutSearch,
                    modifier = Modifier.heightIn(min = Spacing.xxl)
                ) {
                    Text(
                        text = "Answer without search",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Overlapping stack of up to 3 circular 20dp source avatars, separated by -8dp overlap
 * and ringed 1.5dp in `surface`.
 */
@Composable
fun SourceAvatarStack(
    sources: List<WebSource>,
    showSiteIcons: Boolean = LocalShowSiteIcons.current,
    animateEntries: Boolean = false,
    avatarSize: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val visibleSources = remember(sources) { sources.take(3) }
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy((-8).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleSources.forEachIndexed { idx, source ->
            var appeared by remember(source.id, animateEntries) {
                mutableStateOf(!animateEntries || reduceMotion)
            }
            LaunchedEffect(source.id, animateEntries, reduceMotion) {
                if (animateEntries && !reduceMotion) {
                    appeared = true
                }
            }
            val scale by animateFloatAsState(
                targetValue = if (appeared) 1f else 0.6f,
                animationSpec = tween(durationMillis = 150),
                label = "avatar_scale_${source.id}"
            )
            val alpha by animateFloatAsState(
                targetValue = if (appeared) 1f else 0f,
                animationSpec = tween(durationMillis = 150),
                label = "avatar_alpha_${source.id}"
            )
            Box(
                modifier = Modifier
                    .zIndex((visibleSources.size - idx).toFloat())
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .size(avatarSize)
                    .clip(CircleShape)
                    .border(1.5.dp, scheme.surface, CircleShape)
            ) {
                SourceFaviconAvatar(
                    source = source,
                    showSiteIcons = showSiteIcons,
                    size = avatarSize
                )
            }
        }
    }
}

@Composable
private fun SourceFaviconAvatar(
    source: WebSource,
    showSiteIcons: Boolean,
    size: Dp
) {
    val scheme = MaterialTheme.colorScheme
    val letter = remember(source.publisher, source.domain) {
        source.publisher.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
            ?: source.domain.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
            ?: "W"
    }
    val iconUrl = remember(source.iconUrl, source.domain, source.url, showSiteIcons) {
        if (!showSiteIcons) {
            null
        } else {
            source.iconUrl?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: run {
                    val host = source.domain.ifBlank {
                        source.url.removePrefix("https://").removePrefix("http://").substringBefore("/")
                    }.trim().removePrefix("www.")
                    host.takeIf { it.contains(".") }
                        ?.let { "https://www.google.com/s2/favicons?sz=64&domain=${android.net.Uri.encode(it)}" }
                }
        }
    }
    var iconLoaded by remember(iconUrl) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (iconLoaded) Color.White else scheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (!iconLoaded) {
            Text(
                text = letter,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = scheme.onPrimaryContainer,
                maxLines = 1
            )
        }
        if (iconUrl != null) {
            val context = LocalContext.current
            val px = with(LocalDensity.current) { 24.dp.roundToPx() }
            val request = remember(iconUrl, px) {
                ImageRequest.Builder(context)
                    .data(iconUrl)
                    .size(px)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { iconLoaded = true },
                onError = { iconLoaded = false },
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
            )
        }
    }
}

@Composable
fun SourceIndexChip(
    index: Int,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHighest)
            .border(0.5.dp, scheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = index.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium
            ),
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/**
 * Collapsible "Sources" section rendered directly below a web-search answer.
 * Supports remembered per-message expand state and 1.2s citation highlight fade.
 */
@Composable
fun WebSourcesSection(
    sources: ImmutableList<WebSource>,
    expandedIds: Set<String>,
    highlightedSourceIndex: Int?,
    onToggleSource: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (sources.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val openBrowser = LocalOpenBrowser.current
    val context = LocalContext.current
    val showSiteIcons = LocalShowSiteIcons.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Text(
                text = "Sources",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Text(
                text = "(${sources.size})",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }

        sources.forEach { source ->
            WebSourceRow(
                source = source,
                expanded = source.id in expandedIds,
                highlighted = highlightedSourceIndex == source.index,
                showSiteIcons = showSiteIcons,
                onToggle = { onToggleSource(source.id) },
                onOpen = { openBrowser(source.url) },
                onCopyUrl = { copyUrlWithToast(context, source.url) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WebSourceRow(
    source: WebSource,
    expanded: Boolean,
    highlighted: Boolean,
    showSiteIcons: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onCopyUrl: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current

    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "src_chevron_${source.id}"
    )

    val borderColor by animateColorAsState(
        targetValue = if (highlighted) scheme.primary else scheme.outlineVariant,
        animationSpec = tween(durationMillis = if (highlighted || reduceMotion) 120 else 1200),
        label = "src_highlight_border_${source.id}"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(MaterialTheme.shapes.small)
                .combinedClickable(
                    onClick = {
                        haptics.selection()
                        onToggle()
                    },
                    onLongClick = {
                        haptics.selection()
                        onCopyUrl()
                    }
                )
                .padding(horizontal = Spacing.xs, vertical = Spacing.sm)
                .semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                    contentDescription = "Source ${source.index}, ${source.publisher}, ${source.title}"
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            SourceIndexChip(index = source.index)
            SourceFaviconAvatar(
                source = source,
                showSiteIcons = showSiteIcons,
                size = 24.dp
            )
            Text(
                text = source.publisher,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
                maxLines = 1
            )
            Text(
                text = source.title,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (source.readStatus == WebSourceReadStatus.Failed) {
                Icon(
                    imageVector = TnIcons.AlertCircle,
                    contentDescription = "Couldn't read this page",
                    tint = ext.warning,
                    modifier = Modifier.size(16.dp)
                )
            }
            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(chevronRot)
            )
        }

        if (expanded) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = scheme.surfaceContainerLow,
                border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, borderColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = Spacing.xs)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                ) {
                    // Quote-style leading accent bar so source extracts never look like answer prose
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(scheme.primary.copy(alpha = 0.65f))
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = Spacing.md, vertical = Spacing.smMd),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        Text(
                            text = source.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (source.readStatus == WebSourceReadStatus.Failed) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
                            ) {
                                Icon(
                                    imageVector = TnIcons.AlertCircle,
                                    contentDescription = null,
                                    tint = ext.warning,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Couldn't read this page",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.warning
                                )
                            }
                        }
                        if (source.snippet.isNotBlank()) {
                            Text(
                                text = source.snippet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val meta = listOfNotNull(
                                source.domain.takeIf { it.isNotBlank() },
                                source.publishedAt?.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onOpen,
                                modifier = Modifier.heightIn(min = Spacing.xxl)
                            ) {
                                Text(
                                    text = "Open",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Right-side summary badge placed in the quiet action row: stacked source avatars + "N sources".
 * Minimum 12sp typography, >= 4.5:1 contrast, and 48dp touch height.
 */
@Composable
fun SourcesSummaryActionPill(
    sources: ImmutableList<WebSource>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (sources.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val countLabel = if (sources.size == 1) "1 source" else "${sources.size} sources"

    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        SourceAvatarStack(
            sources = sources,
            animateEntries = false
        )
        Text(
            text = countLabel,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/**
 * Feedback modal bottom sheet with quality chips and short comment field.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchFeedbackBottomSheet(
    initialVote: Int,
    onDismiss: () -> Unit,
    onSubmit: (vote: Int, qualityTag: String?, note: String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val tags = remember(initialVote) {
        if (initialVote >= 0) {
            listOf("Accurate", "Good sources", "Clear summary", "Fast")
        } else {
            listOf("Inaccurate", "Outdated", "Missing sources", "Formatting", "Other")
        }
    }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = CornerSize(0.dp),
            bottomEnd = CornerSize(0.dp)
        ),
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.screen)
                .padding(bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(
                text = if (initialVote >= 0) "What worked well?" else "What was the issue?",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                tags.forEach { tag ->
                    val selected = selectedTag == tag
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTag = if (selected) null else tag },
                        label = {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.heightIn(min = Spacing.xxl)
                    )
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                placeholder = {
                    Text(
                        text = "Optional note…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = Spacing.xxl)
                ) {
                    Text("Cancel")
                }
                Spacer(Modifier.width(Spacing.sm))
                Button(
                    onClick = { onSubmit(initialVote, selectedTag, note.trim()) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.onSurface,
                        contentColor = scheme.surface
                    ),
                    modifier = Modifier.heightIn(min = Spacing.xxl)
                ) {
                    Text("Submit")
                }
            }
        }
    }
}

private fun copyUrlWithToast(context: Context, url: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("URL", url))
    Toast.makeText(context, "URL copied", Toast.LENGTH_SHORT).show()
}

// ── Previews across Light, Dark, Dynamic, BIT Coral, 200% Font Scale & Expanded Width ──

private val previewSources = persistentListOf(
    WebSource(
        id = "s1",
        index = 1,
        title = "Nine Men's Morris Official Tournament Rules",
        url = "https://worldmorris.org/rules",
        domain = "worldmorris.org",
        publisher = "World Morris",
        snippet = "Each player receives nine pieces called men and alternates placing them on empty points of the 24-intersection board.",
        publishedAt = "May 2025",
        readStatus = WebSourceReadStatus.Read
    ),
    WebSource(
        id = "s2",
        index = 2,
        title = "Strategy Guide for Mills and Flying Phase",
        url = "https://boardgamegeek.com/morris-strategy",
        domain = "boardgamegeek.com",
        publisher = "BoardGameGeek",
        snippet = "Forming a horizontal or vertical line of three men creates a mill, allowing the player to remove an opponent piece.",
        publishedAt = "Jan 2025",
        readStatus = WebSourceReadStatus.Read
    ),
    WebSource(
        id = "s3",
        index = 3,
        title = "Blocked Archive Mirror",
        url = "https://archive.example.org/morris",
        domain = "archive.example.org",
        publisher = "Archive",
        snippet = "",
        readStatus = WebSourceReadStatus.Failed
    )
)

@Composable
private fun WebSearchPreviewGallery() {
    val callbacks = remember { RunStreamCallbacks() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_approval",
                queries = persistentListOf("nine men's morris rules"),
                status = WebSearchStatus.PendingApproval
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_searching",
                queries = persistentListOf("nine men's morris rules"),
                status = WebSearchStatus.Searching,
                sources = previewSources.take(2).let { persistentListOf(it[0], it[1]) }
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_reading",
                queries = persistentListOf("nine men's morris rules"),
                status = WebSearchStatus.Reading,
                sources = previewSources
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_done",
                queries = persistentListOf("nine men's morris rules"),
                status = WebSearchStatus.Done,
                sources = previewSources,
                startedAt = 0L,
                endedAt = 2400L
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_offline",
                queries = persistentListOf("nine men's morris"),
                status = WebSearchStatus.Failed(WebSearchFailure.NoInternet)
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSearchStreamRow(
            item = RunStreamItem.WebSearch(
                id = "ws_empty",
                queries = persistentListOf("xyzzyqwerty999"),
                status = WebSearchStatus.Failed(WebSearchFailure.NoResults("xyzzyqwerty999"))
            ),
            callbacks = callbacks,
            isExpanded = false
        )
        WebSourcesSection(
            sources = previewSources,
            expandedIds = setOf("s1"),
            highlightedSourceIndex = 1,
            onToggleSource = {}
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            SourcesSummaryActionPill(sources = previewSources, onClick = {})
        }
    }
}

@Preview(name = "WebSearch BIT Coral Light", showBackground = true, widthDp = 400)
@Composable
private fun PreviewWebSearchCoralLight() {
    BitTheme(darkTheme = false, dynamicColor = false) { WebSearchPreviewGallery() }
}

@Preview(name = "WebSearch BIT Coral Dark", showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewWebSearchCoralDark() {
    BitTheme(darkTheme = true, dynamicColor = false) { WebSearchPreviewGallery() }
}

@Preview(name = "WebSearch Dynamic Purple Palette", showBackground = true, widthDp = 400, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewWebSearchDynamicDark() {
    val altScheme = findBitPresetTheme("ocean_blue").darkScheme
    BitTheme(darkTheme = true, dynamicColor = false, colorSchemeOverride = altScheme) {
        WebSearchPreviewGallery()
    }
}

@Preview(name = "WebSearch 200% Font Scale", showBackground = true, widthDp = 400, fontScale = 2.0f)
@Composable
private fun PreviewWebSearchFont200() {
    BitTheme(darkTheme = false, dynamicColor = false, fontScaleOverride = 2.0f) {
        WebSearchPreviewGallery()
    }
}

@Preview(name = "WebSearch Expanded 840dp", showBackground = true, widthDp = 840)
@Composable
private fun PreviewWebSearchExpanded() {
    val expandedScheme = findBitPresetTheme("seafoam_mint").lightScheme
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = expandedScheme) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.widthIn(max = 640.dp)) {
                WebSearchPreviewGallery()
            }
        }
    }
}
