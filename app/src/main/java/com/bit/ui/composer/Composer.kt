package com.bit.ui.composer

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import io.github.fletchmckee.liquid.LiquidState
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.bit.ui.components.LiquidGlassTokens
import com.bit.ui.components.LocalBackdrop
import com.bit.ui.components.bitLiquidGlass
import com.bit.ui.components.resolveEffectiveGlassMode
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import com.bit.ui.theme.findBitPresetTheme
import kotlinx.coroutines.launch

@Immutable
enum class ComposerState {
    Collapsed,
    Expanded
}

@Immutable
enum class ComposerMode {
    Idle,
    Typing,
    Running,
    RunningTyping
}

enum class ComposerPrimaryAction {
    Voice,
    Send,
    Stop
}

fun deriveComposerMode(isRunning: Boolean, hasContent: Boolean): ComposerMode = when {
    isRunning && hasContent -> ComposerMode.RunningTyping
    isRunning -> ComposerMode.Running
    hasContent -> ComposerMode.Typing
    else -> ComposerMode.Idle
}

fun derivePrimaryAction(mode: ComposerMode): ComposerPrimaryAction = when (mode) {
    ComposerMode.Idle -> ComposerPrimaryAction.Voice
    ComposerMode.Typing, ComposerMode.RunningTyping -> ComposerPrimaryAction.Send
    ComposerMode.Running -> ComposerPrimaryAction.Stop
}

fun showPrimaryActionButton(mode: ComposerMode): Boolean = true

fun resolveComposerPlaceholder(
    isRunning: Boolean,
    attachedSkillName: String?,
    isImageMode: Boolean,
    isExpanded: Boolean,
    isPlanMode: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    isModelLoading: Boolean = false,
    loadingModelName: String? = null
): String = when {
    isModelLoading -> loadingModelName?.takeIf { it.isNotBlank() }?.let { "Loading $it…" } ?: "Loading offline model…"
    isWaitingForQuestion -> "Answer the question above..."
    isRunning && isImageMode -> "Generating image..."
    isRunning -> "Queue a follow-up..."
    isPlanMode -> "Describe what to plan..."
    attachedSkillName != null -> if (isExpanded) "Instructions for $attachedSkillName..." else "Plan, ask, build..."
    isImageMode -> "Describe the image..."
    else -> "Plan, ask, build..."
}

/**
 * Floating Material 3 composer pill that expands upward into a card over a dimmed scrim.
 *
 * Uses one persistent [BasicTextField] via [movableContentOf] inside [LookaheadScope] so the
 * IME connection, caret, and selection stay intact across Collapsed <-> Expanded transitions.
 */
@Composable
fun BitComposerOverlay(
    composerState: ComposerState,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    value: String,
    onValueChange: (String) -> Unit,
    isRunning: Boolean,
    hasAttachments: Boolean,
    attachedSkillName: String?,
    isImageMode: Boolean,
    isPlanMode: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    isModelLoading: Boolean = false,
    loadingModelName: String? = null,
    onClearPlanMode: () -> Unit = {},
    onFocusStateChanged: (Boolean) -> Unit = {},
    workspaceLabel: String,
    onWorkspaceClick: () -> Unit,
    modelLabel: String,
    onModelClick: () -> Unit,
    approvalModeLabel: String,
    isTurboApproval: Boolean,
    onPermissionClick: () -> Unit,
    isOfflineOnly: Boolean = false,
    onToggleOperatingMode: (() -> Unit)? = null,
    onAttachClick: () -> Unit,
    onSlashClick: (() -> Unit)? = null,
    onMicClick: () -> Unit,
    onLiveVoiceClick: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit,
    onClearAttachedSkill: () -> Unit,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    focusRequester: FocusRequester = remember { FocusRequester() },
    liquidState: LiquidState? = null,
    backdrop: Backdrop? = LocalBackdrop.current,
    ignoreImeInsets: Boolean = false,
    modifier: Modifier = Modifier,
    topBanners: @Composable ColumnScope.() -> Unit = {},
    expandedAttachments: @Composable ColumnScope.() -> Unit = {},
    sttActiveContent: (@Composable () -> Unit)? = null,
    playPayoffEntrance: Boolean = false
) {
    val isExpanded = composerState == ComposerState.Expanded
    val hasContent = value.isNotBlank() || hasAttachments || attachedSkillName != null
    val mode = deriveComposerMode(isRunning = isRunning, hasContent = hasContent)
    val primaryAction = derivePrimaryAction(mode)

    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val haptics = LocalBitHaptics.current
    val isDark = LocalDarkMode.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val latestOnExpand by androidx.compose.runtime.rememberUpdatedState(onExpand)
    val latestOnCollapse by androidx.compose.runtime.rememberUpdatedState(onCollapse)
    val latestOnValueChange by androidx.compose.runtime.rememberUpdatedState(onValueChange)
    val latestOnClearAttachedSkill by androidx.compose.runtime.rememberUpdatedState(onClearAttachedSkill)
    val latestOnAttachClick by androidx.compose.runtime.rememberUpdatedState(onAttachClick)
    val latestOnMicClick by androidx.compose.runtime.rememberUpdatedState(onMicClick)
    val latestOnLiveVoiceClick by androidx.compose.runtime.rememberUpdatedState(onLiveVoiceClick)
    val latestOnSendClick by androidx.compose.runtime.rememberUpdatedState(onSendClick)
    val latestOnStopClick by androidx.compose.runtime.rememberUpdatedState(onStopClick)
    val latestIsModelLoading by androidx.compose.runtime.rememberUpdatedState(isModelLoading)

    val dismissComposer = remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            latestOnCollapse()
        }
    }

    LaunchedEffect(isModelLoading) {
        if (isModelLoading) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            if (isExpanded) latestOnCollapse()
        }
    }

    val expandAndFocus: () -> Unit = remember(isExpanded, focusRequester, keyboardController, haptics) {
        {
            if (latestIsModelLoading) {
                Unit
            } else {
                if (!isExpanded) {
                    haptics.selection()
                    latestOnExpand()
                }
                runCatching { focusRequester.requestFocus() }
                keyboardController?.show()
                Unit
            }
        }
    }

    BackHandler(enabled = isExpanded) {
        dismissComposer()
    }

    var expandedCardHeightPx by remember { mutableFloatStateOf(0f) }
    val dragOffsetPx = remember { Animatable(0f) }

    LaunchedEffect(composerState) {
        if (composerState == ComposerState.Expanded) {
            // Re-assert focus after movableContentOf reparents from the pill Row into the Expanded Column.
            kotlinx.coroutines.yield()
            runCatching { focusRequester.requestFocus() }
            keyboardController?.show()
        } else if (dragOffsetPx.value != 0f) {
            dragOffsetPx.snapTo(0f)
        }
    }

    val collapseThresholdPx = with(LocalDensity.current) {
        val minDistancePx = 96.dp.toPx()
        maxOf(minDistancePx, expandedCardHeightPx * ComposerMotion.DRAG_DISMISS_TRAVEL_FRACTION)
    }

    val baseScrimTarget = if (isExpanded) 1f else 0f
    val animatedScrimFraction by animateFloatAsState(
        targetValue = baseScrimTarget,
        animationSpec = if (reduceMotion) snap() else tween(ComposerMotion.SCRIM_DURATION_MS),
        label = "composer_scrim_alpha"
    )
    val scrimColor = MaterialTheme.colorScheme.scrim

    // Draw scrim behind the floating composer; tap collapses and hides IME.
    val scrimAlphaProvider: () -> Float = {
        val dragReduction = if (isExpanded && collapseThresholdPx > 0f) {
            (dragOffsetPx.value / collapseThresholdPx).coerceIn(0f, 1f)
        } else {
            0f
        }
        (animatedScrimFraction * (1f - dragReduction)).coerceIn(0f, 1f) * ComposerMotion.SCRIM_TARGET_ALPHA
    }

    val cornerRadius by animateDpAsState(
        targetValue = if (isExpanded) ComposerMotion.ExpandedCornerRadius else ComposerMotion.CollapsedCornerRadius,
        animationSpec = ComposerMotion.containerDpSpec(isExpanded = isExpanded, reduceMotion = reduceMotion),
        label = "composer_corner_radius"
    )

    val containerColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val shadowElevation: Dp = when {
        isDark -> 0.dp
        isExpanded -> 14.dp
        else -> 10.dp
    }

    val borderStroke = if (isDark) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    } else {
        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
    }

    val sendBumpScale = remember { Animatable(1f) }
    val sendBumpTrigger: () -> Unit = remember(reduceMotion, haptics) {
        {
            haptics.action()
            if (!reduceMotion) {
                scope.launch {
                    sendBumpScale.snapTo(1f)
                    sendBumpScale.animateTo(0.9f, tween(55))
                    sendBumpScale.animateTo(1f, ComposerMotion.ButtonSwapSpring)
                }
            }
            latestOnSendClick()
        }
    }

    // Persistent controls shared across Collapsed and Expanded inside LookaheadScope.
    val plusButton = remember(isDark) {
        movableContentOf {
            val loadingNow = latestIsModelLoading
            ComposerCircleIconButton(
                icon = TnIcons.Plus,
                contentDescription = "Add attachment",
                containerColor = if (isDark) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (loadingNow) 0.40f else 1f),
                enabled = !loadingNow,
                onClick = { latestOnAttachClick() }
            )
        }
    }

    val micButton = remember(isDark) {
        movableContentOf {
            val loadingNow = latestIsModelLoading
            ComposerCircleIconButton(
                icon = TnIcons.Microphone,
                contentDescription = "Voice typing",
                containerColor = if (isDark) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (loadingNow) 0.40f else 1f),
                enabled = !loadingNow,
                onClick = { latestOnMicClick() }
            )
        }
    }

    val primaryActionButton = remember(reduceMotion) {
        movableContentOf { currentAction: ComposerPrimaryAction, currentIsRunning: Boolean ->
            ComposerPrimaryCircleButton(
                action = currentAction,
                isRunning = currentIsRunning,
                isModelLoading = latestIsModelLoading,
                reduceMotion = reduceMotion,
                scaleModifier = Modifier.graphicsLayer {
                    scaleX = sendBumpScale.value
                    scaleY = sendBumpScale.value
                },
                onVoiceClick = { latestOnLiveVoiceClick() },
                onSendClick = sendBumpTrigger,
                onStopClick = { latestOnStopClick() }
            )
        }
    }

    val latestDraft by androidx.compose.runtime.rememberUpdatedState(value)
    val latestIsExpanded by androidx.compose.runtime.rememberUpdatedState(isExpanded)
    val latestIsRunning by androidx.compose.runtime.rememberUpdatedState(isRunning)
    val latestSkillName by androidx.compose.runtime.rememberUpdatedState(attachedSkillName)
    val latestImageMode by androidx.compose.runtime.rememberUpdatedState(isImageMode)
    val latestPlanMode by androidx.compose.runtime.rememberUpdatedState(isPlanMode)
    val latestWaitingQuestion by androidx.compose.runtime.rememberUpdatedState(isWaitingForQuestion)
    val latestLoadingName by androidx.compose.runtime.rememberUpdatedState(loadingModelName)
    val latestOnFocusChanged by androidx.compose.runtime.rememberUpdatedState(onFocusStateChanged)
    val latestOnClearPlanMode by androidx.compose.runtime.rememberUpdatedState(onClearPlanMode)
    val latestTransformation by androidx.compose.runtime.rememberUpdatedState(visualTransformation)

    // Single BasicTextField kept alive across both states so IME InputConnection & caret never reset.
    val sharedTextField = remember {
        movableContentOf {
            val draft = latestDraft
            val expandedState = latestIsExpanded
            val runningState = latestIsRunning
            val skillName = latestSkillName
            val imageMode = latestImageMode
            val planMode = latestPlanMode
            val waitingQuestion = latestWaitingQuestion
            val loadingNow = latestIsModelLoading
            val loadingName = latestLoadingName
            val transformation = latestTransformation
            val placeholderText = resolveComposerPlaceholder(
                isRunning = runningState,
                attachedSkillName = skillName,
                isImageMode = imageMode,
                isExpanded = expandedState,
                isPlanMode = planMode,
                isWaitingForQuestion = waitingQuestion,
                isModelLoading = loadingNow,
                loadingModelName = loadingName
            )
            BasicTextField(
                value = draft,
                onValueChange = { next ->
                    if (!loadingNow) {
                        latestOnValueChange(next)
                        if (!expandedState && next.isNotEmpty()) {
                            latestOnExpand()
                        }
                    }
                },
                enabled = !loadingNow,
                readOnly = loadingNow,
                visualTransformation = transformation,
                singleLine = false,
                maxLines = if (expandedState) Int.MAX_VALUE else 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focusState ->
                        latestOnFocusChanged(focusState.isFocused)
                        if (focusState.isFocused && !expandedState && !loadingNow) {
                            latestOnExpand()
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace) {
                            if (draft.isEmpty() && skillName != null) {
                                latestOnClearAttachedSkill()
                                true
                            } else {
                                false
                            }
                        } else {
                            false
                        }
                    },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (expandedState) Alignment.TopStart else Alignment.CenterStart
                    ) {
                        if (draft.isEmpty()) {
                            Text(
                                text = placeholderText,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!expandedState && draft.contains('\n')) {
                            val collapsedPreview = remember(draft) { draft.replace('\n', ' ').trim() }
                            Text(
                                text = collapsedPreview,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            innerTextField()
                        }
                    }
                }
            )
        }
    }

    val configuration = LocalConfiguration.current
    val expandedMaxInputHeight = min(
        (configuration.screenHeightDp * 0.40f).dp,
        220.dp
    ).coerceAtLeast(112.dp)

    val surfaceColor = MaterialTheme.colorScheme.surface
    val ambientShadow = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0f else 0.08f)
    val spotShadow = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0f else 0.14f)

    val effectiveGlassMode = resolveEffectiveGlassMode()
    val isAmoled = com.bit.ui.theme.LocalAmoledMode.current
    val glassBackdrop = backdrop
    val canBlurGlass = glassBackdrop != null &&
        effectiveGlassMode != com.bit.ui.theme.GlassEffectMode.OFF &&
        !reduceMotion &&
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

    Box(modifier = modifier.fillMaxSize()) {
        // Lightweight surface fade behind the floating collapsed pill (avoids dual offscreen blur overdraw during IME close)
        if (!isExpanded) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(ComposerMotion.ReservedCollapsedBottomPadding + 36.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to surfaceColor.copy(alpha = 0f),
                            0.45f to surfaceColor.copy(alpha = 0.72f),
                            1f to surfaceColor.copy(alpha = 0.90f)
                        )
                    )
            )
        }

        // Dimming + hardware blur scrim strictly while the expanded composer covers the screen.
        if (isExpanded || animatedScrimFraction > 0.005f) {
            val scrimBlurDp = 14f * animatedScrimFraction
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (canBlurGlass && scrimBlurDp > 0.25f) {
                            Modifier.drawPlainBackdrop(
                                backdrop = glassBackdrop,
                                shape = { RectangleShape },
                                effects = {
                                    blur(scrimBlurDp.dp.toPx())
                                },
                                onDrawSurface = {
                                    val a = scrimAlphaProvider()
                                    if (a > 0.001f) {
                                        drawRect(color = scrimColor, alpha = a)
                                    }
                                }
                            )
                        } else {
                            Modifier.drawBehind {
                                val a = scrimAlphaProvider()
                                if (a > 0.001f) {
                                    drawRect(color = scrimColor, alpha = a)
                                }
                            }
                        }
                    )
                    .then(
                        if (isExpanded) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = "Collapse composer",
                                onClick = dismissComposer
                            )
                        } else {
                            Modifier
                        }
                    )
            )
        }

        val payoffActive = (playPayoffEntrance || com.bit.ui.theme.LocalOnboardingPayoffPending.current) && !reduceMotion
        val payoffOffsetInitialPx = with(LocalDensity.current) { 28.dp.toPx() }
        val payoffOffsetPx = remember { Animatable(if (payoffActive) payoffOffsetInitialPx else 0f) }
        val payoffAlpha = remember { Animatable(if (payoffActive) 0f else 1f) }
        LaunchedEffect(Unit) {
            if (payoffActive) {
                launch {
                    payoffOffsetPx.animateTo(0f, com.bit.ui.theme.OnboardingMotionTokens.stageSpring())
                }
                launch {
                    payoffAlpha.animateTo(
                        1f,
                        tween(
                            durationMillis = com.bit.ui.theme.OnboardingMotionTokens.SwapInDurationMs,
                            easing = com.bit.ui.theme.OnboardingMotionTokens.EnterEasing
                        )
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = ComposerMotion.MaxWidth)
                .fillMaxWidth()
                .navigationBarsPadding()
                .then(if (ignoreImeInsets) Modifier else Modifier.imePadding())
                .padding(horizontal = ComposerMotion.HorizontalInset)
                .padding(bottom = ComposerMotion.BottomInset)
                .graphicsLayer {
                    translationY = payoffOffsetPx.value
                    alpha = payoffAlpha.value
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            topBanners()

            if (sttActiveContent != null) {
                sttActiveContent()
                Spacer(Modifier.height(6.dp))
            }
            val inputScrollState = rememberScrollState()

                val shape = RoundedCornerShape(cornerRadius)
                val useLiquidGlassPill = !isExpanded && glassBackdrop != null
                val pillGlassModifier = if (useLiquidGlassPill) {
                    Modifier.bitLiquidGlass(
                        backdrop = glassBackdrop,
                        shape = shape,
                        isDark = isDark,
                        surfaceColor = containerColor,
                        outlineColor = MaterialTheme.colorScheme.onSurface,
                        reduceMotion = reduceMotion,
                        blurRadiusDp = LiquidGlassTokens.ComposerBlurRadius.value,
                        refractionDp = LiquidGlassTokens.SmallRefractionHeight.value,
                        refractionAmountDp = LiquidGlassTokens.SmallRefractionAmount.value,
                        enableLens = true
                    )
                } else Modifier

                Surface(
                    shape = shape,
                    color = if (useLiquidGlassPill && canBlurGlass) Color.Transparent else if (useLiquidGlassPill) Color.Transparent else containerColor,
                    border = if (useLiquidGlassPill) null else borderStroke,
                    shadowElevation = if (useLiquidGlassPill) 0.dp else shadowElevation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            if (isExpanded) {
                                expandedCardHeightPx = size.height.toFloat()
                            }
                        }
                        .graphicsLayer {
                            translationY = dragOffsetPx.value.coerceAtLeast(0f)
                            if (!useLiquidGlassPill) {
                                this.ambientShadowColor = ambientShadow
                                this.spotShadowColor = spotShadow
                            }
                        }
                        .then(pillGlassModifier)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(
                                animationSpec = ComposerMotion.containerIntSizeSpec(
                                    isExpanded = isExpanded,
                                    reduceMotion = reduceMotion
                                )
                            )
                    ) {
                    LookaheadScope {
                        if (!isExpanded) {
                            // ── Collapsed Floating Pill ─────────────────────────────────────
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ComposerMotion.CollapsedPillHeight)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                plusButton()

                                AnimatedVisibility(
                                    visible = isPlanMode,
                                    enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)) + scaleIn(initialScale = 0.9f),
                                    exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(100)) + scaleOut(targetScale = 0.9f)
                                ) {
                                    ComposerPlanDismissChip(onDismiss = { latestOnClearPlanMode() })
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 44.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = expandAndFocus
                                        )
                                        .padding(horizontal = 4.dp, vertical = 8.dp)
                                        .clipToBounds(),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    sharedTextField()
                                }

                                micButton()

                                AnimatedVisibility(
                                    visible = showPrimaryActionButton(mode),
                                    enter = if (reduceMotion) EnterTransition.None else (
                                        scaleIn(initialScale = 0.8f, animationSpec = ComposerMotion.ButtonSwapSpring) +
                                            fadeIn(tween(140))
                                        ),
                                    exit = if (reduceMotion) ExitTransition.None else (
                                        scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                                            fadeOut(tween(100))
                                        )
                                ) {
                                    primaryActionButton(primaryAction, isRunning)
                                }
                            }
                        } else {
                            // ── Expanded Card ───────────────────────────────────────────────
                            Column(
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                // Top drag handle (1:1 vertical drag to collapse)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .semantics { contentDescription = "Drag down to collapse composer" }
                                        .pointerInput(composerState, reduceMotion, collapseThresholdPx) {
                                            val tracker = VelocityTracker()
                                            detectVerticalDragGestures(
                                                onDragStart = {
                                                    tracker.resetTracking()
                                                },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    tracker.addPosition(change.uptimeMillis, change.position)
                                                    val next = (dragOffsetPx.value + dragAmount).coerceAtLeast(0f)
                                                    scope.launch { dragOffsetPx.snapTo(next) }
                                                },
                                                onDragCancel = {
                                                    scope.launch {
                                                        if (reduceMotion) dragOffsetPx.snapTo(0f)
                                                        else dragOffsetPx.animateTo(0f, ComposerMotion.DragReleaseSpring)
                                                    }
                                                },
                                                onDragEnd = {
                                                    val velocityY = tracker.calculateVelocity().y
                                                    val shouldCollapse =
                                                        dragOffsetPx.value >= collapseThresholdPx ||
                                                            velocityY >= ComposerMotion.DRAG_DISMISS_VELOCITY_PX_PER_SEC
                                                    if (shouldCollapse) {
                                                        dismissComposer()
                                                    } else {
                                                        scope.launch {
                                                            if (reduceMotion) {
                                                                dragOffsetPx.snapTo(0f)
                                                            } else {
                                                                dragOffsetPx.animateTo(
                                                                    targetValue = 0f,
                                                                    animationSpec = ComposerMotion.DragReleaseSpring,
                                                                    initialVelocity = velocityY
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 8.dp)
                                            .size(width = 36.dp, height = 5.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                    )
                                }

                                // Staggered inline workspace selector (plain borderless text + chevron)
                                AnimatedVisibility(
                                    visible = isExpanded,
                                    enter = if (reduceMotion) {
                                        EnterTransition.None
                                    } else {
                                        fadeIn(
                                            tween(
                                                durationMillis = ComposerMotion.CHIP_ENTER_DURATION_MS,
                                                delayMillis = ComposerMotion.CHIP_ENTER_DELAY_MS,
                                                easing = FastOutSlowInEasing
                                            )
                                        ) + expandVertically(
                                            tween(
                                                durationMillis = ComposerMotion.CHIP_ENTER_DURATION_MS,
                                                delayMillis = ComposerMotion.CHIP_ENTER_DELAY_MS
                                            )
                                        )
                                    },
                                    exit = if (reduceMotion) {
                                        ExitTransition.None
                                    } else {
                                        fadeOut(tween(ComposerMotion.CHIP_EXIT_DURATION_MS)) +
                                            shrinkVertically(tween(ComposerMotion.CHIP_EXIT_DURATION_MS))
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        ComposerInlineSelector(
                                            label = workspaceLabel,
                                            onClick = onWorkspaceClick,
                                            maxTextWidth = 200.dp,
                                            leadingIcon = TnIcons.Folder
                                        )
                                        AnimatedVisibility(
                                            visible = isPlanMode,
                                            enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(140)),
                                            exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(100))
                                        ) {
                                            ComposerPlanDismissChip(onDismiss = { latestOnClearPlanMode() })
                                        }
                                    }
                                }

                                // Attached media / files / skill strip if present
                                expandedAttachments()

                                // Expandable multi-line input field
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        .heightIn(min = 52.dp, max = expandedMaxInputHeight)
                                        .verticalScroll(inputScrollState)
                                ) {
                                    sharedTextField()
                                }

                                Spacer(modifier = Modifier.height(4.dp))

                                // Bottom toolbar: [+] Model v [shield] ... ([stop] if running+typing) [mic] [action]
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    plusButton()

                                    if (onSlashClick != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    haptics.selection()
                                                    onSlashClick()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "/",
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    ComposerInlineSelector(
                                        label = modelLabel,
                                        onClick = onModelClick,
                                        maxTextWidth = 144.dp
                                    )

                                    if (!isOfflineOnly) {
                                        val permIcon = when {
                                            isTurboApproval -> TnIcons.ShieldExclamation
                                            approvalModeLabel.equals("Review", ignoreCase = true) -> TnIcons.Lock
                                            approvalModeLabel.equals("Balanced", ignoreCase = true) -> TnIcons.ShieldLock
                                            else -> TnIcons.Shield
                                        }
                                        ComposerToolbarIconButton(
                                            icon = permIcon,
                                            contentDescription = "Permissions: $approvalModeLabel",
                                            tint = if (isTurboApproval) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            onClick = onPermissionClick
                                        )
                                    }

                                    if (onToggleOperatingMode != null) {
                                        ComposerInlineSelector(
                                            label = if (isOfflineOnly) "Offline" else "Online",
                                            onClick = onToggleOperatingMode,
                                            maxTextWidth = 76.dp
                                        )
                                    }

                                    Spacer(modifier = Modifier.weight(1f))

                                    AnimatedVisibility(
                                        visible = mode == ComposerMode.RunningTyping,
                                        enter = if (reduceMotion) EnterTransition.None else (
                                            scaleIn(initialScale = 0.8f, animationSpec = ComposerMotion.ButtonSwapSpring) +
                                                fadeIn(tween(140))
                                            ),
                                        exit = if (reduceMotion) ExitTransition.None else (
                                            scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                                                fadeOut(tween(100))
                                            )
                                    ) {
                                        ComposerCircleIconButton(
                                            icon = TnIcons.PlayerStop,
                                            contentDescription = "Stop current run",
                                            containerColor = if (isDark) {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            iconTint = MaterialTheme.colorScheme.onSurface,
                                            onClick = onStopClick
                                        )
                                    }

                                    micButton()

                                    AnimatedVisibility(
                                        visible = showPrimaryActionButton(mode),
                                        enter = if (reduceMotion) EnterTransition.None else (
                                            scaleIn(initialScale = 0.8f, animationSpec = ComposerMotion.ButtonSwapSpring) +
                                                fadeIn(tween(140))
                                            ),
                                        exit = if (reduceMotion) ExitTransition.None else (
                                            scaleOut(targetScale = 0.8f, animationSpec = tween(120)) +
                                                fadeOut(tween(100))
                                            )
                                    ) {
                                        primaryActionButton(primaryAction, isRunning)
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

@Composable
private fun ComposerCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: androidx.compose.ui.graphics.Color,
    iconTint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ComposerToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ComposerPrimaryCircleButton(
    action: ComposerPrimaryAction,
    isRunning: Boolean,
    isModelLoading: Boolean,
    reduceMotion: Boolean,
    scaleModifier: Modifier = Modifier,
    onVoiceClick: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (isModelLoading) {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = if (reduceMotion) snap() else tween(140),
        label = "composer_primary_bg"
    )
    val contentColor = MaterialTheme.colorScheme.surface

    val onClickAction = when (action) {
        ComposerPrimaryAction.Voice -> onVoiceClick
        ComposerPrimaryAction.Send -> onSendClick
        ComposerPrimaryAction.Stop -> onStopClick
    }
    val description = when {
        isModelLoading -> "Loading offline model"
        action == ComposerPrimaryAction.Voice -> "Live voice mode"
        action == ComposerPrimaryAction.Send -> if (isRunning) "Queue follow-up" else "Send message"
        else -> "Stop run"
    }

    Box(
        modifier = Modifier
            .size(48.dp)
            .then(scaleModifier)
            .clip(CircleShape)
            .clickable(enabled = !isModelLoading, onClick = onClickAction),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            if (isModelLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                AnimatedContent(
                targetState = action,
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(tween(ComposerMotion.REDUCE_MOTION_DURATION_MS)) togetherWith
                            fadeOut(tween(ComposerMotion.REDUCE_MOTION_DURATION_MS))
                    } else {
                        (scaleIn(
                            initialScale = 0.8f,
                            animationSpec = ComposerMotion.ButtonSwapSpring
                        ) + fadeIn(tween(140))) togetherWith (scaleOut(
                            targetScale = 0.8f,
                            animationSpec = tween(110)
                        ) + fadeOut(tween(100)))
                    }
                },
                label = "composer_primary_icon"
            ) { targetAction ->
                when (targetAction) {
                    ComposerPrimaryAction.Voice -> {
                        Icon(
                            imageVector = TnIcons.LiveWaveform,
                            contentDescription = description,
                            tint = contentColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    ComposerPrimaryAction.Send -> {
                        val entryAngle = remember { Animatable(if (reduceMotion) 0f else -45f) }
                        LaunchedEffect(targetAction, reduceMotion) {
                            if (!reduceMotion) {
                                entryAngle.snapTo(-45f)
                                entryAngle.animateTo(0f, ComposerMotion.ButtonSwapSpring)
                            }
                        }
                        Icon(
                            imageVector = TnIcons.ArrowUp,
                            contentDescription = description,
                            tint = contentColor,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = entryAngle.value }
                        )
                    }
                    ComposerPrimaryAction.Stop -> {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(contentColor)
                                .semantics { contentDescription = description }
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun ComposerPlanDismissChip(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onDismiss,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .heightIn(min = 32.dp)
            .semantics { contentDescription = "Plan mode active, tap to switch to Build mode" }
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Plan",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium
            )
            Icon(
                imageVector = TnIcons.X,
                contentDescription = null,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun ComposerInlineSelector(
    label: String,
    onClick: () -> Unit,
    maxTextWidth: Dp = 180.dp,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    val isDark = LocalDarkMode.current
    val pillBg = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.055f)
    val rimColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.24f else 0.18f)
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 32.dp)
            .clip(CircleShape)
            .background(pillBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxTextWidth)
        )
        Icon(
            imageVector = TnIcons.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(13.dp)
        )
    }
}

// ── Previews ──────────────────────────────────────────────────────────────────

@Composable
private fun ComposerPreviewScaffold(
    darkTheme: Boolean,
    palettePresetId: String? = null,
    fontScale: Float = 1.0f,
    composerState: ComposerState,
    isRunning: Boolean,
    draft: String
) {
    val scheme = palettePresetId?.let { id ->
        val preset = findBitPresetTheme(id)
        if (darkTheme) preset.darkScheme else preset.lightScheme
    }
    BitTheme(
        darkTheme = darkTheme,
        dynamicColor = false,
        colorSchemeOverride = scheme,
        fontScaleOverride = fontScale
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            BitComposerOverlay(
                composerState = composerState,
                onExpand = {},
                onCollapse = {},
                value = draft,
                onValueChange = {},
                isRunning = isRunning,
                hasAttachments = false,
                attachedSkillName = null,
                isImageMode = false,
                workspaceLabel = "Main Workspace",
                onWorkspaceClick = {},
                modelLabel = "Qwen 3.5",
                onModelClick = {},
                approvalModeLabel = "Ask",
                isTurboApproval = false,
                onPermissionClick = {},
                onAttachClick = {},
                onMicClick = {},
                onLiveVoiceClick = {},
                onSendClick = {},
                onStopClick = {},
                onClearAttachedSkill = {}
            )
        }
    }
}

@Preview(name = "1. Light Idle Collapsed", showBackground = true, widthDp = 390, heightDp = 240)
@Composable
private fun PreviewComposerLightIdle() {
    ComposerPreviewScaffold(
        darkTheme = false,
        composerState = ComposerState.Collapsed,
        isRunning = false,
        draft = ""
    )
}

@Preview(name = "2. Dark Idle Collapsed", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, widthDp = 390, heightDp = 240)
@Composable
private fun PreviewComposerDarkIdle() {
    ComposerPreviewScaffold(
        darkTheme = true,
        composerState = ComposerState.Collapsed,
        isRunning = false,
        draft = ""
    )
}

@Preview(name = "3. Dynamic Palette A (Forest) Collapsed", showBackground = true, widthDp = 390, heightDp = 240)
@Composable
private fun PreviewComposerForestPalette() {
    ComposerPreviewScaffold(
        darkTheme = false,
        palettePresetId = "forest",
        composerState = ComposerState.Collapsed,
        isRunning = false,
        draft = "Drafting an architecture refactor"
    )
}

@Preview(name = "4. Dynamic Palette B (Midnight) Expanded", showBackground = true, widthDp = 390, heightDp = 420)
@Composable
private fun PreviewComposerMidnightExpanded() {
    ComposerPreviewScaffold(
        darkTheme = true,
        palettePresetId = "midnight",
        composerState = ComposerState.Expanded,
        isRunning = false,
        draft = "Refactor the authentication service to avoid global mutable state."
    )
}

@Preview(name = "5. Running Collapsed", showBackground = true, widthDp = 390, heightDp = 240)
@Composable
private fun PreviewComposerRunningCollapsed() {
    ComposerPreviewScaffold(
        darkTheme = false,
        composerState = ComposerState.Collapsed,
        isRunning = true,
        draft = ""
    )
}

@Preview(name = "6. Running + Typing Expanded", showBackground = true, widthDp = 390, heightDp = 420)
@Composable
private fun PreviewComposerRunningTypingExpanded() {
    ComposerPreviewScaffold(
        darkTheme = false,
        composerState = ComposerState.Expanded,
        isRunning = true,
        draft = "Also check edge cases around empty workspaces"
    )
}

@Preview(name = "7. 200% Font Scale Expanded", showBackground = true, fontScale = 2.0f, widthDp = 390, heightDp = 520)
@Composable
private fun PreviewComposerFontScale200() {
    ComposerPreviewScaffold(
        darkTheme = false,
        fontScale = 2.0f,
        composerState = ComposerState.Expanded,
        isRunning = true,
        draft = "Accessible large text test"
    )
}

@Preview(name = "8. Tablet 840dp Centered", showBackground = true, widthDp = 840, heightDp = 420)
@Composable
private fun PreviewComposerTablet840() {
    ComposerPreviewScaffold(
        darkTheme = false,
        composerState = ComposerState.Expanded,
        isRunning = false,
        draft = "Centered pill on tablet screen"
    )
}
