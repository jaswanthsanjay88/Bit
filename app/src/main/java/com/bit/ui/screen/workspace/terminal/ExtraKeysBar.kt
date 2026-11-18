package com.bit.ui.screen.workspace.terminal

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ported from AndroidHarness workspace shell terminal:
 * ExtraKeysBar provides essential keys phone keyboards lack:
 * Esc, Tab, sticky Ctrl and Alt (OFF -> ONCE -> LOCKED), directional arrows
 * and paging with long-press auto-repeat, ^C interrupt key, and an expandable
 * function key row (F1-F12, Ins, Del, and programming symbols) behind Fn.
 */
@Composable
fun ExtraKeysBar(
    state: TerminalKeyState,
    onKey: (TermKey) -> Unit,
    onChar: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val animSpec = spring<Float>(dampingRatio = 0.8f, stiffness = 400f)

    Surface(
        color = scheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Expandable Function & Symbol Keys row
            AnimatedVisibility(
                visible = state.showFunctionKeys,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val fnKeys = listOf(
                        TermKey.F1, TermKey.F2, TermKey.F3, TermKey.F4, TermKey.F5, TermKey.F6,
                        TermKey.F7, TermKey.F8, TermKey.F9, TermKey.F10, TermKey.F11, TermKey.F12
                    )
                    fnKeys.forEachIndexed { i, key ->
                        KeyCap(label = "F${i + 1}", modifier = Modifier.width(48.dp)) { onKey(key) }
                    }
                    KeyCap(label = "INS", modifier = Modifier.width(48.dp)) { onKey(TermKey.INSERT) }
                    KeyCap(label = "DEL", modifier = Modifier.width(48.dp), repeat = true) { onKey(TermKey.DELETE) }
                    listOf("|", "~", "`", "\\", "{", "}", "[", "]", "<", ">", "&", "$", "*").forEach { symbol ->
                        KeyCap(label = symbol, modifier = Modifier.width(42.dp)) { onChar(symbol.codePointAt(0)) }
                    }
                }
            }

            // Row 1: Esc, Ctrl (latch), Alt (latch), Tab, Home, Up (repeat), End, PgUp (repeat)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                KeyCap("ESC") { onKey(TermKey.ESCAPE) }
                ModifierKey("CTRL", state.ctrl) { state.ctrl = TerminalKeyState.next(state.ctrl) }
                ModifierKey("ALT", state.alt) { state.alt = TerminalKeyState.next(state.alt) }
                KeyCap("TAB") { onKey(TermKey.TAB) }
                KeyCap("HOME") { onKey(TermKey.HOME) }
                KeyCap(null, icon = Icons.Filled.KeyboardArrowUp, description = "Up", repeat = true) { onKey(TermKey.UP) }
                KeyCap("END") { onKey(TermKey.END) }
                KeyCap("PGUP", repeat = true) { onKey(TermKey.PAGE_UP) }
            }

            // Row 2: Fn (toggle), ^C (interrupt, emphasized), /, -, Left (repeat), Down (repeat), Right (repeat), PgDn (repeat)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ModifierKey("FN", if (state.showFunctionKeys) Latch.ONCE else Latch.OFF) {
                    state.showFunctionKeys = !state.showFunctionKeys
                }
                KeyCap("^C", description = "Interrupt", emphasized = true) { onChar(3) }
                KeyCap("/") { onChar('/'.code) }
                KeyCap("-") { onChar('-'.code) }
                KeyCap(null, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft, description = "Left", repeat = true) { onKey(TermKey.LEFT) }
                KeyCap(null, icon = Icons.Filled.KeyboardArrowDown, description = "Down", repeat = true) { onKey(TermKey.DOWN) }
                KeyCap(null, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight, description = "Right", repeat = true) { onKey(TermKey.RIGHT) }
                KeyCap("PGDN", repeat = true) { onKey(TermKey.PAGE_DOWN) }
            }
        }
    }
}

/** Key with expressive morph, haptics, and auto-repeating on long-press. */
@Composable
private fun RowScope.KeyCap(
    label: String?,
    modifier: Modifier = Modifier.weight(1f),
    icon: ImageVector? = null,
    description: String? = null,
    repeat: Boolean = false,
    emphasized: Boolean = false,
    onPress: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 6.dp else 12.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
        label = "keyCorner"
    )
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    val container = when {
        pressed -> scheme.primary
        emphasized -> scheme.errorContainer
        else -> scheme.surfaceContainerHighest
    }
    val content = when {
        pressed -> scheme.onPrimary
        emphasized -> scheme.onErrorContainer
        else -> scheme.onSurface
    }

    Surface(
        shape = RoundedCornerShape(corner),
        color = container,
        contentColor = content,
        modifier = modifier
            .height(40.dp)
            .semantics {
                role = Role.Button
                (description ?: label)?.let { contentDescription = it }
            }
            .indication(interactions, ripple())
            .pointerInput(onPress, repeat) {
                detectTapGestures(onPress = { offset ->
                    val press = PressInteraction.Press(offset)
                    interactions.emit(press)
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onPress()
                    val repeater = if (repeat) scope.launch {
                        delay(420)
                        while (true) {
                            onPress()
                            delay(50)
                        }
                    } else null
                    val released = tryAwaitRelease()
                    repeater?.cancel()
                    interactions.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                })
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
            } else if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.SemiBold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** Sticky modifier key: one tap for next key (ONCE), second to lock (LOCKED), third to release (OFF). */
@Composable
private fun RowScope.ModifierKey(
    label: String,
    latch: Latch,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val view = LocalView.current

    val isChecked = latch != Latch.OFF
    val containerColor = when (latch) {
        Latch.OFF -> scheme.surfaceContainerHigh
        Latch.ONCE -> scheme.primaryContainer
        Latch.LOCKED -> scheme.primary
    }
    val contentColor = when (latch) {
        Latch.OFF -> scheme.onSurface
        Latch.ONCE -> scheme.onPrimaryContainer
        Latch.LOCKED -> scheme.onPrimary
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier
            .weight(1f)
            .height(40.dp)
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onToggle()
            }
            .semantics {
                role = Role.Button
                contentDescription = "$label modifier ${latch.name.lowercase()}"
            },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (latch == Latch.LOCKED) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = "Locked",
                    modifier = Modifier.size(10.dp).padding(end = 2.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
