package com.bit.ui.screen.settings

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.global.Standards
import com.bit.global.formatBytes
import com.bit.repo.AppStorageRepository
import com.bit.repo.AppStorageSnapshot
import com.bit.repo.StorageCategoryUsage
import com.bit.repo.StorageFileItem
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.Motion
import com.bit.ui.theme.extendedColors
import com.bit.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StorageManagementSection(viewModel: SettingsViewModel) {
    val snapshot by viewModel.storageSnapshot.collectAsStateWithLifecycle()
    val haptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.refreshStorage()
    }

    var inspectingCategory by remember { mutableStateOf<StorageCategoryUsage?>(null) }
    var inspectingFiles by remember { mutableStateOf<List<StorageFileItem>>(emptyList()) }
    var isLoadingFiles by remember { mutableStateOf(false) }
    var fileSearchQuery by remember { mutableStateOf("") }

    var pendingDeleteFile by remember { mutableStateOf<StorageFileItem?>(null) }
    var actionStatusMessage by remember { mutableStateOf<String?>(null) }

    fun openInspector(category: StorageCategoryUsage) {
        inspectingCategory = category
        fileSearchQuery = ""
        isLoadingFiles = true
        scope.launch {
            inspectingFiles = viewModel.listStorageCategoryFiles(category.id)
            isLoadingFiles = false
        }
    }

    val sortedCategories = remember(snapshot.categories) {
        snapshot.categories.sortedByDescending { it.bytes }
    }
    val scheme = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {

        // 1. Minimal Apple-style Storage Overview Card
        AppleStorageHeroCard(
            snapshot = snapshot,
            sortedCategories = sortedCategories,
            onRefresh = {
                haptics.action()
                viewModel.refreshStorage()
            }
        )

        // 2. Action Status Feedback Banner
        AnimatedVisibility(
            visible = actionStatusMessage != null,
            enter = Motion.Enter,
            exit = Motion.Exit
        ) {
            actionStatusMessage?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = scheme.surfaceContainerLow,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                haptics.pop()
                                actionStatusMessage = null
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(TnIcons.X, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // 3. Minimal Apple Grouped Maintenance Actions
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "RECOMMENDATIONS",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clickable {
                                haptics.action()
                                viewModel.clearTempCache { freed ->
                                    actionStatusMessage = if (freed > 0) {
                                        "Reclaimed ${formatBytes(freed)} of temporary cache"
                                    } else {
                                        "Temporary cache is already clean"
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clear temporary cache",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.primary
                            )
                            val cacheBytes = snapshot.categories.firstOrNull { it.id == AppStorageRepository.CATEGORY_CACHE }?.bytes ?: 0L
                            Text(
                                text = if (cacheBytes > 0L) "Frees up to ${formatBytes(cacheBytes)}" else "Removes prompt and image caches",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    HorizontalDivider(
                        color = scheme.outlineVariant.copy(alpha = 0.35f),
                        modifier = Modifier.padding(start = 16.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clickable {
                                haptics.action()
                                viewModel.vacuumDatabase { success ->
                                    actionStatusMessage = if (success) {
                                        "Database vacuumed and compacted"
                                    } else {
                                        "Database optimization failed"
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Optimize database",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "Reclaims unused SQLite space",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // 4. Minimal Apple Grouped Categories List
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "ON THIS DEVICE",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    sortedCategories.forEachIndexed { index, category ->
                        AppleStorageCategoryRow(
                            category = category,
                            onClick = {
                                haptics.selection()
                                openInspector(category)
                            }
                        )
                        if (index < sortedCategories.lastIndex) {
                            HorizontalDivider(
                                color = scheme.outlineVariant.copy(alpha = 0.35f),
                                modifier = Modifier.padding(start = 60.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 5. File Inspector BottomSheet
    inspectingCategory?.let { category ->
        ModalBottomSheet(
            onDismissRequest = { inspectingCategory = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = scheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = getCategoryColor(category.id).copy(alpha = 0.18f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = getCategoryIcon(category.id),
                                    contentDescription = null,
                                    tint = getCategoryColor(category.id),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurface
                            )
                            Text(
                                text = "${inspectingFiles.size} items · ${formatBytes(inspectingFiles.sumOf { it.sizeBytes })}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = {
                        haptics.pop()
                        inspectingCategory = null
                    }) {
                        Icon(TnIcons.X, contentDescription = "Close", tint = scheme.onSurfaceVariant)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Search Bar within inspector
                if (inspectingFiles.size > 3) {
                    OutlinedTextField(
                        value = fileSearchQuery,
                        onValueChange = { fileSearchQuery = it },
                        placeholder = { Text("Search", style = MaterialTheme.typography.bodyMedium) },
                        leadingIcon = { Icon(TnIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (fileSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { fileSearchQuery = "" }) {
                                    Icon(TnIcons.X, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = scheme.primary.copy(alpha = 0.5f),
                            unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.5f),
                            focusedContainerColor = scheme.surfaceContainer,
                            unfocusedContainerColor = scheme.surfaceContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                    )
                }

                val displayedFiles = remember(inspectingFiles, fileSearchQuery) {
                    if (fileSearchQuery.isBlank()) inspectingFiles
                    else inspectingFiles.filter { it.displayName.contains(fileSearchQuery, ignoreCase = true) }
                }

                if (isLoadingFiles) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), color = scheme.primary)
                    }
                } else if (displayedFiles.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (fileSearchQuery.isBlank()) "No items in this category" else "No matching items",
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = scheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp)
                        ) {
                            items(displayedFiles, key = { it.path }) { fileItem ->
                                AppleStorageFileRowItem(
                                    item = fileItem,
                                    onDelete = {
                                        haptics.action()
                                        pendingDeleteFile = fileItem
                                    }
                                )
                                HorizontalDivider(
                                    color = scheme.outlineVariant.copy(alpha = 0.3f),
                                    modifier = Modifier.padding(start = 56.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // 6. Delete Confirmation Dialog
    pendingDeleteFile?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDeleteFile = null },
            icon = {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = scheme.error,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Delete File?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to permanently delete \"${file.displayName}\" (${formatBytes(file.sizeBytes)})? This action cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val pathToDelete = file.path
                        val cat = inspectingCategory
                        pendingDeleteFile = null
                        haptics.thud()
                        viewModel.deleteStorageFile(pathToDelete) { success ->
                            if (success && cat != null) {
                                scope.launch {
                                    inspectingFiles = viewModel.listStorageCategoryFiles(cat.id)
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    haptics.pop()
                    pendingDeleteFile = null
                }) {
                    Text("Cancel")
                }
            },
            containerColor = scheme.surfaceContainerHigh,
            shape = RoundedCornerShape(24.dp)
        )
    }
}

// ── AppleStorageHeroCard ──

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppleStorageHeroCard(
    snapshot: AppStorageSnapshot,
    sortedCategories: List<StorageCategoryUsage>,
    onRefresh: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "BIT Storage",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                    Text(
                        text = if (snapshot.freeDeviceBytes > 0L) {
                            "${formatBytes(snapshot.freeDeviceBytes)} available"
                        } else {
                            "On-device storage"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = formatBytes(snapshot.totalAppBytes),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = scheme.onSurface
                    )
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(40.dp)
                    ) {
                        if (snapshot.isScanning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Refresh",
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Sleek 9dp Apple-style multi-segment bar
            AppleSegmentedStorageBar(
                categories = sortedCategories,
                totalBytes = snapshot.totalAppBytes
            )

            // Compact dot legend matching iOS Storage
            val nonEmpty = remember(sortedCategories) { sortedCategories.filter { it.bytes > 0L } }
            if (nonEmpty.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    nonEmpty.take(5).forEach { cat ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(getCategoryColor(cat.id))
                            )
                            Text(
                                text = cat.label.split(" ").first(),
                                style = MaterialTheme.typography.labelSmall,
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
private fun AppleSegmentedStorageBar(
    categories: List<StorageCategoryUsage>,
    totalBytes: Long
) {
    val scheme = MaterialTheme.colorScheme
    val nonZero = remember(categories) { categories.filter { it.bytes > 0L } }
    val total = if (totalBytes > 0L) totalBytes.toFloat() else 1f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.surfaceContainerHighest),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (nonZero.isEmpty() || totalBytes <= 0L) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scheme.surfaceContainerHighest)
            )
        } else {
            nonZero.forEach { category ->
                val weight = (category.bytes.toFloat() / total).coerceAtLeast(0.025f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(getCategoryColor(category.id))
                )
            }
        }
    }
}

@Composable
private fun AppleStorageCategoryRow(
    category: StorageCategoryUsage,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = getCategoryColor(category.id).copy(alpha = 0.16f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = getCategoryIcon(category.id),
                    contentDescription = null,
                    tint = getCategoryColor(category.id),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = category.label,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (category.fileCount > 0) "${category.fileCount} items" else "Empty",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = formatBytes(category.bytes),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "Inspect",
                tint = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun AppleStorageFileRowItem(
    item: StorageFileItem,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val ext = item.displayName.substringAfterLast('.', "FILE").uppercase().take(4)
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = scheme.primaryContainer.copy(alpha = 0.5f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = ext,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${formatBytes(item.sizeBytes)} · ${DateFormat.format("MMM dd, yyyy", Date(item.lastModified))}",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = scheme.onSurfaceVariant
            )
        }

        if (item.isDeletable) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete",
                    tint = scheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ── Color & Icon Helpers ──

private fun getCategoryIcon(id: String): ImageVector {
    return when (id) {
        AppStorageRepository.CATEGORY_MODELS -> Icons.Rounded.SmartToy
        AppStorageRepository.CATEGORY_VOICE -> Icons.Rounded.RecordVoiceOver
        AppStorageRepository.CATEGORY_WORKSPACE -> Icons.Rounded.Terminal
        AppStorageRepository.CATEGORY_SKILLS -> Icons.Rounded.Build
        AppStorageRepository.CATEGORY_VAULT -> Icons.Rounded.Memory
        AppStorageRepository.CATEGORY_RAGS -> Icons.AutoMirrored.Rounded.MenuBook
        AppStorageRepository.CATEGORY_DATABASE -> Icons.Rounded.Dataset
        AppStorageRepository.CATEGORY_CACHE -> Icons.Rounded.DeleteSweep
        else -> Icons.Rounded.Folder
    }
}

@Composable
private fun getCategoryColor(id: String): Color {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    return when (id) {
        AppStorageRepository.CATEGORY_MODELS -> scheme.primary
        AppStorageRepository.CATEGORY_VOICE -> ext.positive
        AppStorageRepository.CATEGORY_WORKSPACE -> scheme.tertiary
        AppStorageRepository.CATEGORY_SKILLS -> scheme.secondary
        AppStorageRepository.CATEGORY_VAULT -> ext.warning
        AppStorageRepository.CATEGORY_RAGS -> scheme.primary.copy(alpha = 0.72f)
        AppStorageRepository.CATEGORY_DATABASE -> scheme.secondary.copy(alpha = 0.78f)
        AppStorageRepository.CATEGORY_CACHE -> scheme.error
        else -> scheme.outline
    }
}
