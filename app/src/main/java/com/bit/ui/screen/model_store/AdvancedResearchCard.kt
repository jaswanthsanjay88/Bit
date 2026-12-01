package com.bit.ui.screen.model_store

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.MemoryGauge
import com.bit.ui.components.StoreSectionHeader
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Motion
import com.bit.ui.theme.extendedColors
import java.util.Locale

/**
 * Collapsible "This device" RAM headroom estimator with [MemoryGauge] and "How this works" disclosure.
 */
@Composable
fun HardwareHeadroomCard(
    deviceInfo: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current

    var totalRamMB by remember { mutableLongStateOf(0L) }
    var availRamMB by remember { mutableLongStateOf(0L) }
    var sectionExpanded by remember { mutableStateOf(true) }
    var detailsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            if (am != null) {
                am.getMemoryInfo(memInfo)
                totalRamMB = memInfo.totalMem / (1024 * 1024)
                availRamMB = memInfo.availMem / (1024 * 1024)
            }
        } catch (_: Exception) {
        }
    }

    val usedRamMB = (totalRamMB - availRamMB).coerceAtLeast(0L)
    val ramUsageRatio = if (totalRamMB > 0) (usedRamMB.toFloat() / totalRamMB.toFloat()).coerceIn(0f, 1f) else 0f
    val safeModelBudgetMB = (availRamMB * 0.65f).toInt()
    val safeModelBudgetGB = safeModelBudgetMB / 1024f

    val (tierLabel, tierHint, isHealthyTier) = when {
        availRamMB >= 6000 -> Triple("Optimal", "Can run 7B Q4_K_M or 3B Q8_0 comfortably", true)
        availRamMB >= 3200 -> Triple("Good fit", "Can run 1B to 3B models with full KV cache", true)
        availRamMB >= 1800 -> Triple("Compact", "Recommended 1B models or compact quantization", false)
        else -> Triple("Tight", "Recommended 0.5B models or cloud endpoints", false)
    }

    val gaugeColor = when {
        ramUsageRatio >= 0.90f -> scheme.error
        ramUsageRatio >= 0.78f -> ext.warning
        else -> scheme.primary
    }

    val sectionChevronRot by animateFloatAsState(
        targetValue = if (sectionExpanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "device_chevron"
    )
    val howChevronRot by animateFloatAsState(
        targetValue = if (detailsExpanded) 180f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "how_chevron"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
    ) {
        StoreSectionHeader(
            title = "This device",
            modifier = Modifier
                .clip(DesignTokens.ShapeTile)
                .clickable {
                    haptics.selection()
                    sectionExpanded = !sectionExpanded
                },
            trailing = {
                Icon(
                    imageVector = TnIcons.ChevronDown,
                    contentDescription = if (sectionExpanded) "Collapse This device" else "Expand This device",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = sectionChevronRot }
                )
            }
        )

        AnimatedVisibility(
            visible = sectionExpanded,
            enter = Motion.Enter,
            exit = Motion.Exit
        ) {
            Surface(
                shape = DesignTokens.ShapeGroup,
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(DesignTokens.Space20),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Memory in use",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = if (totalRamMB > 0L) {
                                "${String.format(Locale.US, "%.1f", usedRamMB / 1024f)} of ${String.format(Locale.US, "%.1f", totalRamMB / 1024f)} GB in use"
                            } else "Reading memory…",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFeatureSettings = "tnum",
                                fontWeight = FontWeight.Medium
                            ),
                            color = scheme.onSurface
                        )
                    }

                    MemoryGauge(
                        usedRatio = ramUsageRatio,
                        barColor = gaugeColor
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)) {
                            Text(
                                text = "Safe model budget",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                            Text(
                                text = "~${String.format(Locale.US, "%.1f", safeModelBudgetGB)} GB",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = scheme.onSurface
                            )
                        }

                        RowCapabilityChip(
                            text = tierLabel,
                            container = if (isHealthyTier) ext.positiveContainer else ext.warningContainer,
                            content = if (isHealthyTier) ext.onPositiveContainer else ext.onWarningContainer
                        )
                    }

                    Text(
                        text = tierHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )

                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DesignTokens.ShapeTile)
                            .clickable {
                                haptics.selection()
                                detailsExpanded = !detailsExpanded
                            }
                            .padding(vertical = DesignTokens.Space4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "How this works",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary
                        )
                        Icon(
                            imageVector = TnIcons.ChevronDown,
                            contentDescription = if (detailsExpanded) "Hide details" else "Show details",
                            tint = scheme.primary,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = howChevronRot }
                        )
                    }

                    AnimatedVisibility(
                        visible = detailsExpanded,
                        enter = Motion.Enter,
                        exit = Motion.Exit
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
                        ) {
                            HeadroomStatRow("Available RAM now", "${String.format(Locale.US, "%.1f", availRamMB / 1024f)} GB")
                            HeadroomStatRow("KV cache reservation", "~${(safeModelBudgetMB * 0.35f).toInt()} MB")
                            HeadroomStatRow("Recommended context", if (availRamMB >= 4000) "4096 – 8192 tokens" else "2048 tokens")
                            deviceInfo["SoC"]?.let { soc ->
                                HeadroomStatRow("Processor", soc)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeadroomStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Architecture quick filters for the Hugging Face explorer.
 */
@Composable
fun ArchitectureFilterRow(
    selectedArchitecture: String,
    onSelectArchitecture: (displayName: String, searchKeyword: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filters = listOf(
        "All" to "",
        "Llama 3" to "llama-3.2 gguf",
        "Qwen 2.5" to "qwen2.5 gguf",
        "DeepSeek R1" to "deepseek-r1 gguf",
        "Mistral" to "mistral gguf",
        "Gemma 2" to "gemma-2 gguf",
        "Phi-4" to "phi-4 gguf",
        "Embeddings" to "bge gguf"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space8)
    ) {
        filters.forEach { (name, keyword) ->
            StoreChip(
                selected = selectedArchitecture == name,
                label = name,
                onClick = { onSelectArchitecture(name, keyword) }
            )
        }
    }
}
