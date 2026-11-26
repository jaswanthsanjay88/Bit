package com.bit.ui.screen.home

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.bit.api.free.FreeModelCatalog
import com.bit.api.free.FreeModelDefinition
import com.bit.data.AppMode
import com.bit.models.table_schema.Model
import com.bit.models.enums.ProviderType
import com.bit.models.state.AppState
import com.bit.service.ModelDownloadService
import com.bit.state.AppStateManager
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel

enum class ModelPickerTab {
    SOVEREIGN,
    CLOUD
}

@Composable
fun DynamicActionWindow(
    chatViewModel: ChatViewModel,
    modelViewModel: LLMModelViewModel,
    loadedRagCount: Int = 0,
    enabledToolCount: Int = 0,
    isMemoryEnabled: Boolean = false,
    ttsModelLoaded: Boolean = false,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {}
) {
    val context = LocalContext.current
    val installedModels by modelViewModel.installedModels.collectAsStateWithLifecycle(initialValue = emptyList())
    val currentModelID by modelViewModel.currentModelID.collectAsStateWithLifecycle()
    val downloadStates by ModelDownloadService.downloadStates.collectAsStateWithLifecycle()
    val appState by AppStateManager.appState.collectAsStateWithLifecycle()
    val loadingModelName = (appState as? AppState.LoadingModel)?.modelName
    val appMode by modelViewModel.appMode.collectAsStateWithLifecycle()
    val haptics = com.bit.ui.theme.LocalBitHaptics.current
    val freeModels by FreeModelCatalog.modelsFlow.collectAsStateWithLifecycle()
    val isFreeSyncing by FreeModelCatalog.isSyncing.collectAsStateWithLifecycle()
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (FreeModelCatalog.needsSync() && appMode != AppMode.OFFLINE) {
            FreeModelCatalog.syncRemoteFreeModels(context)
        }
    }

    val activeFreeDef = FreeModelCatalog.find(currentModelID)
    val activeModel = installedModels.find { it.id == currentModelID }
    val isAnyModelActive = currentModelID.isNotEmpty()
    val activeModelName = activeFreeDef?.modelName ?: activeModel?.modelName ?: "No Model Active"

    var selectedPickerTab by remember(currentModelID, appMode) {
        mutableStateOf(
            if (appMode == AppMode.OFFLINE) ModelPickerTab.SOVEREIGN
            else if (installedModels.isEmpty() || activeFreeDef != null) ModelPickerTab.CLOUD
            else ModelPickerTab.SOVEREIGN
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ── Minimal Header: Active Model and Unload Button ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isAnyModelActive) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                    }
                    Text(
                        text = activeModelName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(2.dp))
                if (loadingModelName != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.6.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Loading model…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (activeFreeDef != null) {
                    Text(
                        text = "${activeFreeDef.provider} · Free Cloud Gateway",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                } else if (activeModel != null) {
                    Text(
                        text = "100% On-Device · Private",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Choose a model to start chat",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isAnyModelActive) {
                FilledTonalButton(
                    onClick = {
                        haptics.thud()
                        modelViewModel.unloadModel()
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.PlayerStop,
                        contentDescription = "Unload",
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Unload",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // ── Mode-Aware Segmented Tabs (hidden in OFFLINE mode) ──
        if (appMode != AppMode.OFFLINE) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isCloudActive = selectedPickerTab == ModelPickerTab.CLOUD
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (isCloudActive) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            )
                            .clickable {
                                haptics.selection()
                                selectedPickerTab = ModelPickerTab.CLOUD
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Cloud,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = if (isCloudActive) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Cloud Free (${freeModels.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCloudActive) FontWeight.Bold else FontWeight.Medium,
                                color = if (isCloudActive) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (isCloudActive) {
                                if (isFreeSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 1.6.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    IconButton(
                                        onClick = {
                                            haptics.action()
                                            coroutineScope.launch {
                                                FreeModelCatalog.syncRemoteFreeModels(context)
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Refresh,
                                            contentDescription = "Sync Free Models",
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val isSovereignActive = selectedPickerTab == ModelPickerTab.SOVEREIGN
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (isSovereignActive) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            )
                            .clickable {
                                haptics.selection()
                                selectedPickerTab = ModelPickerTab.SOVEREIGN
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = if (isSovereignActive) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "On-Device (${installedModels.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSovereignActive) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSovereignActive) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // ── Tab Content with Inline Download Progress ──
        AnimatedContent(
            targetState = if (appMode == AppMode.OFFLINE) ModelPickerTab.SOVEREIGN else selectedPickerTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "picker_tab_content"
        ) { currentTab ->
            when (currentTab) {
                ModelPickerTab.SOVEREIGN -> {
                    val activeDownloadsNotInInstalled = remember(downloadStates, installedModels) {
                        val installedIds = installedModels.map { it.id }.toSet()
                        downloadStates.filter { (id, state) ->
                            id !in installedIds && (state is ModelDownloadService.DownloadState.Downloading || state is ModelDownloadService.DownloadState.Extracting)
                        }
                    }

                    if (installedModels.isEmpty() && activeDownloadsNotInInstalled.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Sparkles,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                )
                                Text(
                                    text = "No Offline Models Installed",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Download compact local models from the Model Store to run 100% offline.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 350.dp)
                        ) {
                            // Active downloads not yet in installed list
                            items(activeDownloadsNotInInstalled.entries.toList(), key = { it.key }) { (modelId, dlState) ->
                                InlineDownloadingRow(
                                    modelId = modelId,
                                    dlState = dlState,
                                    onCancel = {
                                        val cancelIntent = android.content.Intent(context, ModelDownloadService::class.java).apply {
                                            action = ModelDownloadService.ACTION_CANCEL_DOWNLOAD
                                            putExtra(ModelDownloadService.EXTRA_MODEL_ID, modelId)
                                        }
                                        context.startService(cancelIntent)
                                    }
                                )
                            }

                            // Installed models
                            items(installedModels, key = { it.id }) { model ->
                                val isSelected = model.id == currentModelID
                                val isThisModelLoading = loadingModelName != null && (
                                    loadingModelName.contains(model.modelName, ignoreCase = true) ||
                                    loadingModelName.contains(model.id, ignoreCase = true) ||
                                    model.modelName.contains(loadingModelName, ignoreCase = true)
                                )
                                val dlState = downloadStates[model.id]

                                if (dlState != null && (dlState is ModelDownloadService.DownloadState.Downloading || dlState is ModelDownloadService.DownloadState.Extracting)) {
                                    InlineDownloadingRow(
                                        modelId = model.id,
                                        titleOverride = model.modelName,
                                        dlState = dlState,
                                        onCancel = {
                                            val cancelIntent = android.content.Intent(context, ModelDownloadService::class.java).apply {
                                                action = ModelDownloadService.ACTION_CANCEL_DOWNLOAD
                                                putExtra(ModelDownloadService.EXTRA_MODEL_ID, model.id)
                                            }
                                            context.startService(cancelIntent)
                                        }
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                                else Color.Transparent
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable {
                                                haptics.selection()
                                                if (isSelected) {
                                                    modelViewModel.unloadModel()
                                                } else {
                                                    modelViewModel.loadModel(model)
                                                    onModelSelectedNavigate(model)
                                                }
                                                chatViewModel.hideDynamicWindow()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = when (model.providerType) {
                                                        ProviderType.DIFFUSION -> TnIcons.Photo
                                                        ProviderType.VLM -> TnIcons.Photo
                                                        else -> TnIcons.Sparkles
                                                    },
                                                    contentDescription = null,
                                                    modifier = Modifier.size(17.dp),
                                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = model.modelName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sizeText = model.fileSize?.let {
                                                if (it >= 1_000_000_000) String.format("%.1f GB", it / 1_000_000_000.0)
                                                else "${it / 1_000_000} MB"
                                            } ?: "Installed"
                                            Text(
                                                text = "$sizeText · ${model.providerType.name} · Sovereign NPU/CPU",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        if (isThisModelLoading) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        } else if (isSelected) {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = TnIcons.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                ModelPickerTab.CLOUD -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 350.dp)
                    ) {
                        items(freeModels, key = { it.id }) { freeDef ->
                            val isSelected = currentModelID == freeDef.id ||
                                currentModelID == "free-${freeDef.id.replace('/', '-').replace(':', '-')}" ||
                                currentModelID.equals(freeDef.modelName, ignoreCase = true)

                            val isThisModelLoading = loadingModelName != null && (
                                loadingModelName.contains(freeDef.modelName, ignoreCase = true) ||
                                loadingModelName.contains(freeDef.id, ignoreCase = true)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                        else Color.Transparent
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        haptics.selection()
                                        if (isSelected) {
                                            modelViewModel.unloadModel()
                                        } else {
                                            modelViewModel.loadFreeCloudModel(freeDef)
                                        }
                                        chatViewModel.hideDynamicWindow()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = TnIcons.Cloud,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp),
                                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = freeDef.modelName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val ctxText = FreeModelCatalog.getContextLabel(freeDef)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${freeDef.provider} · $ctxText",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (freeDef.supportsTools) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            ) {
                                                Text(
                                                    text = "Tools",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (freeDef.supportsImages) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
                                            ) {
                                                Text(
                                                    text = "Vision",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isThisModelLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Check,
                                            contentDescription = "Selected",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

        // ── Bottom Action: Open Model Store ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            TextButton(
                onClick = {
                    haptics.pop()
                    chatViewModel.hideDynamicWindow()
                    onOpenModelStore()
                }
            ) {
                Icon(
                    imageVector = TnIcons.StoreFront,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Browse Model Store",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun InlineDownloadingRow(
    modelId: String,
    titleOverride: String? = null,
    dlState: ModelDownloadService.DownloadState,
    onCancel: () -> Unit
) {
    val title = titleOverride ?: com.bit.ui.components.getShortModelLabel(modelId)
    val (statusText, prog) = when (dlState) {
        is ModelDownloadService.DownloadState.Downloading -> {
            val pct = (dlState.progress * 100).toInt()
            val downloadedMb = dlState.downloadedBytes / 1_000_000.0
            val totalMb = dlState.totalBytes / 1_000_000.0
            val sizeStr = if (totalMb > 0) " %.0f/%.0f MB".format(downloadedMb, totalMb) else ""
            val speed = if (dlState.speedBytesPerSec > 0) " · %.1f MB/s".format(dlState.speedBytesPerSec / 1_000_000.0) else ""
            val eta = if (dlState.etaSeconds > 0) " · ${dlState.etaSeconds}s left" else ""
            "Downloading $pct%$sizeStr$speed$eta" to dlState.progress
        }
        is ModelDownloadService.DownloadState.Extracting -> {
            "Extracting ${dlState.extractedCount}/${dlState.totalFiles}" to (if (dlState.totalFiles > 0) dlState.extractedCount.toFloat() / dlState.totalFiles else 0f)
        }
        else -> "Processing…" to 0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            IconButton(
                onClick = onCancel,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = TnIcons.X,
                    contentDescription = "Cancel download",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        LinearProgressIndicator(
            progress = { prog },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}
