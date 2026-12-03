package com.bit.ui.bitbot

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import app.rive.runtime.kotlin.RiveAnimationView
import app.rive.runtime.kotlin.core.Alignment as RiveAlignment
import app.rive.runtime.kotlin.core.Fit as RiveFit
import app.rive.runtime.kotlin.core.Rive
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean

enum class AvatarRendererMode(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    RIVE("rive", "Rive"),
    CANVAS("canvas", "Canvas");

    companion object {
        fun fromId(raw: String?): AvatarRendererMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

@Immutable
enum class LiveAvatarMode {
    None,
    Connecting,
    Listening,
    Speaking,
    Interrupted
}

@Immutable
data class AvatarRenderParams(
    val state: AvatarState,
    val shape: AvatarShape,
    val bodyColor: Color,
    val eyeColor: Color,
    val size: Dp,
    val workProgress: Float = 0f,
    val moodTint: Color? = null,
    val todoProgress: TodoRingProgress? = null,
    val reduceMotion: Boolean = false,
    val staticBlinkOnly: Boolean = false,
    val isVisibleAndResumed: Boolean = true,
    val contentDescription: String? = null,
    val externalGazeOffset: androidx.compose.ui.geometry.Offset = androidx.compose.ui.geometry.Offset.Zero,
    val nodTriggerKey: Int = 0,
    val starHalfTurnKey: Int = 0,
    val wakeBlinkTriggerKey: Int = 0,
    val ambientBackgroundColor: Color? = null,
    val liveAvatarMode: LiveAvatarMode = LiveAvatarMode.None,
    val audioLevel: Float = 0f,
    val isWebSearch: Boolean = false
)

interface AvatarRenderer {
    val id: String

    @Composable
    fun Render(params: AvatarRenderParams, modifier: Modifier)
}

/**
 * Enforces BIT Avatar v2 runtime budgets:
 * - At most 3 animated avatars loop concurrently (header, status row, empty-chat hero / preview).
 * - Requests elevated display refresh rate (90/120Hz) only while at least 1 avatar actively animates,
 *   and drops the hint cleanly when idle or disposed.
 */
object AvatarAnimationCoordinator {
    const val MAX_CONCURRENT_ANIMATED = 3
    private val activeSlots = AtomicInteger(0)
    private val activeAnimatingCount = AtomicInteger(0)
    private val riveInitialized = AtomicBoolean(false)

    fun tryAcquireSlot(): Boolean {
        while (true) {
            val cur = activeSlots.get()
            if (cur >= MAX_CONCURRENT_ANIMATED) return false
            if (activeSlots.compareAndSet(cur, cur + 1)) return true
        }
    }

    fun releaseSlot() {
        activeSlots.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    fun onAnimatingChanged(isAnimating: Boolean, view: View?, context: Context) {
        val count = if (isAnimating) {
            activeAnimatingCount.incrementAndGet()
        } else {
            activeAnimatingCount.updateAndGet { (it - 1).coerceAtLeast(0) }
        }
        applyRefreshRateHint(active = count > 0, view = view, context = context)
    }

    fun resetAnimatingForTest() {
        activeSlots.set(0)
        activeAnimatingCount.set(0)
    }

    fun activeSlotCount(): Int = activeSlots.get()

    fun ensureRiveInitialized(context: Context): Boolean {
        if (riveInitialized.get()) return true
        return runCatching {
            Rive.init(context.applicationContext)
            riveInitialized.set(true)
            true
        }.getOrDefault(false)
    }

    fun findBitBotRawResId(context: Context): Int =
        context.resources.getIdentifier("bitbot", "raw", context.packageName)

    private fun applyRefreshRateHint(active: Boolean, view: View?, context: Context) {
        if (view != null && Build.VERSION.SDK_INT >= 35) {
            runCatching {
                val method = View::class.java.getMethod("setRequestedFrameRate", Float::class.javaPrimitiveType)
                val targetRate = if (active) -4f /* REQUESTED_FRAME_RATE_CATEGORY_HIGH */ else 0f
                method.invoke(view, targetRate)
            }
        }
        val window = context.findActivity()?.window ?: return
        val maxRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view?.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 120f
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                ?.defaultDisplay
                ?.supportedModes
                ?.maxOfOrNull { it.refreshRate } ?: 60f
        }
        val desired = if (active && maxRate > 60f) maxRate else 0f
        val lp = window.attributes
        if (lp.preferredRefreshRate != desired) {
            lp.preferredRefreshRate = desired
            window.attributes = lp
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Composable
fun rememberAvatarAnimationBudget(active: Boolean): Boolean {
    val view = LocalView.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(false) }

    DisposableEffect(active) {
        val acquired = if (active) AvatarAnimationCoordinator.tryAcquireSlot() else false
        granted = acquired
        if (acquired) {
            AvatarAnimationCoordinator.onAnimatingChanged(true, view, context)
        }
        onDispose {
            if (acquired) {
                AvatarAnimationCoordinator.onAnimatingChanged(false, view, context)
                AvatarAnimationCoordinator.releaseSlot()
            }
            granted = false
        }
    }
    return granted
}

/**
 * Rive runtime renderer backed by `res/raw/bitbot.riv`, Artboard `BitBot`, State Machine `Run`.
 * Gracefully falls back to [CanvasAvatarRenderer] whenever `bitbot.riv` is absent or Rive fails to load.
 */
object RiveAvatarRenderer : AvatarRenderer {
    override val id: String = "rive"

    @Composable
    override fun Render(params: AvatarRenderParams, modifier: Modifier) {
        val context = LocalContext.current
        val rawResId = remember(context) { AvatarAnimationCoordinator.findBitBotRawResId(context) }
        if (rawResId == 0) {
            CanvasAvatarRenderer.Render(params, modifier)
            return
        }

        val ready = remember(context) { AvatarAnimationCoordinator.ensureRiveInitialized(context) }
        if (!ready) {
            CanvasAvatarRenderer.Render(params, modifier)
            return
        }

        var riveFailed by remember(rawResId) { mutableStateOf(false) }
        if (riveFailed) {
            CanvasAvatarRenderer.Render(params, modifier)
            return
        }

        var viewRef by remember { mutableStateOf<RiveAnimationView?>(null) }
        var successPopTick by remember { mutableIntStateOf(0) }
        LaunchedEffect(params.state) {
            if (params.state == AvatarState.Success) {
                successPopTick++
            }
        }

        DisposableEffect(viewRef, params.isVisibleAndResumed, params.reduceMotion) {
            val view = viewRef
            if (view != null) {
                if (params.isVisibleAndResumed) view.play() else view.pause()
            }
            onDispose {
                viewRef?.pause()
            }
        }

        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                RiveAnimationView(ctx).apply {
                    runCatching {
                        setRiveResource(
                            resId = rawResId,
                            artboardName = "BitBot",
                            stateMachineName = "Run",
                            autoplay = true,
                            fit = RiveFit.CONTAIN,
                            alignment = RiveAlignment.CENTER
                        )
                        applyRiveInputs(this, params, triggerPop = false)
                    }.onFailure {
                        riveFailed = true
                    }
                }.also { viewRef = it }
            },
            update = { view ->
                runCatching {
                    applyRiveInputs(view, params, triggerPop = params.state == AvatarState.Success && successPopTick > 0)
                    if (params.isVisibleAndResumed) {
                        if (!view.isPlaying) view.play()
                    } else if (view.isPlaying) {
                        view.pause()
                    }
                }.onFailure {
                    riveFailed = true
                }
            }
        )
    }

    private fun applyRiveInputs(
        view: RiveAnimationView,
        params: AvatarRenderParams,
        triggerPop: Boolean
    ) {
        view.setNumberState("Run", "state", params.state.index.toFloat())
        view.setNumberState("Run", "shape", params.shape.ordinal.toFloat())
        view.setNumberState("Run", "progress", params.workProgress.coerceIn(0f, 1f))
        view.setBooleanState("Run", "reduced", params.reduceMotion || params.staticBlinkOnly)
        if (triggerPop) {
            view.fireState("Run", "pop")
        }
        // Data Binding: push bodyColor & eyeColor to ViewModel instance if authored in the .riv file
        runCatching {
            val vm = view.controller.stateMachines.firstOrNull()?.viewModelInstance
                ?: view.controller.activeArtboard?.viewModelInstance
            vm?.getColorProperty("bodyColor")?.let { prop ->
                prop.value = params.bodyColor.toArgb()
            }
            vm?.getColorProperty("eyeColor")?.let { prop ->
                prop.value = params.eyeColor.toArgb()
            }
        }
    }
}

fun resolveAvatarRenderer(context: Context, modeId: String?): AvatarRenderer {
    val mode = AvatarRendererMode.fromId(modeId)
    if (mode == AvatarRendererMode.CANVAS) return CanvasAvatarRenderer
    val hasRivAsset = AvatarAnimationCoordinator.findBitBotRawResId(context) != 0
    return if (hasRivAsset) RiveAvatarRenderer else CanvasAvatarRenderer
}
