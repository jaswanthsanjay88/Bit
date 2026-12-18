package com.bit.ui.screen.memory

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.memory.v2.DryRunMigrationReport
import com.bit.memory.v2.MemoryChangeRecord
import com.bit.memory.v2.MemoryService
import com.bit.memory.v2.MemoryVaultCategory
import com.bit.memory.v2.MemoryVaultFile
import com.bit.ui.bitbot.BitExpression
import com.bit.ui.bitbot.CustomizableBitAvatar
import com.bit.ui.components.BitSwitch
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDesignStyle
import com.bit.ui.theme.extendedColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Apple Liquid Glass Memory Vault v2 browser & management surface.
 * Uses borderless glass platters (`GlassSurface` in Liquid Glass, clean tonal surfaces in Material),
 * inset hairline dividers, capsule pill filters, and the customizable BIT mascot emblem.
 */
@Composable
fun MemoryVaultV2Panel(
    files: List<MemoryVaultFile>,
    stats: MemoryService.VaultStats,
    changes: List<MemoryChangeRecord>,
    searchQuery: String,
    isGlobalMemoryEnabled: Boolean,
    biometricLockEnabled: Boolean,
    sensitiveConsentGranted: Boolean,
    migrationReport: DryRunMigrationReport?,
    onToggleBiometricLock: (Boolean) -> Unit,
    onGrantSensitiveConsent: () -> Unit,
    onSaveFile: (relativePath: String, body: String, title: String?, expectedVersion: String?) -> Unit,
    onAppendLine: (relativePath: String, line: String, stated: Boolean) -> Unit,
    onToggleLineStated: (relativePath: String, lineIndex: Int) -> Unit,
    onDeleteLineOrFile: (relativePath: String, lineToMatch: String?) -> Unit,
    onUndoChange: (String) -> Unit,
    onRebuildIndex: () -> Unit,
    onPreviewMigration: () -> Unit,
    onExecuteMigration: () -> Unit,
    onConfirmDeleteLegacy: () -> Unit,
    onDismissMigration: () -> Unit,
    onExportZip: () -> Unit,
    onImportZip: () -> Unit,
    onOpenGraph: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val isGlass = LocalDesignStyle.current == DesignStyle.LIQUID_GLASS
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    var unlocked by remember(biometricLockEnabled) { mutableStateOf(!biometricLockEnabled) }
    var selectedCategory by remember { mutableStateOf<MemoryVaultCategory?>(null) }
    var inspectingFilePath by remember { mutableStateOf<String?>(null) }
    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showConsentSheet by remember { mutableStateOf(false) }

    val filteredFiles = remember(files, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        files.filter { f ->
            val catOk = selectedCategory == null || f.frontmatter.category == selectedCategory
            val qOk = q.isBlank() ||
                f.relativePath.lowercase().contains(q) ||
                f.frontmatter.title.lowercase().contains(q) ||
                f.body.lowercase().contains(q)
            catOk && qOk
        }
    }

    val inspectedFile = remember(files, inspectingFilePath) {
        inspectingFilePath?.let { path -> files.firstOrNull { it.relativePath == path } }
    }

    if (biometricLockEnabled && !unlocked) {
        AppleGlassPlatter(isGlass = isGlass, elevation = GlassElevation.High, modifier = modifier) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(36.dp))
                Text(
                    text = "Memory Vault Locked",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Text(
                    text = "Authenticate with biometrics or device passcode to access personal memories.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        promptDeviceUnlock(context) { success ->
                            if (success) unlocked = true
                        }
                    },
                    shape = CircleShape
                ) {
                    Text("Unlock Memory Vault")
                }
            }
        }
        return
    }

    if (inspectedFile != null) {
        MemoryV2FileDetailDialog(
            file = inspectedFile,
            onDismiss = { inspectingFilePath = null },
            onSave = { newBody, title ->
                onSaveFile(inspectedFile.relativePath, newBody, title, inspectedFile.versionToken)
            },
            onAppendLine = { line, stated -> onAppendLine(inspectedFile.relativePath, line, stated) },
            onToggleLineStated = { idx -> onToggleLineStated(inspectedFile.relativePath, idx) },
            onDeleteLine = { line -> onDeleteLineOrFile(inspectedFile.relativePath, line) },
            onDeleteFile = {
                onDeleteLineOrFile(inspectedFile.relativePath, null)
                inspectingFilePath = null
            }
        )
    }

    if (showCreateFileDialog) {
        MemoryV2CreateFileDialog(
            hasSensitiveConsent = sensitiveConsentGranted,
            onRequestConsent = { showConsentSheet = true },
            onDismiss = { showCreateFileDialog = false },
            onCreate = { path, title, body ->
                onSaveFile(path, body, title, null)
                showCreateFileDialog = false
                inspectingFilePath = path
            }
        )
    }

    if (showConsentSheet) {
        AlertDialog(
            onDismissRequest = { showConsentSheet = false },
            icon = { Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = scheme.primary) },
            title = { Text("Allow Isolated Sensitive Storage?") },
            text = {
                Text(
                    "Health, financial, legal, and personal relationship facts are blocked by default. " +
                        "Granting one-time consent lets BIT save them only inside the isolated `sensitive/` folder on-device."
                )
            },
            confirmButton = {
                Button(onClick = {
                    onGrantSensitiveConsent()
                    showConsentSheet = false
                }) { Text("Allow isolated storage") }
            },
            dismissButton = {
                TextButton(onClick = { showConsentSheet = false }) { Text("Keep blocked") }
            }
        )
    }

    if (migrationReport != null) {
        DryRunMigrationDialog(
            report = migrationReport,
            onExecute = onExecuteMigration,
            onConfirmDeleteLegacy = onConfirmDeleteLegacy,
            onDismiss = onDismissMigration
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Apple Liquid Glass Hero Platter
        AppleGlassPlatter(isGlass = isGlass, elevation = GlassElevation.High) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CustomizableBitAvatar(
                        expression = if (isGlobalMemoryEnabled) BitExpression.Happy else BitExpression.Sleepy,
                        size = 44.dp
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isGlobalMemoryEnabled) "On-Device Memory Active" else "Memory Paused",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        val updatedText = if (stats.lastUpdatedMs > 0L) {
                            SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(stats.lastUpdatedMs))
                        } else "No updates yet"
                        Text(
                            text = "${stats.fileCount} files · ${formatBytes(stats.totalBytes)} · $updatedText",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        onClick = {
                            haptics.pop()
                            showCreateFileDialog = true
                        },
                        shape = CircleShape,
                        color = scheme.primary
                    ) {
                        Text(
                            text = "+ New",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.onPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                // Sleek borderless capsule usage bar
                val gaugeFrac = (stats.totalBytes.toFloat() / (MemoryService.MAX_FILE_BYTES * 8f)).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(gaugeFrac.coerceAtLeast(if (stats.totalBytes > 0) 0.03f else 0f))
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(if (isGlobalMemoryEnabled) scheme.primary else scheme.outline)
                    )
                }

                // Quick frosted action capsules
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassActionPill(icon = Icons.Outlined.Archive, label = "Export", onClick = onExportZip)
                    GlassActionPill(icon = Icons.Outlined.Unarchive, label = "Import", onClick = onImportZip)
                    GlassActionPill(icon = Icons.Outlined.Sync, label = "Migrate", onClick = onPreviewMigration)
                    GlassActionPill(icon = TnIcons.Brain, label = "Graph", onClick = onOpenGraph)
                    GlassActionPill(icon = Icons.Outlined.Restore, label = "Index", onClick = onRebuildIndex)
                }
            }
        }

        // 2. Borderless Capsule Category Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VaultCategoryPill(
                label = "All · ${files.size}",
                selected = selectedCategory == null,
                reduceMotion = reduceMotion,
                onClick = {
                    haptics.selection()
                    selectedCategory = null
                }
            )
            MemoryVaultCategory.entries.forEach { cat ->
                val count = files.count { it.frontmatter.category == cat }
                VaultCategoryPill(
                    label = if (count > 0) "${cat.label} · $count" else cat.label,
                    selected = selectedCategory == cat,
                    reduceMotion = reduceMotion,
                    onClick = {
                        haptics.selection()
                        selectedCategory = if (selectedCategory == cat) null else cat
                    }
                )
            }
        }

        // 3. Inset-Grouped Glass File List
        AppleGlassPlatter(isGlass = isGlass, elevation = GlassElevation.Low) {
            if (filteredFiles.isEmpty()) {
                Text(
                    text = "No structured memories match this filter yet. Chat naturally or tap + New above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(18.dp)
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val visibleFiles = filteredFiles.take(30)
                    visibleFiles.forEachIndexed { idx, file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .clickable {
                                    haptics.selection()
                                    inspectingFilePath = file.relativePath
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(scheme.primaryContainer.copy(alpha = 0.72f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = TnIcons.Brain,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = file.frontmatter.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${file.relativePath} · ${formatBytes(file.byteSize)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (file.frontmatter.links.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(ext.positiveContainer)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "${file.frontmatter.links.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = ext.onPositiveContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (idx < visibleFiles.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 64.dp),
                                color = scheme.outlineVariant.copy(alpha = 0.14f)
                            )
                        }
                    }
                }
            }
        }

        // 4. Recent Changes Timeline with inline Undo pill
        if (changes.isNotEmpty()) {
            AppleGlassPlatter(isGlass = isGlass, elevation = GlassElevation.Low) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.History, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Recent changes",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                    }
                    val shown = changes.take(5)
                    shown.forEachIndexed { idx, rec ->
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 16.dp),
                            color = scheme.outlineVariant.copy(alpha = 0.14f)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.summary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (rec.undone) scheme.onSurfaceVariant else scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = SimpleDateFormat("MMM d · HH:mm", Locale.getDefault()).format(Date(rec.timestampMs)),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            if (!rec.undone && rec.action != "undo") {
                                Surface(
                                    onClick = {
                                        haptics.selection()
                                        onUndoChange(rec.id)
                                    },
                                    shape = CircleShape,
                                    color = scheme.secondaryContainer
                                ) {
                                    Text(
                                        text = "Undo",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = scheme.onSecondaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            } else if (rec.undone) {
                                Text(
                                    text = "Undone",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Vault Protection Card
        AppleGlassPlatter(isGlass = isGlass, elevation = GlassElevation.Low) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 60.dp)
                    .clickable { onToggleBiometricLock(!biometricLockEnabled) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = scheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Biometric Vault Lock",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "Require Face, fingerprint, or passcode to open Vault",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                BitSwitch(
                    checked = biometricLockEnabled,
                    onCheckedChange = onToggleBiometricLock
                )
            }
        }
    }
}

@Composable
internal fun AppleGlassPlatter(
    isGlass: Boolean,
    elevation: GlassElevation = GlassElevation.Low,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    if (isGlass) {
        GlassSurface(
            shape = shape,
            elevation = elevation,
            modifier = modifier.fillMaxWidth()
        ) {
            content()
        }
    } else {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
private fun GlassActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = scheme.surfaceContainerHigh.copy(alpha = 0.85f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun VaultCategoryPill(
    label: String,
    selected: Boolean,
    reduceMotion: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.surfaceContainerHigh.copy(alpha = 0.72f),
        animationSpec = tween(if (reduceMotion) 80 else 160),
        label = "vault_cat_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        animationSpec = tween(if (reduceMotion) 80 else 160),
        label = "vault_cat_fg"
    )
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

internal fun cleanMemoryDisplayText(raw: String): String {
    var s = raw.trim()
    s = s.removePrefix("- ").removePrefix("* ").trimStart()
    s = s.replace(Regex("^\\[stated\\]\\s*", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("\\s*\\[stated\\]\\s*", RegexOption.IGNORE_CASE), " ")
    s = s.replace("**", "").replace("__", "").replace("`", "")
    return s.trim()
}

@Composable
internal fun MemoryV2FileDetailDialog(
    file: MemoryVaultFile,
    onDismiss: () -> Unit,
    onSave: (body: String, title: String) -> Unit,
    onAppendLine: (line: String, stated: Boolean) -> Unit,
    onToggleLineStated: (lineIndex: Int) -> Unit,
    onDeleteLine: (lineText: String) -> Unit,
    onDeleteFile: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var editingRaw by remember(file.versionToken) { mutableStateOf(false) }
    var showMarkdownSource by remember(file.versionToken) { mutableStateOf(false) }
    var draftTitle by remember(file.versionToken) { mutableStateOf(file.frontmatter.title) }
    var draftBody by remember(file.versionToken) { mutableStateOf(file.body) }
    var newLineText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(file.frontmatter.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${file.relativePath} · type: ${file.frontmatter.claudeType} · ${file.byteSize} B",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = scheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!editingRaw) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VaultCategoryPill(
                            label = "Formatted",
                            selected = !showMarkdownSource,
                            reduceMotion = true,
                            onClick = { showMarkdownSource = false }
                        )
                        VaultCategoryPill(
                            label = "Markdown",
                            selected = showMarkdownSource,
                            reduceMotion = true,
                            onClick = { showMarkdownSource = true }
                        )
                    }
                }

                if (editingRaw) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 160.dp)
                    ) {
                        MarkwonNoteEditor(
                            initialMarkdown = draftBody,
                            onTextChanged = { text, _ -> draftBody = text },
                            onViewCreated = {},
                            textColor = scheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 160.dp)
                                .padding(10.dp)
                        )
                    }
                } else if (showMarkdownSource) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                text = file.rawMarkdown,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = com.bit.ui.theme.MapleMonoFontFamily
                                ),
                                color = scheme.onSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                } else {
                    file.lines.filter { cleanMemoryDisplayText(it.text).isNotBlank() }.take(12).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = cleanMemoryDisplayText(entry.text),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            FilterChip(
                                selected = entry.isStated,
                                onClick = { onToggleLineStated(entry.lineIndex) },
                                label = { Text(if (entry.isStated) "Pinned" else "Auto") }
                            )
                            IconButton(
                                onClick = { onDeleteLine(entry.rawLine) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete item",
                                    tint = scheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = newLineText,
                            onValueChange = { newLineText = it },
                            placeholder = { Text("Add a memory…") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(onClick = {
                            if (newLineText.isNotBlank()) {
                                onAppendLine(newLineText.trim(), true)
                                newLineText = ""
                            }
                        }) {
                            Text("Add")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (editingRaw) {
                Button(onClick = {
                    onSave(draftBody, draftTitle)
                    editingRaw = false
                }) { Text("Save") }
            } else {
                TextButton(onClick = { editingRaw = true }) { Text("Edit") }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDeleteFile) {
                    Text("Delete", color = scheme.error)
                }
                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}

@Composable
internal fun MemoryV2CreateFileDialog(
    hasSensitiveConsent: Boolean,
    onRequestConsent: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: (path: String, title: String, body: String) -> Unit
) {
    var category by remember { mutableStateOf(MemoryVaultCategory.TOPICS) }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New memory file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Choose a memory category. Opens directly in the Markdown editor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MemoryVaultCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                if (cat == MemoryVaultCategory.SENSITIVE && !hasSensitiveConsent) {
                                    onRequestConsent()
                                } else {
                                    category = cat
                                }
                            },
                            label = { Text(cat.label) }
                        )
                    }
                }
                if (category.singletonFile == null) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Topic or file name (e.g. auth_rewrite)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = category.singletonFile != null || name.isNotBlank(),
                onClick = {
                    val path = category.singletonFile ?: "${category.folderPrefix}${name.trim().ifBlank { "note" }}.md"
                    val title = category.singletonFile?.removeSuffix(".md")?.replaceFirstChar { it.uppercaseChar() }
                        ?: name.trim().ifBlank { "Memory Note" }
                    onCreate(path, title, "- [stated] ")
                }
            ) { Text("Open MD Editor") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun DryRunMigrationDialog(
    report: DryRunMigrationReport,
    onExecute: () -> Unit,
    onConfirmDeleteLegacy: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (report.alreadyMigrated) "Migration Complete" else "Dry-Run Legacy Migration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${report.totalFilesToCreate} target files · ${report.skippedBlockedCount} blocked by privacy filter. Originals remain untouched in vault/legacy/ until you confirm cleanup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                report.items.take(8).forEach { item ->
                    val status = item.skippedReason ?: "-> ${item.targetRelativePath} (${item.itemCount})"
                    Text(
                        text = "• ${item.sourceLabel}: $status",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.skippedReason != null) scheme.error else scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = {
            if (!report.alreadyMigrated) {
                Button(onClick = onExecute) { Text("Migrate safely") }
            } else {
                Button(onClick = onConfirmDeleteLegacy) { Text("Remove legacy backups") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun formatBytes(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    else -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
}

@Suppress("DEPRECATION")
internal fun promptDeviceUnlock(context: Context, onResult: (Boolean) -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val prompt = BiometricPrompt.Builder(context)
            .setTitle("Unlock Memory Vault")
            .setSubtitle("Verify your identity to access personal memories")
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                } else {
                    setDeviceCredentialAllowed(true)
                }
            }
            .build()
        prompt.authenticate(
            CancellationSignal(),
            context.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onResult(true)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onResult(false)
                }
            }
        )
    } else {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        onResult(km == null || !km.isDeviceSecure)
    }
}
