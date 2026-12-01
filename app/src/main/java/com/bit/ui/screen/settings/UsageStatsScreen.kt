package com.bit.ui.screen.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.data.VaultManager
import com.bit.models.messages.Role
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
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
                        onClick = {
                            refreshTick++
                        }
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

    val modelsWithPrice = remember(snapshot.byModel) {
        snapshot.byModel.map { row ->
            row to ModelPrices.estimatePrice(
                model = row.model,
                inputTokens = row.inputTokens,
                outputTokens = row.outputTokens,
                cachedTokens = row.cachedTokens,
                isFreeOrLocal = row.isFreeOrLocal
            )
        }
    }
    val totalCost = modelsWithPrice.sumOf { it.second }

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (showLargeTitle) {
                com.bit.ui.components.LargePageTitle(
                    title = "Usage and statistics",
                    collapseProgress = collapseProgress
                )
            }
            // Range selector + optional refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    StatsRange.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = range == option,
                            onClick = {
                                haptics.selection()
                                range = option
                            },
                            icon = {},
                            shape = SegmentedButtonDefaults.itemShape(index, StatsRange.entries.size)
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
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
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    }
                }
            } else {
                // Hero Activity Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Model activity · ${range.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Text(
                            text = formatTokenCount(bundle.total),
                            style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer
                        )
                        Text(
                            text = "${bundle.requests} ${if (bundle.requests == 1L) "response" else "responses"} across ${bundle.sessionCount} ${if (bundle.sessionCount == 1) "chat" else "chats"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        HorizontalDivider(color = scheme.onPrimaryContainer.copy(alpha = 0.18f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            UsageMetric(
                                label = "Estimated cost",
                                value = "$${"%.2f".format(totalCost)}",
                                modifier = Modifier.weight(1f),
                                textColor = scheme.onPrimaryContainer
                            )
                            UsageMetric(
                                label = "Cache hit rate",
                                value = if (bundle.input > 0) "${"%.1f".format(bundle.cached.toDouble() / bundle.input * 100)}%" else "—",
                                modifier = Modifier.weight(1f),
                                textColor = scheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // AI Code Changes Card
                UsageCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.Code, contentDescription = null, tint = scheme.primary)
                        Column {
                            Text(
                                text = "AI code changes",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${range.label} · ${code.edits} file ${if (code.edits == 1L) "edit" else "edits"} tracked",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(
                            Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = ext.positiveContainer
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "+${code.added}",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ext.positive
                                )
                                Text(
                                    text = "Lines added",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.onPositiveContainer
                                )
                            }
                        }
                        Surface(
                            Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = scheme.errorContainer.copy(alpha = 0.65f)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "−${code.removed}",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.error
                                )
                                Text(
                                    text = "Lines removed",
                                    style = MaterialTheme.typography.labelMedium,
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
                                .height(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (code.added > 0) {
                                Box(
                                    Modifier
                                        .weight(code.added.toFloat() / totalLines)
                                        .fillMaxHeight()
                                        .background(ext.positive, RoundedCornerShape(3.dp))
                                )
                            }
                            if (code.removed > 0) {
                                Box(
                                    Modifier
                                        .weight(code.removed.toFloat() / totalLines)
                                        .fillMaxHeight()
                                        .background(scheme.error, RoundedCornerShape(3.dp))
                                )
                            }
                        }
                    }
                    val net = code.added - code.removed
                    Text(
                        text = if (code.edits == 0L) {
                            "No code modifications recorded in this timeframe."
                        } else {
                            "Net change: ${if (net >= 0) "+$net" else "$net"} lines"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }

                // Token Breakdown Card
                UsageCard {
                    Text(
                        text = "Token breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        UsageMetric("Fresh input", formatTokenCount(bundle.freshInput), Modifier.weight(1f))
                        UsageMetric("Output", formatTokenCount(bundle.output), Modifier.weight(1f))
                    }
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        UsageMetric("Cached reads", formatTokenCount(bundle.cached), Modifier.weight(1f))
                        UsageMetric("Total input", formatTokenCount(bundle.input), Modifier.weight(1f))
                    }
                }

                // By Model Breakdown Card
                UsageCard {
                    Text(
                        text = "Activity by model",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        StatsSort.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = sort == option,
                                onClick = {
                                    haptics.selection()
                                    sort = option
                                },
                                icon = {},
                                shape = SegmentedButtonDefaults.itemShape(index, StatsSort.entries.size)
                            ) {
                                Text(option.label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    val sorted = when (sort) {
                        StatsSort.TOKENS -> modelsWithPrice.sortedByDescending { it.first.totalTokens }
                        StatsSort.PRICE -> modelsWithPrice.sortedByDescending { it.second }
                        StatsSort.REQUESTS -> modelsWithPrice.sortedByDescending { it.first.requests }
                    }

                    if (sorted.isEmpty()) {
                        Text(
                            text = "No model activity recorded in this period.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }

                    val maxTokens = sorted.maxOfOrNull { it.first.totalTokens }?.coerceAtLeast(1L) ?: 1L
                    sorted.forEachIndexed { index, (model, price) ->
                        if (index > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ModelAvatarTile(
                                name = model.model,
                                id = model.rawModelId.ifBlank { model.model },
                                size = 40.dp
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = model.model,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${model.providerName} · ${model.requests} ${if (model.requests == 1L) "response" else "responses"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${formatTokenCount(model.totalTokens)} tokens",
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                                    )
                                    Text(
                                        text = if (model.isFreeOrLocal) "$0.00 (Free)" else "≈ $${"%.2f".format(price)}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                        color = if (model.isFreeOrLocal) ext.positive else scheme.onSurface
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (model.totalTokens.toFloat() / maxTokens).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                )
                            }
                        }
                    }
                }

                // How usage is counted Card
                UsageCard {
                    TextButton(
                        onClick = { definitions = !definitions },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = "How usage is counted",
                            modifier = Modifier.weight(1f),
                            color = scheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = if (definitions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null
                        )
                    }
                    if (definitions) {
                        Text(
                            text = "• Token metrics read prompt, output, reasoning, and cached token counts recorded per assistant response.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = "• AI code changes count lines added and removed across file write, edit, and patch tool calls (excluding todo/memory writes).",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = "• On-device local models and BIT Free Cloud models are counted at $0.00; paid BYOK models use standard per-1M rates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UsageCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun UsageMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = textColor.copy(alpha = 0.72f))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = textColor
        )
    }
}

private suspend fun loadUsageRecordsAndModels(): Pair<List<UsageMessageRecord>, Map<String, InstalledModelMeta>> {
    val chatRepo = VaultManager.chatRepo ?: return emptyList<UsageMessageRecord>() to emptyMap()
    val installedModelsMap = runCatching {
        VaultManager.modelRepo?.getAllOnce().orEmpty().associate { model ->
            model.id to InstalledModelMeta(name = model.modelName, providerType = model.providerType)
        }
    }.getOrDefault(emptyMap())

    val allChats = runCatching { chatRepo.getAllChats() }.getOrDefault(emptyList())
    val records = ArrayList<UsageMessageRecord>(allChats.size * 4)

    for (chat in allChats) {
        val msgs = runCatching { chatRepo.getMessagesForChat(chat.chatId) }.getOrDefault(emptyList())
        for (m in msgs) {
            if (m.role != Role.Assistant) continue
            val dm = m.decodingMetrics
            var added = 0L
            var removed = 0L
            var edits = 0L
            m.toolChainSteps?.forEach { step ->
                val delta = extractCodeLineDelta(step.toolName, step.args)
                added += delta.added
                removed += delta.removed
                edits += delta.edits
            }
            records.add(
                UsageMessageRecord(
                    chatId = chat.chatId,
                    timestamp = m.timestamp,
                    modelId = m.modelId,
                    tokensEvaluated = (dm?.tokensEvaluated ?: 0).toLong(),
                    tokensPredicted = (dm?.tokensPredicted ?: 0).toLong(),
                    reasoningTokens = (dm?.reasoningTokens ?: 0).toLong(),
                    totalTokens = (dm?.totalTokens ?: 0).toLong(),
                    cachedTokens = (dm?.cachedTokens ?: 0).toLong(),
                    codeDelta = CodeActivityTotals(added = added, removed = removed, edits = edits)
                )
            )
        }
    }

    return records to installedModelsMap
}
