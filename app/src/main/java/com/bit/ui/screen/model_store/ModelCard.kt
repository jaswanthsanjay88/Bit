package com.bit.ui.screen.model_store

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bit.global.HardwareScanner
import com.bit.models.data.HuggingFaceModel
import com.bit.models.data.ModelType
import com.bit.service.ModelDownloadService
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.components.ContextualSheet
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.GetButton
import com.bit.ui.components.ListRow
import com.bit.ui.components.ModelAvatarTile
import com.bit.ui.components.ModelIconRegistry
import com.bit.ui.components.toGetButtonState
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.Motion
import com.bit.ui.theme.extendedColors

/**
 * Clean App Store-style catalog row replacing noisy multi-chip cards.
 * Uses only Material 3 / extended semantic roles and deterministic [ModelAvatarTile] monograms.
 */
@Composable
fun ModelStoreRow(
    model: HuggingFaceModel,
    isInstalled: Boolean,
    downloadState: ModelDownloadService.DownloadState?,
    showDivider: Boolean,
    onGet: () -> Unit,
    onCancelDownload: () -> Unit,
    onPauseDownload: () -> Unit = {},
    onResumeDownload: () -> Unit = {},
    onOpenDetails: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val systemRamGb = remember { HardwareScanner.getTotalSystemRamGb(context) }

    val isHeavyModel = remember(model.approximateSize, model.modelType) {
        val sizeStr = model.approximateSize.lowercase()
        when {
            model.modelType == ModelType.SD -> true
            sizeStr.contains("gb") -> {
                val sizeVal = sizeStr.replace("gb", "").replace("~", "").trim().toDoubleOrNull() ?: 0.0
                sizeVal >= 3.0
            }
            else -> false
        }
    }

    val familyLabel = remember(model.name, model.id) {
        ModelIconRegistry.resolve(model.name, model.id).family.displayLabel
    }
    val supportsToolCalling = remember(model.tags) {
        model.tags.any {
            it.contains("tool", ignoreCase = true) || it.contains("function", ignoreCase = true)
        }
    }
    val supportsVision = remember(model.modelType, model.tags) {
        model.modelType == ModelType.VLM || model.tags.any { it.contains("vision", ignoreCase = true) }
    }

    val progressText = remember(downloadState) { formatDownloadStatus(downloadState) }
    val showProgress = downloadState is ModelDownloadService.DownloadState.Downloading ||
        downloadState is ModelDownloadService.DownloadState.Paused ||
        downloadState is ModelDownloadService.DownloadState.Extracting ||
        downloadState is ModelDownloadService.DownloadState.Processing ||
        downloadState is ModelDownloadService.DownloadState.Verifying

    val subtitleText = progressText ?: buildString {
        append(familyLabel)
        if (model.approximateSize.isNotBlank()) {
            append(" · ")
            append(model.approximateSize)
        }
    }

    val hasCapabilityBadges = supportsToolCalling || supportsVision || (isHeavyModel && systemRamGb < 6.0)
    val buttonState = toGetButtonState(isInstalled = isInstalled, downloadState = downloadState)

    Column(modifier = Modifier.fillMaxWidth()) {
        ListRow(
            title = model.name,
            subtitle = subtitleText,
            leading = {
                ModelAvatarTile(
                    name = model.name,
                    id = model.id,
                    modelType = model.modelType,
                    isActive = false,
                    icon = model.icon,
                    iconUrl = model.iconUrl
                )
            },
            badges = if (hasCapabilityBadges) {
                {
                    if (supportsVision) {
                        RowCapabilityChip(
                            text = "Vision",
                            container = scheme.tertiaryContainer.copy(alpha = 0.72f),
                            content = scheme.onTertiaryContainer
                        )
                    }
                    if (supportsToolCalling) {
                        RowCapabilityChip(
                            text = "Tool calling",
                            container = scheme.secondaryContainer.copy(alpha = 0.72f),
                            content = scheme.onSecondaryContainer
                        )
                    }
                    if (isHeavyModel && systemRamGb < 6.0) {
                        RowCapabilityChip(
                            text = "Heavy",
                            container = ext.warningContainer,
                            content = ext.onWarningContainer
                        )
                    }
                }
            } else null,
            trailing = {
                GetButton(
                    state = buttonState,
                    modelName = model.name,
                    onGet = onGet,
                    onCancel = onCancelDownload,
                    onPause = if (downloadState is ModelDownloadService.DownloadState.Downloading) onPauseDownload else null,
                    onResume = if (downloadState is ModelDownloadService.DownloadState.Paused) onResumeDownload else null
                )
            },
            showDivider = showDivider && !showProgress,
            onClick = onOpenDetails
        )

        AnimatedVisibility(
            visible = showProgress,
            enter = Motion.Enter,
            exit = Motion.Exit
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = DesignTokens.DividerInsetWithIcon,
                        end = DesignTokens.Space16,
                        bottom = DesignTokens.Space12
                    )
            ) {
                val progressVal: Float? = when (downloadState) {
                    is ModelDownloadService.DownloadState.Downloading -> downloadState.progress
                    is ModelDownloadService.DownloadState.Paused -> downloadState.progress
                    is ModelDownloadService.DownloadState.Extracting ->
                        if (downloadState.totalFiles > 0) downloadState.extractedCount.toFloat() / downloadState.totalFiles else null
                    else -> null
                }
                BitLinearProgressIndicator(
                    progress = progressVal,
                    activeColor = if (downloadState is ModelDownloadService.DownloadState.Paused) ext.warning else scheme.primary,
                    trackColor = scheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        if (showDivider && showProgress) {
            HorizontalDivider(
                modifier = Modifier.padding(start = DesignTokens.DividerInsetWithIcon, end = DesignTokens.Space16),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f)
            )
        }
    }
}

/**
 * Detail bottom sheet opened on tapping any Store model row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelDetailSheet(
    model: HuggingFaceModel,
    isInstalled: Boolean,
    downloadState: ModelDownloadService.DownloadState?,
    systemRamGb: Double,
    onGet: () -> Unit,
    onCancelDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val fitsDevice = model.minRamGb <= 0 || model.minRamGb <= systemRamGb
    val buttonState = toGetButtonState(isInstalled = isInstalled, downloadState = downloadState)

    ContextualSheet(
        title = model.name,
        onDismiss = onDismiss
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space12)
        ) {
            ModelAvatarTile(
                name = model.name,
                id = model.id,
                modelType = model.modelType,
                size = 52.dp,
                icon = model.icon,
                iconUrl = model.iconUrl
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
            ) {
                Text(
                    text = buildString {
                        append(ModelIconRegistry.typeBadgeLabel(model.modelType))
                        if (model.approximateSize.isNotBlank()) {
                            append(" · ")
                            append(model.approximateSize)
                        }
                        if (model.minRamGb > 0) {
                            append(" · Min ${model.minRamGb} GB RAM")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
                ) {
                    Icon(
                        imageVector = if (fitsDevice) TnIcons.CircleCheck else TnIcons.AlertTriangle,
                        contentDescription = null,
                        tint = if (fitsDevice) ext.positive else ext.warning,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (fitsDevice) "Fits this device" else "Tight fit on ${systemRamGb.toInt()} GB RAM",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (fitsDevice) ext.positive else ext.warning
                    )
                }
            }
            GetButton(
                state = buttonState,
                modelName = model.name,
                prominent = true,
                onGet = onGet,
                onCancel = onCancelDownload,
                onPause = if (downloadState is ModelDownloadService.DownloadState.Downloading) onPauseDownload else null,
                onResume = if (downloadState is ModelDownloadService.DownloadState.Paused) onResumeDownload else null
            )
        }

        if (model.description.isNotBlank()) {
            Text(
                text = model.description,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
        }

        if (!model.license.isNullOrBlank()) {
            Surface(
                shape = DesignTokens.ShapeItem,
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(DesignTokens.Space12),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
                ) {
                    Text(
                        text = "License",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = model.license,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface
                    )
                }
            }
        }

        if (model.repositoryUrl.isNotBlank()) {
            Surface(
                shape = DesignTokens.ShapeItem,
                color = scheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(DesignTokens.Space12),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.Space2)
                ) {
                    Text(
                        text = "Source",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        text = model.repositoryUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurface
                    )
                }
            }
        }

        if (model.tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.Space6),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.Space6)
            ) {
                model.tags.take(8).forEach { tag ->
                    RowCapabilityChip(
                        text = tag,
                        container = scheme.surfaceContainerHighest,
                        content = scheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(DesignTokens.Space4))
    }
}

@Composable
internal fun RowCapabilityChip(
    text: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = container,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            color = content,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

internal fun formatDownloadStatus(downloadState: ModelDownloadService.DownloadState?): String? {
    return when (downloadState) {
        is ModelDownloadService.DownloadState.Downloading -> {
            val pct = (downloadState.progress * 100f).toInt().coerceIn(0, 100)
            val downloadedMb = downloadState.downloadedBytes / 1_000_000L
            val totalMb = downloadState.totalBytes / 1_000_000L
            val eta = if (downloadState.etaSeconds > 0) {
                val mins = downloadState.etaSeconds / 60
                val secs = downloadState.etaSeconds % 60
                if (mins > 0) " · ${mins}m ${secs}s" else " · ${secs}s"
            } else ""
            "$downloadedMb/$totalMb MB · $pct%$eta"
        }
        is ModelDownloadService.DownloadState.Paused -> {
            val pct = (downloadState.progress * 100f).toInt().coerceIn(0, 100)
            "Paused · $pct%"
        }
        is ModelDownloadService.DownloadState.Extracting -> "Extracting (${downloadState.extractedCount}/${downloadState.totalFiles})"
        is ModelDownloadService.DownloadState.Processing -> "Preparing model..."
        is ModelDownloadService.DownloadState.Verifying -> "Verifying integrity..."
        is ModelDownloadService.DownloadState.Error -> downloadState.message
        else -> null
    }
}
