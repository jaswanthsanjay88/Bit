package com.bit.ui.screen.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.global.Standards
import com.bit.global.formatDecimalBytes
import com.bit.service.ModelDownloadService
import com.bit.ui.components.BitLinearProgressIndicator
import com.bit.ui.components.StandardCard
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Motion
import com.bit.ui.theme.extendedColors

/**
 * Clean Apple inset-grouped row for downloading / activating an on-device voice or speech model.
 */
@Composable
internal fun AppleModelDownloadRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    downloadState: ModelDownloadService.DownloadState?,
    onDownload: () -> Unit,
    statusLabel: String = "Installed",
    isInstalled: Boolean = false,
    onActivate: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    showDivider: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current

    val rowClickable: (() -> Unit)? = when {
        isInstalled && onActivate != null -> {
            {
                haptics.selection()
                onActivate()
            }
        }
        downloadState is ModelDownloadService.DownloadState.Error -> {
            {
                haptics.selection()
                onDownload()
            }
        }
        !isInstalled && downloadState == null -> {
            {
                haptics.selection()
                onDownload()
            }
        }
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(Motion.content())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .then(
                    if (rowClickable != null) Modifier.clickable(onClick = rowClickable) else Modifier
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsTile(icon = icon, tone = SettingsGroupTone.VOICE_CORAL)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Normal,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                when (downloadState) {
                    is ModelDownloadService.DownloadState.Downloading -> {
                        val progress = downloadState.progress
                        val downloadedStr = formatDecimalBytes(downloadState.downloadedBytes)
                        val totalStr = formatDecimalBytes(downloadState.totalBytes)
                        val speedStr = if (downloadState.speedBytesPerSec > 0) {
                            "${formatDecimalBytes(downloadState.speedBytesPerSec)}/s"
                        } else ""
                        val details = listOfNotNull(
                            "$downloadedStr / $totalStr",
                            speedStr.takeIf { it.isNotEmpty() }
                        ).joinToString(" · ")
                        Text(
                            text = "Downloading · ${(progress * 100).toInt()}% · $details",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        BitLinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            activeColor = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh
                        )
                    }

                    is ModelDownloadService.DownloadState.Extracting -> {
                        Text(
                            text = if (downloadState.currentFile.isNotEmpty()) {
                                "Extracting ${downloadState.currentFile}…"
                            } else {
                                "Extracting archive…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        BitLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            activeColor = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh
                        )
                    }

                    is ModelDownloadService.DownloadState.Processing -> {
                        Text(
                            text = "Finalizing model…",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary
                        )
                        BitLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            activeColor = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh
                        )
                    }

                    is ModelDownloadService.DownloadState.Error -> {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    else -> {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            when {
                isInstalled && onActivate != null -> {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = scheme.primaryContainer
                    ) {
                        Text(
                            text = "Use",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                isInstalled || downloadState is ModelDownloadService.DownloadState.Success -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ext.positiveContainer
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.onPositiveContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = statusLabel,
                            tint = ext.positive,
                            modifier = Modifier.size(18.dp)
                        )
                        if (onDelete != null) {
                            IconButton(
                                onClick = {
                                    haptics.selection()
                                    onDelete()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove $title",
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                downloadState is ModelDownloadService.DownloadState.Downloading ||
                    downloadState is ModelDownloadService.DownloadState.Extracting ||
                    downloadState is ModelDownloadService.DownloadState.Processing -> {
                    // Progress bar inline above already communicates active state
                }

                downloadState is ModelDownloadService.DownloadState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = scheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry",
                                tint = scheme.onErrorContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onErrorContainer
                            )
                        }
                    }
                }

                else -> {
                    Surface(
                        shape = RoundedCornerShape(100),
                        color = scheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Get",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )
        }
    }
}

// ── Reusable Download Card (used in General tool-calling card) ──

@Composable
internal fun ModelDownloadCard(
    title: String,
    description: String,
    downloadState: ModelDownloadService.DownloadState?,
    onDownload: () -> Unit,
    successText: String = "Downloaded",
    isInstalled: Boolean = false,
    onActivate: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    StandardCard(title = title) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(Motion.content()),
            verticalArrangement = Arrangement.spacedBy(Standards.SpacingSm)
        ) {
            description.split(" · ").forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            when {
                isInstalled -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = successText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (onActivate == null) ext.positive else scheme.onSurfaceVariant
                        )
                        if (onActivate != null) {
                            FilledTonalButton(
                                onClick = onActivate,
                                modifier = Modifier.height(32.dp),
                                contentPadding = PaddingValues(horizontal = Standards.SpacingMd)
                            ) {
                                Text("Activate", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Icon(
                                imageVector = TnIcons.Check,
                                contentDescription = "Active",
                                tint = ext.positive,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                downloadState is ModelDownloadService.DownloadState.Downloading -> {
                    val progress = downloadState.progress
                    val downloadedStr = formatDecimalBytes(downloadState.downloadedBytes)
                    val totalStr = formatDecimalBytes(downloadState.totalBytes)
                    val speedStr = if (downloadState.speedBytesPerSec > 0) {
                        "${formatDecimalBytes(downloadState.speedBytesPerSec)}/s"
                    } else ""
                    val etaStr = if (downloadState.etaSeconds >= 0) {
                        val mins = downloadState.etaSeconds / 60
                        val secs = downloadState.etaSeconds % 60
                        if (mins > 0) "ETA: ${mins}m ${secs}s" else "ETA: ${secs}s"
                    } else ""

                    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingXs)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BitLinearProgressIndicator(
                                progress = progress,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                activeColor = scheme.primary,
                                trackColor = scheme.surfaceContainerHigh
                            )
                            Spacer(Modifier.width(Standards.SpacingMd))
                            Text(
                                "${(progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = scheme.onSurface
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$downloadedStr / $totalStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            if (speedStr.isNotEmpty() || etaStr.isNotEmpty()) {
                                Text(
                                    text = listOfNotNull(speedStr.takeIf { it.isNotEmpty() }, etaStr.takeIf { it.isNotEmpty() })
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                downloadState is ModelDownloadService.DownloadState.Extracting -> {
                    val file = downloadState.currentFile
                    val count = downloadState.extractedCount
                    val total = downloadState.totalFiles

                    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingXs)) {
                        BitLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            activeColor = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (file.isNotEmpty()) "Extracting: $file" else "Extracting archive...",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                                color = scheme.onSurfaceVariant
                            )
                            if (total > 0) {
                                Text("$count / $total", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            } else if (count > 0) {
                                Text("$count files", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                downloadState is ModelDownloadService.DownloadState.Processing -> {
                    Column(verticalArrangement = Arrangement.spacedBy(Standards.SpacingXs)) {
                        BitLinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            activeColor = scheme.primary,
                            trackColor = scheme.surfaceContainerHigh
                        )
                        Text(
                            text = "Processing and finalizing model...",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }

                downloadState is ModelDownloadService.DownloadState.Success -> {
                    Text(
                        text = successText,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.positive
                    )
                }

                downloadState is ModelDownloadService.DownloadState.Error -> {
                    Text(
                        text = downloadState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error
                    )
                    FilledTonalButton(onClick = onDownload) {
                        Text("Retry")
                    }
                }

                else -> {
                    FilledTonalButton(onClick = onDownload) {
                        Icon(
                            TnIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(Standards.SpacingSm))
                        Text("Download")
                    }
                }
            }
        }
    }
}
