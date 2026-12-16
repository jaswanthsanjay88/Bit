package com.bit.ui.screen.home

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.api.free.FreeModelCatalog
import com.bit.data.AppMode
import com.bit.local.AppRuntimeModePolicy
import com.bit.models.state.AppState
import com.bit.models.table_schema.Model
import com.bit.service.ModelDownloadService
import com.bit.state.AppStateManager
import com.bit.ui.components.BitSearchField
import com.bit.ui.components.DesignTokens
import com.bit.ui.components.ExpressiveDropdownMenu
import com.bit.ui.components.ExpressiveDropdownMenuItem
import com.bit.ui.components.GlassElevation
import com.bit.ui.components.GlassSurface
import com.bit.ui.components.LiquidGlassTokens
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.getShortModelLabel
import com.bit.ui.composer.ComposerMotion
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.BitShapeScale
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.Motion
import com.bit.ui.theme.Spacing
import com.bit.viewmodel.ChatViewModel
import com.bit.viewmodel.LLMModelViewModel
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class ModelPickerTab {
    SOVEREIGN,
    CLOUD
}

enum class ModelSheetDetent {
    Half,
    Full
}

/**
 * In-screen overlay hosting the Model selector sheet cleanly inside [HomeScreen]'s
 * single Activity window so keyboard animations, drag/nested-scroll detents, composer handoff,
 * back navigation, and status-bar clearances remain continuous without Dialog flashes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelPickerSheetOverlay(
    visible: Boolean,
    isDrawerOpen: Boolean,
    chatViewModel: ChatViewModel,
    modelViewModel: LLMModelViewModel,
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {}
) {
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val haptics = LocalBitHaptics.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val openProgress = remember { Animatable(0f) }
    val detentFraction = remember { Animatable(0f) } // 0f = Half, 1f = Full
    val dismissOffsetPx = remember { Animatable(0f) }

    var isSearchFocused by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentDetent by remember { mutableStateOf(ModelSheetDetent.Half) }
    var detentBeforeIme by remember { mutableStateOf<ModelSheetDetent?>(null) }
    var wasImeOpen by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(visible, reduceMotion) {
        if (visible) {
            if (openProgress.value < 0.02f) {
                currentDetent = ModelSheetDetent.Half
                detentBeforeIme = null
                wasImeOpen = false
                detentFraction.snapTo(0f)
                dismissOffsetPx.snapTo(0f)
            }
            if (reduceMotion) {
                openProgress.snapTo(1f)
            } else {
                openProgress.animateTo(1f, ComposerMotion.ExpandSpring)
            }
        } else {
            if (isSearchFocused) {
                focusManager.clearFocus(force = true)
            }
            keyboardController?.hide()
            if (openProgress.value > 0f) {
                if (reduceMotion) {
                    openProgress.snapTo(0f)
                } else {
                    openProgress.animateTo(0f, ComposerMotion.CollapseSpring)
                }
            }
            dismissOffsetPx.snapTo(0f)
            detentFraction.snapTo(0f)
            currentDetent = ModelSheetDetent.Half
            detentBeforeIme = null
            wasImeOpen = false
            searchQuery = ""
        }
    }

    if (!visible && openProgress.value <= 0.004f) {
        return
    }

    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()
    val isImeOpen = imeBottomPx > navBarBottomPx + with(density) { Spacing.xxl.toPx() }
    val bottomContentInsetPx = maxOf(navBarBottomPx, imeBottomPx)

    // Back closes keyboard/Search focus first, then closes the sheet.
    BackHandler(enabled = visible && !isDrawerOpen) {
        if (isImeOpen || isSearchFocused) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        } else {
            chatViewModel.hideDynamicWindow()
        }
    }

    // Preserve pre-keyboard detent deterministically when IME opens & closes.
    LaunchedEffect(isImeOpen, visible) {
        if (!visible) return@LaunchedEffect
        if (isImeOpen && !wasImeOpen) {
            detentBeforeIme = currentDetent
            wasImeOpen = true
        } else if (!isImeOpen && wasImeOpen) {
            wasImeOpen = false
            val restore = detentBeforeIme ?: ModelSheetDetent.Half
            detentBeforeIme = null
            currentDetent = restore
            val targetFraction = if (restore == ModelSheetDetent.Full) 1f else 0f
            if (reduceMotion) {
                detentFraction.snapTo(targetFraction)
            } else {
                detentFraction.animateTo(targetFraction, Motion.content())
            }
        }
    }

    val requestCloseSheet: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        chatViewModel.hideDynamicWindow()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(40f)
    ) {
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val topSafeCapPx = statusBarTopPx + with(density) { Spacing.sm.toPx() }

        val fullContentHeightPx = (containerHeightPx - topSafeCapPx - navBarBottomPx)
            .coerceAtLeast(with(density) { 360.dp.toPx() })
        val halfContentHeightPx = (fullContentHeightPx * 0.65f)
            .coerceAtLeast(with(density) { 430.dp.toPx() })
            .coerceAtMost(fullContentHeightPx)
        val maxContentAboveInsetsPx = (containerHeightPx - topSafeCapPx - bottomContentInsetPx)
            .coerceAtLeast(with(density) { 216.dp.toPx() })

        val rawContentHeightPx = lerp(halfContentHeightPx, fullContentHeightPx, detentFraction.value)
        val effectiveContentHeightPx = rawContentHeightPx.coerceAtMost(maxContentAboveInsetsPx)
        val totalSheetHeightPx = bottomContentInsetPx + effectiveContentHeightPx
        val detentRangePx = (fullContentHeightPx - halfContentHeightPx).coerceAtLeast(1f)
        val dismissThresholdPx = minOf(
            with(density) { 120.dp.toPx() },
            halfContentHeightPx * 0.28f
        )

        val applyDragDelta: (Float) -> Unit = { dy ->
            scope.launch {
                var remaining = dy
                if (remaining < 0f) {
                    // Dragging upward: absorb any dismiss translation first, then expand Half -> Full.
                    if (dismissOffsetPx.value > 0f) {
                        val absorb = minOf(dismissOffsetPx.value, -remaining)
                        dismissOffsetPx.snapTo((dismissOffsetPx.value - absorb).coerceAtLeast(0f))
                        remaining += absorb
                    }
                    if (remaining < 0f && rawContentHeightPx < maxContentAboveInsetsPx + 0.5f) {
                        val nextFrac = (detentFraction.value + (-remaining / detentRangePx)).coerceIn(0f, 1f)
                        detentFraction.snapTo(nextFrac)
                    }
                } else if (remaining > 0f) {
                    // Dragging downward: collapse Full -> Half first, then pull down to dismiss.
                    if (detentFraction.value > 0f) {
                        val maxPullPx = detentFraction.value * detentRangePx
                        val absorb = minOf(maxPullPx, remaining)
                        detentFraction.snapTo((detentFraction.value - (absorb / detentRangePx)).coerceIn(0f, 1f))
                        remaining -= absorb
                    }
                    if (remaining > 0f) {
                        dismissOffsetPx.snapTo((dismissOffsetPx.value + remaining).coerceAtLeast(0f))
                    }
                }
            }
        }

        val settleSheetDrag: (Float) -> Unit = { velocityY ->
            scope.launch {
                val curDismiss = dismissOffsetPx.value
                val curFrac = detentFraction.value
                if (curDismiss > 0f) {
                    if (curDismiss >= dismissThresholdPx || velocityY > 850f) {
                        haptics.selection()
                        requestCloseSheet()
                    } else {
                        if (reduceMotion) {
                            dismissOffsetPx.snapTo(0f)
                        } else {
                            dismissOffsetPx.animateTo(
                                targetValue = 0f,
                                animationSpec = Motion.content(),
                                initialVelocity = velocityY
                            )
                        }
                    }
                } else {
                    val targetDetent = when {
                        velocityY < -550f -> ModelSheetDetent.Full
                        velocityY > 550f -> ModelSheetDetent.Half
                        curFrac >= 0.45f -> ModelSheetDetent.Full
                        else -> ModelSheetDetent.Half
                    }
                    if (targetDetent != currentDetent) {
                        haptics.selection()
                    }
                    currentDetent = targetDetent
                    val targetFrac = if (targetDetent == ModelSheetDetent.Full) 1f else 0f
                    if (reduceMotion) {
                        detentFraction.snapTo(targetFrac)
                    } else {
                        detentFraction.animateTo(targetFrac, Motion.content())
                    }
                }
            }
        }

        // Scrim (strictly proportional to openProgress & drag dismiss; zero blur on Home)
        val scrimMaxAlpha = if (isDark) 0.50f else 0.34f
        val scrimDismissFade = if (dismissOffsetPx.value > 0f) {
            (1f - (dismissOffsetPx.value / (totalSheetHeightPx * 0.65f).coerceAtLeast(1f))).coerceIn(0f, 1f)
        } else 1f
        val effectiveScrimAlpha = (openProgress.value * scrimDismissFade * scrimMaxAlpha).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (effectiveScrimAlpha > 0.002f) {
                        drawRect(color = scheme.scrim.copy(alpha = effectiveScrimAlpha))
                    }
                }
                .then(
                    if (visible) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = "Close model sheet",
                            onClick = requestCloseSheet
                        )
                    } else Modifier
                )
        )

        val latestApplyDrag by rememberUpdatedState(applyDragDelta)
        val latestSettleDrag by rememberUpdatedState(settleSheetDrag)

        val sheetHeightDp = with(density) { totalSheetHeightPx.toDp() }
        val bottomInsetDp = with(density) { bottomContentInsetPx.toDp() }
        val sheetBg = scheme.surfaceContainerLow

        Surface(
            shape = DesignTokens.ShapeSheetTop,
            color = sheetBg,
            contentColor = scheme.onSurface,
            tonalElevation = 0.dp,
            shadowElevation = if (isDark) 0.dp else 12.dp,
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.32f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeightDp)
                .graphicsLayer {
                    val hideTravelPx = (totalSheetHeightPx * (1f - openProgress.value)).coerceAtLeast(0f)
                    translationY = hideTravelPx + dismissOffsetPx.value.coerceAtLeast(0f)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // Consume taps inside sheet so scrim doesn't trigger
                )
        ) {
            DynamicActionWindow(
                chatViewModel = chatViewModel,
                modelViewModel = modelViewModel,
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                searchFocusRequester = searchFocusRequester,
                onSearchFocusChanged = { isSearchFocused = it },
                bottomInsetPadding = bottomInsetDp,
                isImeOpen = isImeOpen,
                canExpandDetent = {
                    detentFraction.value < 0.999f && rawContentHeightPx < maxContentAboveInsetsPx - 2f
                },
                isDismissingSheet = { dismissOffsetPx.value > 0f },
                isSheetMidFraction = { detentFraction.value in 0.001f..0.999f },
                onSheetDragDelta = { latestApplyDrag(it) },
                onSheetDragEnd = { latestSettleDrag(it) },
                onDismissSheet = requestCloseSheet,
                onModelSelectedNavigate = onModelSelectedNavigate,
                onOpenModelStore = onOpenModelStore
            )
        }
    }
}

/**
 * Cursor-structured Model picker content styled strictly with BIT theme tokens and shared
 * components (`BitSearchField`, `GlassSurface`, `ExpressiveDropdownMenu`).
 */
@Composable
fun DynamicActionWindow(
    chatViewModel: ChatViewModel,
    modelViewModel: LLMModelViewModel,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    searchFocusRequester: FocusRequester = remember { FocusRequester() },
    onSearchFocusChanged: (Boolean) -> Unit = {},
    bottomInsetPadding: Dp = 0.dp,
    isImeOpen: Boolean = false,
    canExpandDetent: () -> Boolean = { false },
    isDismissingSheet: () -> Boolean = { false },
    isSheetMidFraction: () -> Boolean = { false },
    onSheetDragDelta: (Float) -> Unit = {},
    onSheetDragEnd: (Float) -> Unit = {},
    onDismissSheet: () -> Unit = { chatViewModel.hideDynamicWindow() },
    onModelSelectedNavigate: (Model) -> Unit = {},
    onOpenModelStore: () -> Unit = {}
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val haptics = LocalBitHaptics.current
    val platformHaptic = LocalHapticFeedback.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val density = LocalDensity.current

    val installedModels by modelViewModel.installedModels.collectAsStateWithLifecycle(initialValue = emptyList())
    val currentModelID by modelViewModel.currentModelID.collectAsStateWithLifecycle()
    val downloadStates by ModelDownloadService.downloadStates.collectAsStateWithLifecycle()
    val appState by AppStateManager.appState.collectAsStateWithLifecycle()
    val loadingModelName = (appState as? AppState.LoadingModel)?.modelName
    val appMode by modelViewModel.appMode.collectAsStateWithLifecycle()
    val freeModels by FreeModelCatalog.modelsFlow.collectAsStateWithLifecycle()
    val isFreeSyncing by FreeModelCatalog.isSyncing.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (FreeModelCatalog.needsSync() && AppRuntimeModePolicy.capabilitiesFor(appMode).allowsCloudModels) {
            FreeModelCatalog.syncRemoteFreeModels(context)
        }
    }

    val activeFreeDef = FreeModelCatalog.find(currentModelID)
    val activeModel = installedModels.find { it.id == currentModelID }
    val isAnyModelActive = currentModelID.isNotEmpty()
    val activeModelName = activeFreeDef?.modelName ?: activeModel?.modelName ?: ""
    val activeModelTag = remember(activeFreeDef, activeModel, loadingModelName) {
        when {
            loadingModelName != null -> "Loading…"
            activeFreeDef != null -> {
                val ctx = FreeModelCatalog.getContextLabel(activeFreeDef)
                if (activeFreeDef.supportsTools) "Free · $ctx" else ctx
            }
            activeModel != null -> "On-device · ${activeModel.providerType.name}"
            else -> ""
        }
    }

    var selectedPickerTab by remember(currentModelID, appMode) {
        mutableStateOf(
            if (AppRuntimeModePolicy.isOfflineOnly(appMode)) ModelPickerTab.SOVEREIGN
            else if (installedModels.isEmpty() || activeFreeDef != null) ModelPickerTab.CLOUD
            else ModelPickerTab.SOVEREIGN
        )
    }

    val effectiveTab = if (appMode == AppMode.OFFLINE) ModelPickerTab.SOVEREIGN else selectedPickerTab
    val slideDistancePx = with(density) { Spacing.smMd.roundToPx() }

    val cloudListState = rememberLazyListState()
    val sovereignListState = rememberLazyListState()
    val activeListState = if (effectiveTab == ModelPickerTab.CLOUD) cloudListState else sovereignListState

    val sheetBg = scheme.surfaceContainerLow
    val primaryText = scheme.onSurface
    val secondaryText = scheme.onSurfaceVariant
    val hairlineColor = scheme.outlineVariant.copy(alpha = 0.45f)

    val sheetBackdrop = rememberLayerBackdrop {
        drawRect(sheetBg)
        drawContent()
    }

    val filteredFreeModels = remember(freeModels, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) freeModels
        else freeModels.filter {
            it.modelName.contains(q, ignoreCase = true) || it.provider.contains(q, ignoreCase = true)
        }
    }
    val filteredInstalledModels = remember(installedModels, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) installedModels
        else installedModels.filter {
            it.modelName.contains(q, ignoreCase = true) || it.providerType.name.contains(q, ignoreCase = true)
        }
    }

    val latestDragDelta by rememberUpdatedState(onSheetDragDelta)
    val latestDragEnd by rememberUpdatedState(onSheetDragEnd)
    val latestCanExpand by rememberUpdatedState(canExpandDetent)
    val latestIsDismissing by rememberUpdatedState(isDismissingSheet)
    val latestIsMid by rememberUpdatedState(isSheetMidFraction)

    val listNestedScroll = remember(activeListState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                if (dy < 0f && latestCanExpand()) {
                    latestDragDelta(dy)
                    return Offset(0f, dy)
                }
                val atListTop = activeListState.firstVisibleItemIndex == 0 &&
                    activeListState.firstVisibleItemScrollOffset == 0
                if (dy > 0f && (atListTop || latestIsDismissing())) {
                    latestDragDelta(dy)
                    return Offset(0f, dy)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    latestDragDelta(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (latestIsDismissing() || latestIsMid()) {
                    latestDragEnd(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (latestIsDismissing() || latestIsMid()) {
                    latestDragEnd(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    val chromeDragModifier = Modifier.pointerInput(Unit) {
        val tracker = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { tracker.resetTracking() },
            onVerticalDrag = { change, dragAmount ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                latestDragDelta(dragAmount)
            },
            onDragCancel = {
                latestDragEnd(0f)
            },
            onDragEnd = {
                latestDragEnd(tracker.calculateVelocity().y)
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.screen)
                .padding(bottom = bottomInsetPadding + if (isImeOpen) Spacing.sm else Spacing.smMd),
            verticalArrangement = Arrangement.spacedBy(if (isImeOpen) Spacing.sm else Spacing.smMd)
        ) {
            // Fixed Non-Scrolling Top Zone: Drag Handle + Header (`X`, `"Model"`, Refresh)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(chromeDragModifier),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.sm, bottom = Spacing.xs),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(scheme.outlineVariant.copy(alpha = 0.72f))
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                ) {
                    val chromeButtonOverlay = scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.80f else 0.90f)
                    val chromeRim = scheme.outlineVariant.copy(alpha = 0.55f)

                    CompositionLocalProvider(LocalBackdrop provides sheetBackdrop) {
                        GlassSurface(
                            shape = CircleShape,
                            backdrop = sheetBackdrop,
                            interactive = true,
                            onClick = {
                                platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                haptics.selection()
                                onDismissSheet()
                            },
                            elevation = GlassElevation.Low,
                            blurRadius = LiquidGlassTokens.SmallControlBlurRadius,
                            refractionHeight = 10.dp,
                            refractionAmount = 20.dp,
                            surfaceOverlay = chromeButtonOverlay,
                            opaqueFallbackColor = scheme.surfaceContainerHigh,
                            rimStrokeWidth = 0.5.dp,
                            rimStrokeColor = chromeRim,
                            modifier = Modifier
                                .size(38.dp)
                                .align(Alignment.CenterStart)
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TnIcons.X,
                                    contentDescription = "Close model sheet",
                                    tint = primaryText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Text(
                            text = "Model",
                            style = MaterialTheme.typography.titleMedium,
                            color = primaryText,
                            modifier = Modifier.align(Alignment.Center)
                        )

                        if (appMode != AppMode.OFFLINE) {
                            GlassSurface(
                                shape = CircleShape,
                                backdrop = sheetBackdrop,
                                interactive = !isFreeSyncing,
                                onClick = {
                                    if (!isFreeSyncing) {
                                        platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        haptics.action()
                                        coroutineScope.launch {
                                            FreeModelCatalog.syncRemoteFreeModels(context)
                                        }
                                    }
                                },
                                elevation = GlassElevation.Low,
                                blurRadius = LiquidGlassTokens.SmallControlBlurRadius,
                                refractionHeight = 10.dp,
                                refractionAmount = 20.dp,
                                surfaceOverlay = chromeButtonOverlay,
                                opaqueFallbackColor = scheme.surfaceContainerHigh,
                                rimStrokeWidth = 0.5.dp,
                                rimStrokeColor = chromeRim,
                                modifier = Modifier
                                    .size(38.dp)
                                    .align(Alignment.CenterEnd)
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    if (isFreeSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(15.dp),
                                            strokeWidth = 1.6.dp,
                                            color = secondaryText
                                        )
                                    } else {
                                        Icon(
                                            imageVector = TnIcons.Refresh,
                                            contentDescription = "Refresh free models",
                                            tint = primaryText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Capsule Search Pill (shared BitSearchField with focus + clear hooks)
            BitSearchField(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = "Search",
                focusRequester = searchFocusRequester,
                onFocusChanged = onSearchFocusChanged,
                onClear = { onSearchQueryChange("") }
            )

            // Segmented Switcher (Cloud / On-Device)
            if (appMode != AppMode.OFFLINE) {
                PickerSegmentedControl(
                    selectedTab = selectedPickerTab,
                    cloudCount = filteredFreeModels.size,
                    localCount = filteredInstalledModels.size,
                    onSelectTab = { tab ->
                        platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        haptics.selection()
                        selectedPickerTab = tab
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Scrolling Model List captured into sheetBackdrop for header/footer glass chrome
            CompositionLocalProvider(LocalBackdrop provides null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .layerBackdrop(sheetBackdrop)
                        .clipToBounds()
                        .nestedScroll(listNestedScroll)
                ) {
                    AnimatedContent(
                        targetState = effectiveTab,
                        contentKey = { it },
                        transitionSpec = {
                            if (reduceMotion) {
                                fadeIn(tween(80)) togetherWith fadeOut(tween(60))
                            } else {
                                val direction = if (targetState == ModelPickerTab.SOVEREIGN) 1 else -1
                                (fadeIn(tween(150, delayMillis = 45, easing = FastOutSlowInEasing)) +
                                    slideInHorizontally(tween(180, delayMillis = 45, easing = FastOutSlowInEasing)) {
                                        slideDistancePx * direction
                                    })
                                    .togetherWith(
                                        fadeOut(tween(75)) +
                                            slideOutHorizontally(tween(110)) { -slideDistancePx * direction }
                                    )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "picker_tab_content"
                    ) { currentTab ->
                        key(currentTab) {
                            when (currentTab) {
                                ModelPickerTab.SOVEREIGN -> {
                                    val activeDownloadsNotInInstalled = remember(downloadStates, installedModels) {
                                        val installedIds = installedModels.map { it.id }.toSet()
                                        downloadStates.filter { (id, state) ->
                                            id !in installedIds &&
                                                (state is ModelDownloadService.DownloadState.Downloading ||
                                                    state is ModelDownloadService.DownloadState.Extracting)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(sheetBg)
                                    ) {
                                        val pendingList = activeDownloadsNotInInstalled.entries.toList()
                                        val otherInstalled = if (searchQuery.isBlank() && activeModel != null) {
                                            filteredInstalledModels.filter { it.id != activeModel.id }
                                        } else {
                                            filteredInstalledModels
                                        }

                                        if (otherInstalled.isEmpty() && pendingList.isEmpty() && !isAnyModelActive && loadingModelName == null) {
                                            EmptyPickerState(
                                                title = if (searchQuery.isNotBlank()) "No Matching Local Models" else "No On-Device Models",
                                                subtitle = if (searchQuery.isNotBlank()) {
                                                    "Try another search query."
                                                } else {
                                                    "Download compact local models from the Model Store to run offline."
                                                },
                                                primaryText = primaryText,
                                                secondaryText = secondaryText
                                            )
                                        } else {
                                            LazyColumn(
                                                state = sovereignListState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .softScrollEdgeFade(sovereignListState),
                                                contentPadding = PaddingValues(top = Spacing.xs, bottom = Spacing.smMd)
                                            ) {
                                                if (searchQuery.isBlank() && (isAnyModelActive || loadingModelName != null)) {
                                                    item(key = "sovereign_active_header") {
                                                        SectionLabel(text = "Active", color = secondaryText)
                                                    }
                                                    item(key = "sovereign_active_row") {
                                                        val activeLoading = loadingModelName != null
                                                        val displayName = loadingModelName ?: activeModelName
                                                        CursorModelRow(
                                                            title = displayName,
                                                            tag = activeModelTag,
                                                            isSelected = !activeLoading,
                                                            isLoading = activeLoading,
                                                            showDivider = otherInstalled.isNotEmpty() || pendingList.isNotEmpty(),
                                                            dividerColor = hairlineColor,
                                                            primaryText = primaryText,
                                                            secondaryText = secondaryText,
                                                            onClick = {
                                                                if (activeModel != null) {
                                                                    platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                    haptics.selection()
                                                                    onDismissSheet()
                                                                }
                                                            },
                                                            onUnload = {
                                                                haptics.thud()
                                                                modelViewModel.unloadModel()
                                                            },
                                                            onOpenStore = {
                                                                onDismissSheet()
                                                                onOpenModelStore()
                                                            }
                                                        )
                                                    }
                                                }

                                                if (pendingList.isNotEmpty() || otherInstalled.isNotEmpty()) {
                                                    item(key = "sovereign_more_header") {
                                                        SectionLabel(
                                                            text = if (searchQuery.isNotBlank()) "Results" else "More",
                                                            color = secondaryText,
                                                            topPadding = if (searchQuery.isBlank() && isAnyModelActive) Spacing.smMd else Spacing.xs
                                                        )
                                                    }
                                                }

                                                itemsIndexed(
                                                    items = pendingList,
                                                    key = { _, entry -> "sovereign_dl_${entry.key}" }
                                                ) { idx, (modelId, dlState) ->
                                                    InlineDownloadingRow(
                                                        modelId = modelId,
                                                        dlState = dlState,
                                                        showDivider = idx < pendingList.lastIndex || otherInstalled.isNotEmpty(),
                                                        dividerColor = hairlineColor,
                                                        primaryText = primaryText,
                                                        onCancel = {
                                                            val cancelIntent = Intent(context, ModelDownloadService::class.java).apply {
                                                                action = ModelDownloadService.ACTION_CANCEL_DOWNLOAD
                                                                putExtra(ModelDownloadService.EXTRA_MODEL_ID, modelId)
                                                            }
                                                            context.startService(cancelIntent)
                                                        }
                                                    )
                                                }

                                                itemsIndexed(
                                                    items = otherInstalled,
                                                    key = { _, model -> "sovereign_${model.id}" }
                                                ) { idx, model ->
                                                    val isSelected = model.id == currentModelID
                                                    val isThisModelLoading = loadingModelName != null && (
                                                        loadingModelName.contains(model.modelName, ignoreCase = true) ||
                                                            loadingModelName.contains(model.id, ignoreCase = true) ||
                                                            model.modelName.contains(loadingModelName, ignoreCase = true)
                                                        )
                                                    val dlState = downloadStates[model.id]
                                                    val showDivider = idx < otherInstalled.lastIndex

                                                    if (dlState != null &&
                                                        (dlState is ModelDownloadService.DownloadState.Downloading ||
                                                            dlState is ModelDownloadService.DownloadState.Extracting)
                                                    ) {
                                                        InlineDownloadingRow(
                                                            modelId = model.id,
                                                            titleOverride = model.modelName,
                                                            dlState = dlState,
                                                            showDivider = showDivider,
                                                            dividerColor = hairlineColor,
                                                            primaryText = primaryText,
                                                            onCancel = {
                                                                val cancelIntent = Intent(context, ModelDownloadService::class.java).apply {
                                                                    action = ModelDownloadService.ACTION_CANCEL_DOWNLOAD
                                                                    putExtra(ModelDownloadService.EXTRA_MODEL_ID, model.id)
                                                                }
                                                                context.startService(cancelIntent)
                                                            }
                                                        )
                                                    } else {
                                                        val sizeText = model.fileSize?.let {
                                                            if (it >= 1_000_000_000) String.format("%.1f GB", it / 1_000_000_000.0)
                                                            else "${it / 1_000_000} MB"
                                                        } ?: "On-device"
                                                        CursorModelRow(
                                                            title = model.modelName,
                                                            tag = "$sizeText · ${model.providerType.name}",
                                                            isSelected = isSelected,
                                                            isLoading = isThisModelLoading,
                                                            showDivider = showDivider,
                                                            dividerColor = hairlineColor,
                                                            primaryText = primaryText,
                                                            secondaryText = secondaryText,
                                                            onClick = {
                                                                platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                haptics.selection()
                                                                if (isSelected) {
                                                                    modelViewModel.unloadModel()
                                                                } else {
                                                                    modelViewModel.loadModel(model)
                                                                    onModelSelectedNavigate(model)
                                                                }
                                                                onDismissSheet()
                                                            },
                                                            onUnload = if (isSelected) {
                                                                {
                                                                    haptics.thud()
                                                                    modelViewModel.unloadModel()
                                                                }
                                                            } else null,
                                                            onOpenStore = {
                                                                onDismissSheet()
                                                                onOpenModelStore()
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                ModelPickerTab.CLOUD -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(sheetBg)
                                    ) {
                                        val otherCloud = if (searchQuery.isBlank() && activeFreeDef != null) {
                                            filteredFreeModels.filter { it.id != activeFreeDef.id }
                                        } else {
                                            filteredFreeModels
                                        }

                                        if (otherCloud.isEmpty() && !isAnyModelActive && loadingModelName == null) {
                                            EmptyPickerState(
                                                title = when {
                                                    searchQuery.isNotBlank() -> "No Matching Cloud Models"
                                                    isFreeSyncing -> "Syncing Cloud Models…"
                                                    else -> "No Cloud Models Available"
                                                },
                                                subtitle = if (searchQuery.isNotBlank()) {
                                                    "Try another search query."
                                                } else {
                                                    "Tap Refresh in the top right to fetch free gateway models."
                                                },
                                                primaryText = primaryText,
                                                secondaryText = secondaryText
                                            )
                                        } else {
                                            LazyColumn(
                                                state = cloudListState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .softScrollEdgeFade(cloudListState),
                                                contentPadding = PaddingValues(top = Spacing.xs, bottom = Spacing.smMd)
                                            ) {
                                                if (searchQuery.isBlank() && (isAnyModelActive || loadingModelName != null)) {
                                                    item(key = "cloud_active_header") {
                                                        SectionLabel(text = "Active", color = secondaryText)
                                                    }
                                                    item(key = "cloud_active_row") {
                                                        val activeLoading = loadingModelName != null
                                                        val displayName = loadingModelName ?: activeModelName
                                                        CursorModelRow(
                                                            title = displayName,
                                                            tag = activeModelTag,
                                                            isSelected = !activeLoading,
                                                            isLoading = activeLoading,
                                                            showDivider = otherCloud.isNotEmpty(),
                                                            dividerColor = hairlineColor,
                                                            primaryText = primaryText,
                                                            secondaryText = secondaryText,
                                                            onClick = {
                                                                platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                haptics.selection()
                                                                onDismissSheet()
                                                            },
                                                            onUnload = {
                                                                haptics.thud()
                                                                modelViewModel.unloadModel()
                                                            },
                                                            onOpenStore = {
                                                                onDismissSheet()
                                                                onOpenModelStore()
                                                            }
                                                        )
                                                    }
                                                }

                                                if (otherCloud.isNotEmpty()) {
                                                    item(key = "cloud_more_header") {
                                                        SectionLabel(
                                                            text = if (searchQuery.isNotBlank()) "Results" else "More",
                                                            color = secondaryText,
                                                            topPadding = if (searchQuery.isBlank() && (isAnyModelActive || loadingModelName != null)) Spacing.smMd else Spacing.xs
                                                        )
                                                    }
                                                }

                                                itemsIndexed(
                                                    items = otherCloud,
                                                    key = { _, freeDef -> "cloud_${freeDef.id}" }
                                                ) { idx, freeDef ->
                                                    val isSelected = currentModelID == freeDef.id ||
                                                        currentModelID == "free-${freeDef.id.replace('/', '-').replace(':', '-')}" ||
                                                        currentModelID.equals(freeDef.modelName, ignoreCase = true)
                                                    val isThisModelLoading = loadingModelName != null && (
                                                        loadingModelName.contains(freeDef.modelName, ignoreCase = true) ||
                                                            loadingModelName.contains(freeDef.id, ignoreCase = true)
                                                        )
                                                    val ctxText = FreeModelCatalog.getContextLabel(freeDef)
                                                    val meta = buildString {
                                                        append(ctxText)
                                                        if (freeDef.supportsTools) append(" · Tools")
                                                        if (freeDef.supportsImages) append(" · Vision")
                                                    }

                                                    CursorModelRow(
                                                        title = freeDef.modelName,
                                                        tag = meta,
                                                        isSelected = isSelected,
                                                        isLoading = isThisModelLoading,
                                                        showDivider = idx < otherCloud.lastIndex,
                                                        dividerColor = hairlineColor,
                                                        primaryText = primaryText,
                                                        secondaryText = secondaryText,
                                                        onClick = {
                                                            platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            haptics.selection()
                                                            if (isSelected) {
                                                                modelViewModel.unloadModel()
                                                            } else {
                                                                modelViewModel.loadFreeCloudModel(freeDef)
                                                            }
                                                            onDismissSheet()
                                                        },
                                                        onUnload = if (isSelected) {
                                                            {
                                                                haptics.thud()
                                                                modelViewModel.unloadModel()
                                                            }
                                                        } else null,
                                                        onOpenStore = {
                                                            onDismissSheet()
                                                            onOpenModelStore()
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Pinned Bottom Glass "Browse Model Store" Capsule Button
            CompositionLocalProvider(LocalBackdrop provides sheetBackdrop) {
                val footerOverlay = scheme.primary.copy(alpha = 0.14f)
                val footerOpaqueBg = footerOverlay.compositeOver(scheme.surfaceContainerHigh)
                GlassSurface(
                    shape = CircleShape,
                    backdrop = sheetBackdrop,
                    interactive = true,
                    onClick = {
                        platformHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        haptics.pop()
                        onDismissSheet()
                        onOpenModelStore()
                    },
                    elevation = GlassElevation.Low,
                    blurRadius = LiquidGlassTokens.SmallControlBlurRadius,
                    refractionHeight = LiquidGlassTokens.SmallRefractionHeight,
                    refractionAmount = LiquidGlassTokens.SmallRefractionAmount,
                    surfaceOverlay = footerOverlay,
                    opaqueFallbackColor = footerOpaqueBg,
                    pressScaleOverride = 0.985f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = Spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = TnIcons.StoreFront,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            tint = scheme.primary
                        )
                        Text(
                            text = "Browse Model Store",
                            style = MaterialTheme.typography.labelLarge,
                            color = scheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(
    text: String,
    color: Color,
    topPadding: Dp = Spacing.xs
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
        color = color,
        modifier = Modifier.padding(top = topPadding, bottom = Spacing.xs)
    )
}

@Composable
private fun CursorModelRow(
    title: String,
    tag: String,
    isSelected: Boolean,
    isLoading: Boolean,
    showDivider: Boolean,
    dividerColor: Color,
    primaryText: Color,
    secondaryText: Color,
    onClick: () -> Unit,
    onUnload: (() -> Unit)? = null,
    onOpenStore: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var showMenu by remember { mutableStateOf(false) }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 0.985f else 1f,
        animationSpec = if (reduceMotion) snap() else AppleTokens.Motion.snappy,
        label = "cursor_row_press"
    )
    val rowBackdrop = when {
        isPressed -> scheme.surfaceContainerHigh.copy(alpha = 0.78f)
        isSelected -> scheme.primary.copy(alpha = if (isDark) 0.14f else 0.10f)
        else -> Color.Transparent
    }
    val rowShape = RoundedCornerShape(12.dp)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(rowShape)
                .background(rowBackdrop)
                .then(
                    if (isSelected) {
                        Modifier.border(
                            0.75.dp,
                            scheme.primary.copy(alpha = if (isDark) 0.30f else 0.24f),
                            rowShape
                        )
                    } else Modifier
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                )
                .padding(horizontal = if (isSelected) Spacing.smMd else 0.dp, vertical = Spacing.smMd),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = Spacing.smMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                    color = primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (tag.isNotBlank()) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                        color = secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.DotsHorizontal,
                        contentDescription = "Model options",
                        tint = secondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
                ExpressiveDropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    ExpressiveDropdownMenuItem(
                        text = { Text(if (isSelected) "Use Active Model" else "Select Model") },
                        onClick = {
                            showMenu = false
                            onClick()
                        }
                    )
                    if (onUnload != null) {
                        ExpressiveDropdownMenuItem(
                            text = { Text("Unload Model") },
                            onClick = {
                                showMenu = false
                                onUnload()
                            }
                        )
                    }
                    if (onOpenStore != null) {
                        ExpressiveDropdownMenuItem(
                            text = { Text("Browse Model Store") },
                            onClick = {
                                showMenu = false
                                onOpenStore()
                            }
                        )
                    }
                }
            }

            if (isLoading) {
                Spacer(Modifier.width(Spacing.xs))
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 1.8.dp,
                    color = scheme.primary
                )
            } else if (isSelected) {
                Spacer(Modifier.width(Spacing.xs))
                AnimatedVisibility(
                    visible = true,
                    enter = if (reduceMotion) fadeIn(tween(80)) else scaleIn(AppleTokens.Motion.scaleDone) + fadeIn(tween(120)),
                    exit = if (reduceMotion) fadeOut(tween(80)) else scaleOut(tween(100)) + fadeOut(tween(100))
                ) {
                    Icon(
                        imageVector = TnIcons.Check,
                        contentDescription = "Selected",
                        tint = scheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = dividerColor
            )
        }
    }
}

@Composable
private fun EmptyPickerState(
    title: String,
    subtitle: String,
    primaryText: Color,
    secondaryText: Color
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Spacing.lg, vertical = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = TnIcons.CloudOff,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = secondaryText.copy(alpha = 0.75f)
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = primaryText
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = secondaryText,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Modifier.softScrollEdgeFade(
    listState: LazyListState
): Modifier {
    val topAlpha by animateFloatAsState(
        targetValue = if (listState.canScrollBackward) 1f else 0f,
        animationSpec = tween(160),
        label = "edge_fade_top"
    )
    val bottomAlpha by animateFloatAsState(
        targetValue = if (listState.canScrollForward) 1f else 0f,
        animationSpec = tween(160),
        label = "edge_fade_bottom"
    )
    return this
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val topPx = 14.dp.toPx() * topAlpha
            if (topPx > 1f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black,
                        startY = 0f,
                        endY = topPx
                    ),
                    size = Size(size.width, topPx),
                    blendMode = BlendMode.DstIn
                )
            }
            val bottomPx = 18.dp.toPx() * bottomAlpha
            if (bottomPx > 1f) {
                val startY = (size.height - bottomPx).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Black,
                        1f to Color.Transparent,
                        startY = startY,
                        endY = size.height
                    ),
                    topLeft = Offset(0f, startY),
                    size = Size(size.width, bottomPx),
                    blendMode = BlendMode.DstIn
                )
            }
        }
}

@Composable
private fun PickerSegmentedControl(
    selectedTab: ModelPickerTab,
    cloudCount: Int,
    localCount: Int,
    onSelectTab: (ModelPickerTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = LocalDarkMode.current
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val density = LocalDensity.current

    val trackColor = scheme.surfaceContainer
    val thumbColor = if (isDark) scheme.surfaceContainerHighest else scheme.surfaceContainerLowest
    val activeTextColor = scheme.onSurface
    val inactiveTextColor = scheme.onSurfaceVariant

    val options = remember(cloudCount, localCount) {
        listOf(
            Triple(ModelPickerTab.CLOUD, "Cloud", "$cloudCount"),
            Triple(ModelPickerTab.SOVEREIGN, "On-Device", "$localCount")
        )
    }
    val selectedIndex = if (selectedTab == ModelPickerTab.CLOUD) 0 else 1
    var rowSize by remember { mutableStateOf(IntSize.Zero) }
    val gapPx = with(density) { Spacing.xs.toPx() }
    val itemWidthPx = if (rowSize.width > 0) {
        (rowSize.width - gapPx).coerceAtLeast(1f) / 2f
    } else 0f
    val stepPx = if (itemWidthPx > 0f) itemWidthPx + gapPx else 0f
    val thumbOffset = remember { Animatable(0f) }
    var lastIndex by remember { mutableIntStateOf(selectedIndex) }

    LaunchedEffect(selectedIndex, stepPx, reduceMotion) {
        if (stepPx <= 0f) return@LaunchedEffect
        val target = selectedIndex * stepPx
        if (reduceMotion || (lastIndex == selectedIndex && thumbOffset.value == 0f)) {
            thumbOffset.snapTo(target)
        } else {
            launch {
                thumbOffset.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f)
                )
            }
        }
        lastIndex = selectedIndex
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(trackColor)
            .padding(2.dp)
    ) {
        if (itemWidthPx > 0f) {
            val thumbX = thumbOffset.value
                .coerceIn(0f, (rowSize.width - itemWidthPx).coerceAtLeast(0f))
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbX.roundToInt(), 0) }
                    .width(with(density) { itemWidthPx.toDp() })
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { rowSize = it },
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (tab, label, count) ->
                val isSelected = tab == selectedTab
                val titleColor by animateColorAsState(
                    targetValue = if (isSelected) activeTextColor else inactiveTextColor,
                    animationSpec = if (reduceMotion) snap() else tween(150, easing = FastOutSlowInEasing),
                    label = "picker_seg_tint"
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!isSelected) onSelectTab(tab)
                        }
                        .padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = count,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
                            fontFeatureSettings = "tnum"
                        ),
                        color = inactiveTextColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineDownloadingRow(
    modelId: String,
    titleOverride: String? = null,
    dlState: ModelDownloadService.DownloadState,
    showDivider: Boolean,
    dividerColor: Color,
    primaryText: Color,
    onCancel: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val title = titleOverride ?: getShortModelLabel(modelId)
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
            "Extracting ${dlState.extractedCount}/${dlState.totalFiles}" to
                (if (dlState.totalFiles > 0) dlState.extractedCount.toFloat() / dlState.totalFiles else 0f)
        }
        else -> "Processing…" to 0f
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    color = primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                    maxLines = 1
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.X,
                        contentDescription = "Cancel download",
                        tint = scheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { prog },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp)),
                color = scheme.primary,
                trackColor = scheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
        }

        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = dividerColor
            )
        }
    }
}
