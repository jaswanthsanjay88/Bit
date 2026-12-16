package com.bit.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.ui.icons.TnIcons
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.GlassEffectMode
import com.bit.ui.theme.LocalDarkMode
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class BitToastKind {
    SUCCESS,
    ERROR,
    INFO
}

@Immutable
data class BitToastData(
    val id: Long,
    val message: String,
    val kind: BitToastKind,
    val durationMs: Long = 2400L
)

/**
 * App-wide controller for floating iOS/Grok-style top capsule toast pills.
 */
object BitToastManager {
    private val seq = AtomicLong(0L)
    private val _current = MutableStateFlow<BitToastData?>(null)
    val current: StateFlow<BitToastData?> = _current.asStateFlow()

    fun showSuccess(message: String, durationMs: Long = 2400L) {
        emit(message, BitToastKind.SUCCESS, durationMs)
    }

    fun showError(message: String, durationMs: Long = 3200L) {
        emit(message, BitToastKind.ERROR, durationMs)
    }

    fun showInfo(message: String, durationMs: Long = 2400L) {
        emit(message, BitToastKind.INFO, durationMs)
    }

    fun showFromText(raw: String, durationMs: Long = 2500L) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val lower = text.lowercase()
        val kind = when {
            lower.contains("failed") ||
                lower.contains("error") ||
                lower.contains("could not") ||
                lower.contains("unable") ||
                lower.contains("not support") ||
                lower.contains("required") -> BitToastKind.ERROR

            lower.contains("saved") ||
                lower.contains("copied") ||
                lower.contains("started") ||
                lower.contains("created") ||
                lower.contains("updated") ||
                lower.contains("connected") ||
                lower.contains("loaded") ||
                lower.contains("exported") ||
                lower.contains("imported") -> BitToastKind.SUCCESS

            else -> BitToastKind.INFO
        }
        emit(text, kind, durationMs)
    }

    fun dismiss() {
        _current.value = null
    }

    private fun emit(message: String, kind: BitToastKind, durationMs: Long) {
        _current.value = BitToastData(
            id = seq.incrementAndGet(),
            message = message.trim(),
            kind = kind,
            durationMs = durationMs
        )
    }
}

/**
 * Floating top-center iOS/Grok liquid-glass capsule toast (`[ (✓) Saved to Photos ]`).
 * Uses Kyant0 `drawBackdrop` on Android 13+ when a `Backdrop` is available, with a crisp
 * translucent green/status gradient and subtle white rim highlight.
 */
@Composable
fun BitToastHost(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalBackdrop.current
) {
    val toast by BitToastManager.current.collectAsStateWithLifecycle()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion

    LaunchedEffect(toast?.id) {
        val active = toast ?: return@LaunchedEffect
        delay(active.durationMs)
        if (BitToastManager.current.value?.id == active.id) {
            BitToastManager.dismiss()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(99f)
            .statusBarsPadding()
            .padding(top = 10.dp, start = 20.dp, end = 20.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = if (reduceMotion) {
                fadeIn(tween(90))
            } else {
                fadeIn(tween(170)) +
                    slideInVertically(spring(dampingRatio = 0.78f, stiffness = 420f)) { -it - 24 } +
                    scaleIn(initialScale = 0.90f, animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f))
            },
            exit = if (reduceMotion) {
                fadeOut(tween(80))
            } else {
                fadeOut(tween(150)) +
                    slideOutVertically(tween(170)) { -it / 2 } +
                    scaleOut(targetScale = 0.94f, animationSpec = tween(150))
            }
        ) {
            toast?.let { data ->
                BitToastCapsule(
                    data = data,
                    backdrop = backdrop,
                    onClick = { BitToastManager.dismiss() }
                )
            }
        }
    }
}

@Composable
private fun BitToastCapsule(
    data: BitToastData,
    backdrop: Backdrop?,
    onClick: () -> Unit
) {
    val isDark = LocalDarkMode.current
    val effectiveGlass = resolveEffectiveGlassMode()
    val useGlass = backdrop != null &&
        effectiveGlass != GlassEffectMode.OFF &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val (topColor, bottomColor) = when (data.kind) {
        BitToastKind.SUCCESS -> Color(0xFF339E52) to Color(0xFF1F7A3B)
        BitToastKind.ERROR -> Color(0xFFD63B3E) to Color(0xFFA82326)
        BitToastKind.INFO -> if (isDark) {
            Color(0xFF38383C) to Color(0xFF262629)
        } else {
            Color(0xFF2C2C2E) to Color(0xFF1C1C1E)
        }
    }
    val gradientBrush = Brush.verticalGradient(
        colors = listOf(
            topColor.copy(alpha = when {
                useGlass -> 0.84f
                effectiveGlass == GlassEffectMode.OFF -> 1.0f
                else -> 0.94f
            }),
            bottomColor.copy(alpha = when {
                useGlass -> 0.90f
                effectiveGlass == GlassEffectMode.OFF -> 1.0f
                else -> 0.96f
            })
        )
    )
    val rimColor = Color.White.copy(alpha = if (data.kind == BitToastKind.INFO) 0.20f else 0.30f)

    val iconVector = when (data.kind) {
        BitToastKind.SUCCESS -> TnIcons.CircleCheckCutout
        BitToastKind.ERROR -> TnIcons.AlertCircleCutout
        BitToastKind.INFO -> TnIcons.InfoCircleCutout
    }

    val surfaceModifier = if (useGlass && backdrop != null) {
        Modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                effects = {
                    vibrancy()
                    blur(6.dp.toPx())
                    if (effectiveGlass == GlassEffectMode.ON) {
                        lens(
                            refractionHeight = 10.dp.toPx(),
                            refractionAmount = 20.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = false
                        )
                    }
                },
                highlight = { Highlight.Default },
                shadow = { Shadow.Default },
                onDrawSurface = {
                    drawRect(brush = gradientBrush, size = size)
                }
            )
            .border(0.75.dp, rimColor, CircleShape)
    } else {
        Modifier
            .shadow(elevation = 8.dp, shape = CircleShape, clip = false)
            .clip(CircleShape)
            .background(brush = gradientBrush, shape = CircleShape)
            .border(0.75.dp, rimColor, CircleShape)
    }

    Row(
        modifier = Modifier
            .widthIn(min = 120.dp, max = 340.dp)
            .defaultMinSize(minHeight = 42.dp)
            .then(surfaceModifier)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(start = 12.dp, end = 16.dp, top = 9.dp, bottom = 9.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        Icon(
            imageVector = iconVector,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = data.message,
            fontFamily = FontFamily.Default,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.sp,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
