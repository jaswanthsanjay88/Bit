package com.bit.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class ContextBreakdown(
    val messagesTokens: Int = 0,
    val toolsTokens: Int = 0,
    val systemTokens: Int = 0,
    val metaTokens: Int = 0,
    val totalEstimated: Int = 1
)

data class SessionUsageMetrics(
    val totalInput: Long = 0L,
    val totalOutput: Long = 0L,
    val totalCached: Long = 0L,
    val totalCacheWrite: Long = 0L,
    val requests: Long = 0L,
    val avgCacheHitRate: Double = 0.0,
    val estimatedCost: Double = 0.0,
    val largestToolResults: List<Pair<String, Int>> = emptyList() // name to char length
)

/**
 * Ported from Android Harness ContextUsageDialog.
 * Live context window inspection, token breakdown, cache hits, cost estimates,
 * largest tool outputs, and auto-compaction.
 */
@Composable
fun ContextUsageDialog(
    usedTokens: Long,
    maxContextTokens: Long,
    breakdown: ContextBreakdown,
    usage: SessionUsageMetrics,
    modelName: String,
    onDismiss: () -> Unit,
    onCompactNow: () -> Unit
) {
    val limit = maxContextTokens.coerceAtLeast(1L)
    val used = usedTokens.coerceAtLeast(0L)
    val fraction = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val freshInput = (usage.totalInput - usage.totalCached - usage.totalCacheWrite).coerceAtLeast(0L)
    val scheme = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onCompactNow) {
                    Text("Compact context now")
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        },
        title = {
            Text("Context and Usage", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                // 1. Context Window Usage Bar
                Column {
                    Text(
                        text = "Context Window",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${formatTokens(used)} / ${formatTokens(limit)} tokens (%.1f%%)".format(fraction * 100),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (fraction > 0.85f) scheme.error else scheme.primary,
                        trackColor = scheme.surfaceContainerHighest
                    )
                }

                // 2. Token Breakdown
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Token Breakdown",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    BreakdownRow("Messages & Transcript", breakdown.messagesTokens, breakdown.totalEstimated)
                    BreakdownRow("Tools & Skills Catalog", breakdown.toolsTokens, breakdown.totalEstimated)
                    BreakdownRow("System Prompt", breakdown.systemTokens, breakdown.totalEstimated)
                    BreakdownRow("Memory & Meta Context", breakdown.metaTokens, breakdown.totalEstimated)
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                // 3. Session Tokens & Cache Efficiency
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Session Tokens (Cumulative)",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    TokenMetricRow("Fresh input tokens", formatTokens(freshInput))
                    TokenMetricRow("Cached tokens (hits)", formatTokens(usage.totalCached))
                    if (usage.totalCacheWrite > 0) {
                        TokenMetricRow("Cache writes created", formatTokens(usage.totalCacheWrite))
                    }
                    TokenMetricRow("Output tokens generated", formatTokens(usage.totalOutput))
                    TokenMetricRow("Total API requests", usage.requests.toString())
                    val hitRateText = if (usage.totalInput > 0) "%.1f%%".format(usage.avgCacheHitRate * 100) else "0.0%"
                    TokenMetricRow("Overall cache hit rate", hitRateText)
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                // 4. Largest Tool Results & Ways to Free Space
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Ways to Free Space",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "• Auto-compaction summarizes older tool results before context saturates (80% threshold).",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = "• Disable unused skills in Settings > Skills to reduce catalog overhead (~15-20 tokens/skill).",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    if (usage.largestToolResults.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Largest Tool Payloads in History:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        usage.largestToolResults.take(3).forEach { (tool, chars) ->
                            Text(
                                text = "- `$tool`: ${chars / 4} tokens (${chars} chars)",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                // 5. Estimated Cost
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Estimated Cost", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "$%.4f".format(usage.estimatedCost),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.primary
                    )
                }
                Text(
                    text = if (com.bit.api.ModelPrices.isFreeOrLocalModel(modelName)) {
                        "Free / on-device model · $modelName. (Estimated)"
                    } else {
                        "Based on standard list rates for $modelName. Reasoning & thinking tokens billed as output."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    )
}

@Composable
private fun TokenMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun BreakdownRow(label: String, tokens: Int, total: Int) {
    val pct = if (total > 0) (tokens.toFloat() / total * 100).coerceIn(0f, 100f) else 0f
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "${formatTokens(tokens.toLong())} (%.1f%%)".format(pct),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatTokens(tokens: Long): String {
    return when {
        tokens >= 1_000_000 -> "%.1fM".format(tokens / 1_000_000f)
        tokens >= 1_000 -> "%.1fk".format(tokens / 1_000f)
        else -> tokens.toString()
    }
}
