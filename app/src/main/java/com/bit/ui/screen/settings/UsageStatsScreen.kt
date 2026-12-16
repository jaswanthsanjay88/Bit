package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.ui.components.AppleSegmentedPill
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class StatsSort(val label: String) {
    TOKENS("Tokens"),
    PRICE("Price"),
    REQUESTS("Requests")
}

@Composable
fun UsageStatsScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalBitHaptics.current
    val backdropBg = scheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backdropBg)
        drawContent()
    }
    val scrollState = rememberScrollState()
    val collapseDistancePx = with(LocalDensity.current) { 52.dp.toPx().coerceAtLeast(1f) }
    val collapseProgress by remember(scrollState, collapseDistancePx) {
        derivedStateOf { (scrollState.value / collapseDistancePx).coerceIn(0f, 1f) }
    }
    val collapsedTitleAlpha = ((collapseProgress - 0.35f) / 0.45f).coerceIn(0f, 1f)
    var refreshTick by remember { mutableIntStateOf(0) }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background),
        containerColor = scheme.background,
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = "Usage and statistics",
                titleAlpha = collapsedTitleAlpha,
                onBack = {
                    haptics.selection()
                    onBack()
                },
                backdrop = backdrop,
                backgroundColor = scheme.background,
                actions = {
                    com.bit.ui.components.FloatingGlassCircleButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "Refresh usage",
                        backdrop = backdrop,
                        onClick = { refreshTick++ }
                    )
                }
            )
        }
    ) { padding ->
        CompositionLocalProvider(com.bit.ui.components.LocalBackdrop provides null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .layerBackdrop(backdrop)
            ) {
                UsageStatsContent(
                    refreshTick = refreshTick,
                    onRefresh = { refreshTick++ },
                    scrollState = scrollState,
                    collapseProgress = collapseProgress,
                    showLargeTitle = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
internal fun UsageStatsContent(
    refreshTick: Int = 0,
    onRefresh: (() -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    collapseProgress: Float = 0f,
    showLargeTitle: Boolean = false,
    modifier: Modifier = Modifier
) {
    var range by rememberSaveable { mutableStateOf(StatsRange.WEEK) }
    var sort by rememberSaveable { mutableStateOf(StatsSort.TOKENS) }
    var definitions by rememberSaveable { mutableStateOf(false) }

    var records by remember { mutableStateOf<List<UsageMessageRecord>>(emptyList()) }
    var installedMeta by remember { mutableStateOf<Map<String, InstalledModelMeta>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(refreshTick) {
        isLoading = records.isEmpty()
        val (loadedRecords, loadedModels) = withContext(Dispatchers.IO) {
            loadUsageRecordsAndModels()
        }
        records = loadedRecords
        installedMeta = loadedModels
        isLoading = false
    }

    val snapshot = remember(records, installedMeta, range) {
        aggregateUsageRecords(
            records = records,
            window = range.window(),
            installedModels = installedMeta
        )
    }

    val bundle = snapshot.bundle
    val code = snapshot.code
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current

    val totalCost = remember(snapshot.byModel) {
        snapshot.byModel.sumOf { it.estimatedCostUsd }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (showLargeTitle) {
                com.bit.ui.components.LargePageTitle(
                    title = "Usage and statistics",
                    collapseProgress = collapseProgress
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppleSegmentedPill(
                    options = StatsRange.entries.map { it to it.label },
                    selected = range,
                    onSelect = {
                        haptics.selection()
                        range = it
                    },
                    modifier = Modifier.weight(1f)
                )
                if (onRefresh != null) {
                    IconButton(onClick = {
                        haptics.selection()
                        onRefresh()
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh usage",
                            tint = scheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isLoading) {
                SettingsSectionCard {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = scheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Total activity · ${range.label}",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = scheme.primary.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = "$${"%.2f".format(totalCost)}",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFeatureSettings = "tnum",
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = scheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = formatTokenCount(bundle.total),
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = scheme.onSurface
                        )
                        Text(
                            text = "${bundle.requests} ${if (bundle.requests == 1L) "response" else "responses"} across ${bundle.sessionCount} ${if (bundle.sessionCount == 1) "chat" else "chats"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )

                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.35f)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AppleStatMetric(
                                label = "Estimated cost",
                                value = "$${"%.2f".format(totalCost)}",
                                modifier = Modifier.weight(1f)
                            )
                            AppleStatMetric(
                                label = "Cache hit rate",
                                value = if (bundle.input > 0) "${"%.1f".format(bundle.cached.toDouble() / bundle.input * 100)}%" else "—",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                SettingsSectionCard(header = "Token breakdown") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AppleStatMetric("Fresh input", formatTokenCount(bundle.freshInput), Modifier.weight(1f))
                        AppleStatMetric("Output", formatTokenCount(bundle.output), Modifier.weight(1f))
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp),
                        thickness = 0.5.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.35f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AppleStatMetric("Cached reads", formatTokenCount(bundle.cached), Modifier.weight(1f))
                        AppleStatMetric("Total input", formatTokenCount(bundle.input), Modifier.weight(1f))
                    }
                }

                SettingsSectionCard(
                    header = "AI code changes",
                    footer = if (code.edits == 0L) {
                        "No code modifications recorded in this timeframe."
                    } else {
                        val net = code.added - code.removed
                        "${code.edits} file ${if (code.edits == 1L) "edit" else "edits"} · net ${if (net >= 0) "+$net" else "$net"} lines"
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ext.positiveContainer.copy(alpha = 0.72f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "+${code.added}",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFeatureSettings = "tnum",
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = ext.positive
                                    )
                                    Text(
                                        text = "Lines added",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.onPositiveContainer
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = scheme.errorContainer.copy(alpha = 0.55f),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "−${code.removed}",
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontFeatureSettings = "tnum",
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = scheme.error
                                    )
                                    Text(
                                        text = "Lines removed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        val totalLines = code.added + code.removed
                        if (totalLines > 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (code.added > 0) {
                                    Box(
                                        Modifier
                                            .weight(code.added.toFloat() / totalLines)
                                            .fillMaxHeight()
                                            .background(ext.positive)
                                    )
                                }
                                if (code.removed > 0) {
                                    Box(
                                        Modifier
                                            .weight(code.removed.toFloat() / totalLines)
                                            .fillMaxHeight()
                                            .background(scheme.error)
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Activity by model",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                            fontWeight = FontWeight.Medium
                        )
                    }

                    AppleSegmentedPill(
                        options = StatsSort.entries.map { it to it.label },
                        selected = sort,
                        onSelect = {
                            haptics.selection()
                            sort = it
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    SettingsSectionCard {
                        val sorted = when (sort) {
                            StatsSort.TOKENS -> snapshot.byModel.sortedByDescending { it.totalTokens }
                            StatsSort.PRICE -> snapshot.byModel.sortedByDescending { it.estimatedCostUsd }
                            StatsSort.REQUESTS -> snapshot.byModel.sortedByDescending { it.requests }
                        }

                        if (sorted.isEmpty()) {
                            Text(
                                text = "No model activity recorded in this period.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            val maxTokens = sorted.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
                            sorted.forEachIndexed { index, model ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 68.dp),
                                        thickness = 0.5.dp,
                                        color = scheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ModelAvatarTile(
                                        name = model.model,
                                        id = model.rawModelId.ifBlank { model.model },
                                        size = 40.dp
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = model.model,
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                                            )
                                            Text(
                                                text = if (model.isFreeOrLocal) "$0.00" else "≈ $${"%.2f".format(model.estimatedCostUsd)}",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontFeatureSettings = "tnum",
                                                    fontWeight = FontWeight.Medium
                                                ),
                                                color = if (model.isFreeOrLocal) ext.positive else scheme.onSurface
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${model.providerName} · ${model.requests} ${if (model.requests == 1L) "reply" else "replies"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                                            )
                                            Text(
                                                text = "${formatTokenCount(model.totalTokens)} tok",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                color = scheme.onSurfaceVariant
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { (model.totalTokens.toFloat() / maxTokens).coerceIn(0f, 1f) },
                                            strokeCap = StrokeCap.Round,
                                            color = scheme.primary.copy(alpha = 0.85f),
                                            trackColor = scheme.surfaceContainerHighest,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 2.dp)
                                                .height(3.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSectionCard(header = "Cost estimation formula") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.selection()
                                definitions = !definitions
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "How tokens and cost are calculated",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface
                        )
                        Icon(
                            imageVector = if (definitions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(visible = definitions) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = scheme.outlineVariant.copy(alpha = 0.35f)
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Cost = ((in - cached - write) * inputRate + cached * cacheReadRate + write * cacheWriteRate + out * outputRate) / 1,000,000",
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurface,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Text(
                                text = "• Cache reads apply provider discount multipliers (typically 0.1x on Anthropic/OpenAI, 0.25x on Gemini, and 50% off during DeepSeek UTC off-peak windows).",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = "• On-device GGUF models and BIT Free Cloud models are billed at $0.00.",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = "• Code changes count added and removed lines from file write, edit, and diff patch tool calls (excluding notes and memory updates).",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleStatMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
