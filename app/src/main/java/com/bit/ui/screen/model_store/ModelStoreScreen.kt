package com.bit.ui.screen.model_store

import com.bit.data.AppMode

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.Surface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.bit.global.Standards
import com.bit.ui.theme.Motion
import com.bit.viewmodel.ModelStoreViewModel
import com.bit.ui.icons.TnIcons

import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width

enum class StoreTab {
    MODELS, INSTALLED, PROVIDERS, ADVANCED
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelStoreScreen(
    onNavigateBack: () -> Unit,
    llmModelViewModel: com.bit.viewmodel.LLMModelViewModel,
    viewModel: ModelStoreViewModel = hiltViewModel()
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val models by viewModel.filteredModels.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val installedModels by viewModel.installedModels.collectAsStateWithLifecycle()
    val deviceInfo by viewModel.deviceInfo.collectAsStateWithLifecycle()
    val deleteInProgress by viewModel.deleteInProgress.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    val haptics = com.bit.ui.theme.LocalBitHaptics.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                if (showSearch) {
                    SearchAppBar(searchQuery = searchQuery, onSearchQueryChange = {
                        searchQuery = it
                        viewModel.filterModels(it)
                        viewModel.setExplorerQuery(it)
                        viewModel.searchExplorerRepositories()
                    }, onCloseSearch = {
                        haptics.pop()
                        showSearch = false
                        searchQuery = ""
                        viewModel.filterModels("")
                        viewModel.setExplorerQuery("")
                    })
                } else {
                    TopAppBar(
                        title = {
                            Text(
                                "Model Store",
                                color = MaterialTheme.colorScheme.onBackground,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        navigationIcon = {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.pop()
                                    onNavigateBack()
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                )
                            ) {
                                Icon(
                                    imageVector = TnIcons.ArrowLeft,
                                    contentDescription = "Back",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        },
                        actions = {
                            if (selectedTab == StoreTab.MODELS) {
                                Row {
                                    FilledTonalIconButton(
                                        onClick = {
                                            haptics.pop()
                                            viewModel.refreshModels()
                                        },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Refresh,
                                            contentDescription = "Refresh",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilledTonalIconButton(
                                        onClick = {
                                            haptics.pop()
                                            showSearch = true
                                        },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = TnIcons.Search,
                                            contentDescription = "Search",
                                            tint = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Dynamic visible tabs based on AppMode
            val visibleTabs = remember { listOf(StoreTab.MODELS, StoreTab.INSTALLED, StoreTab.PROVIDERS, StoreTab.ADVANCED) }

            LaunchedEffect(visibleTabs) {
                if (selectedTab !in visibleTabs) {
                    viewModel.selectTab(visibleTabs.first())
                }
            }

            // Tab Content with extra bottom padding so content scrolls above dock
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 88.dp)
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        if (targetState.ordinal > initialState.ordinal) {
                            (slideInHorizontally(
                                animationSpec = tween(300, easing = Motion.EmphasizedDecelerate),
                                initialOffsetX = { (it * 0.20f).toInt() }
                            ) + fadeIn(tween(200, easing = Motion.EmphasizedDecelerate))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(250, easing = Motion.EmphasizedAccelerate),
                                targetOffsetX = { -(it * 0.12f).toInt() }
                            ) + fadeOut(tween(150, easing = Motion.EmphasizedAccelerate)))
                        } else {
                            (slideInHorizontally(
                                animationSpec = tween(300, easing = Motion.EmphasizedDecelerate),
                                initialOffsetX = { -(it * 0.20f).toInt() }
                            ) + fadeIn(tween(200, easing = Motion.EmphasizedDecelerate))) togetherWith
                            (slideOutHorizontally(
                                animationSpec = tween(250, easing = Motion.EmphasizedAccelerate),
                                targetOffsetX = { (it * 0.12f).toInt() }
                            ) + fadeOut(tween(150, easing = Motion.EmphasizedAccelerate)))
                        }
                    },
                    label = "tab_content",
                    modifier = Modifier.fillMaxSize()
                ) { tab ->
                    when (tab) {
                        StoreTab.MODELS -> ModelsTab(
                            models = models,
                            isLoading = isLoading,
                            error = error,
                            downloadStates = downloadStates,
                            installedModelIds = installedModels.map { it.id }.toSet(),
                            viewModel = viewModel,
                            onDownload = { viewModel.downloadModel(it) },
                            onCancelDownload = { modelId -> viewModel.cancelDownload(modelId) },
                            onPauseDownload = { modelId -> viewModel.pauseDownload(modelId) },
                            onResumeDownload = { modelId, modelName -> viewModel.resumeDownload(modelId, modelName) },
                            onRetry = { viewModel.refreshModels() })

                        StoreTab.INSTALLED -> InstalledModelsTab(
                            models = installedModels,
                            deleteInProgress = deleteInProgress,
                            onDelete = { viewModel.deleteModel(it) },
                            viewModel = viewModel,
                            llmModelViewModel = llmModelViewModel
                        )

                        StoreTab.PROVIDERS -> ProvidersTab(
                            viewModel = viewModel,
                            llmModelViewModel = llmModelViewModel
                        )

                        StoreTab.ADVANCED -> AdvancedTab(
                            deviceInfo = deviceInfo, viewModel = viewModel
                        )
                    }
                }
            }

                        // ── Apple-Inspired Floating Bottom Dock ──
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                ),
                shadowElevation = 10.dp,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    visibleTabs.forEach { tab ->
                        val isSelected = selectedTab == tab
                        val (title, icon) = when (tab) {
                            StoreTab.MODELS -> "Store" to TnIcons.Sparkles
                            StoreTab.INSTALLED -> "Installed" to TnIcons.CircleCheck
                            StoreTab.PROVIDERS -> "Providers" to TnIcons.Cloud
                            StoreTab.ADVANCED -> "Advanced" to TnIcons.Settings
                        }

                        val tabBg by animateColorAsState(
                            targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            else androidx.compose.ui.graphics.Color.Transparent,
                            animationSpec = tween(220),
                            label = "dock_tab_bg"
                        )
                        val tabContentColor by animateColorAsState(
                            targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = tween(220),
                            label = "dock_tab_content"
                        )

                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = tabBg,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .clickable {
                                    haptics.selection()
                                    viewModel.selectTab(tab)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = title,
                                    modifier = Modifier.size(18.dp),
                                    tint = tabContentColor
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = tabContentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
