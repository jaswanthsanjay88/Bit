package com.bit.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.data.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class StatsSort(val label: String) { TOKENS("Tokens"), PRICE("Price"), REQUESTS("Requests") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageStatsScreen(onBack: () -> Unit) {
    var range by rememberSaveable { mutableStateOf(StatsRange.WEEK) }
    var sort by rememberSaveable { mutableStateOf(StatsSort.TOKENS) }
    var definitions by rememberSaveable { mutableStateOf(false) }

    val snapshot by produceState(initialValue = StatsSnapshot(), range) {
        val window = range.window()
        value = withContext(Dispatchers.IO) {
            loadUsageSnapshot(window.since, window.until)
        }
    }

    val bundle = snapshot.bundle
    val code = snapshot.code
    val scheme = MaterialTheme.colorScheme
    val green = Color(0xFF22C55E)

    val modelsWithPrice = remember(snapshot.byModel) {
        snapshot.byModel.map { row ->
            row to ModelPrices.estimatePrice(row.model, row.inputTokens, row.outputTokens, row.cachedTokens)
        }
    }
    val totalCost = modelsWithPrice.sumOf { it.second }

    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Usage & Token Stats", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Model activity, costs and AI code changes", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Range selector
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                StatsRange.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = range == option,
                        onClick = { range = option },
                        icon = {},
                        shape = SegmentedButtonDefaults.itemShape(index, StatsRange.entries.size)
                    ) {
                        Text(option.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Hero Activity Card
            Card(
                colors = CardDefaults.cardColors(containerColor = scheme.primaryContainer),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Model Activity", style = MaterialTheme.typography.labelMedium, color = scheme.onPrimaryContainer)
                    Text(
                        text = formatTokenCount(bundle.total),
                        style = MaterialTheme.typography.displayMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimaryContainer
                    )
                    Text(
                        text = "${bundle.requests} ${if (bundle.requests == 1L) "request" else "requests"} across ${bundle.sessionCount} ${if (bundle.sessionCount == 1) "chat" else "chats"}",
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.Code, contentDescription = null, tint = scheme.primary)
                    Column {
                        Text("AI Code Changes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("${range.label} · ${code.edits} file edits tracked", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = green.copy(alpha = 0.12f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("+${code.added}", style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, color = green)
                            Text("Lines added", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Surface(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), color = scheme.errorContainer.copy(alpha = 0.45f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("−${code.removed}", style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, color = scheme.error)
                            Text("Lines removed", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                val totalLines = code.added + code.removed
                if (totalLines > 0) {
                    Row(Modifier.fillMaxWidth().height(6.dp)) {
                        if (code.added > 0) Box(Modifier.weight(code.added.toFloat() / totalLines).fillMaxHeight().background(green, RoundedCornerShape(3.dp)))
                        if (code.removed > 0) Box(Modifier.weight(code.removed.toFloat() / totalLines).fillMaxHeight().background(scheme.error, RoundedCornerShape(3.dp)))
                    }
                }
                val net = code.added - code.removed
                Text("Net change: ${if (net >= 0) "+$net" else "$net"} lines", style = MaterialTheme.typography.bodyMedium)
                if (code.edits == 0L) {
                    Text("No code modifications recorded in this timeframe.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }

            // Token Breakdown Card
            UsageCard {
                Text("Token Breakdown", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    UsageMetric("Fresh input", formatTokenCount(bundle.freshInput), Modifier.weight(1f))
                    UsageMetric("Output", formatTokenCount(bundle.output), Modifier.weight(1f))
                }
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    UsageMetric("Cache reads", formatTokenCount(bundle.cached), Modifier.weight(1f))
                    UsageMetric("Cache writes", formatTokenCount(bundle.cacheWrite), Modifier.weight(1f))
                }
            }

            // By Model Breakdown Card
            UsageCard {
                Text("Activity by Model", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    StatsSort.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = sort == option,
                            onClick = { sort = option },
                            icon = {},
                            shape = SegmentedButtonDefaults.itemShape(index, StatsSort.entries.size)
                        ) { Text(option.label) }
                    }
                }

                val sorted = when (sort) {
                    StatsSort.TOKENS -> modelsWithPrice.sortedByDescending { it.first.totalTokens }
                    StatsSort.PRICE -> modelsWithPrice.sortedByDescending { it.second }
                    StatsSort.REQUESTS -> modelsWithPrice.sortedByDescending { it.first.requests }
                }

                if (sorted.isEmpty()) {
                    Text("No dated model activity in this period", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }

                val maxTokens = sorted.maxOfOrNull { it.first.totalTokens }?.coerceAtLeast(1L) ?: 1L
                sorted.forEachIndexed { index, (model, price) ->
                    if (index > 0) HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(model.model, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${model.providerName} · ${model.requests} requests", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatTokenCount(model.totalTokens) + " tokens", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                            Text("≈ $${"%.2f".format(price)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        }
                        LinearProgressIndicator(
                            progress = { (model.totalTokens.toFloat() / maxTokens).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp)
                        )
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
                    Text("How usage is counted", Modifier.weight(1f), color = scheme.onSurface, fontWeight = FontWeight.Medium)
                    Icon(if (definitions) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
                }
                if (definitions) {
                    Text("• AI code changes count applied source and file edits tracked by ShadowGit.", style = MaterialTheme.typography.bodySmall)
                    Text("• Token metrics are recorded from native GGUF and BYOK API response decoding metrics.", style = MaterialTheme.typography.bodySmall)
                    Text("• Prices are estimated using standard list prices per million tokens.", style = MaterialTheme.typography.bodySmall)
                    Text("• Local on-device models are estimated at $0.00 cost.", style = MaterialTheme.typography.bodySmall)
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
        Text(label, style = MaterialTheme.typography.labelMedium, color = textColor.copy(alpha = 0.7f))
        Text(value, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = textColor)
    }
}

private suspend fun loadUsageSnapshot(since: Long, until: Long): StatsSnapshot {
    val repo = VaultManager.chatRepo ?: return StatsSnapshot()
    val allChats = repo.getAllChats()
    var totalInput = 0L
    var totalOutput = 0L
    var totalCached = 0L
    var totalRequests = 0L
    var totalAdded = 0L
    var totalRemoved = 0L
    var totalEdits = 0L
    val sessionIdsInWindow = mutableSetOf<String>()
    val modelMap = mutableMapOf<Pair<String, String>, MutableList<com.bit.models.messages.Messages>>()

    for (chat in allChats) {
        val msgs = repo.getMessagesForChat(chat.chatId)
        for (m in msgs) {
            val ts = m.timestamp
            if (ts in since..until) {
                sessionIdsInWindow.add(chat.chatId)
                if (m.role == com.bit.models.messages.Role.Assistant) {
                    totalRequests++
                    val dm = m.decodingMetrics
                    val inTok = (dm?.tokensEvaluated ?: 0).toLong()
                    val outTok = (dm?.tokensPredicted ?: 0).toLong()
                    val cTok = (dm?.cachedTokens ?: 0).toLong()
                    totalInput += inTok
                    totalOutput += outTok
                    totalCached += cTok

                    val prov = m.modelId?.substringBefore(":") ?: "Default"
                    val mdl = m.modelId?.substringAfter(":") ?: (m.modelId ?: "General")
                    modelMap.getOrPut(prov to mdl) { mutableListOf() }.add(m)

                    // Estimate code diffs from toolChainSteps
                    m.toolChainSteps?.forEach { step ->
                        if (step.toolName.contains("write", ignoreCase = true) || step.toolName.contains("edit", ignoreCase = true)) {
                            totalEdits++
                            val lineCount = step.args.lines().size.toLong()
                            totalAdded += lineCount
                        }
                    }
                }
            }
        }
    }

    val modelRows = modelMap.map { (key, mList) ->
        val inT = mList.sumOf { (it.decodingMetrics?.tokensEvaluated ?: 0).toLong() }
        val outT = mList.sumOf { (it.decodingMetrics?.tokensPredicted ?: 0).toLong() }
        val cT = mList.sumOf { (it.decodingMetrics?.cachedTokens ?: 0).toLong() }
        ModelUsageRow(
            providerName = key.first,
            model = key.second,
            inputTokens = inT,
            outputTokens = outT,
            cachedTokens = cT,
            requests = mList.size.toLong()
        )
    }.sortedByDescending { it.totalTokens }

    val bundle = StatsBundle(
        input = totalInput,
        output = totalOutput,
        cached = totalCached,
        requests = totalRequests,
        sessionCount = sessionIdsInWindow.size
    )

    return StatsSnapshot(
        bundle = bundle,
        byModel = modelRows,
        code = CodeActivityTotals(added = totalAdded, removed = totalRemoved, edits = totalEdits)
    )
}
