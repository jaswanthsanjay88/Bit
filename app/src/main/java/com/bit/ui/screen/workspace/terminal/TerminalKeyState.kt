package com.bit.ui.screen.workspace.terminal

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Sticky modifier on the extra-keys row: off, on for the next key, or locked on. */
enum class Latch { OFF, ONCE, LOCKED }

@Stable
class TerminalKeyState {
    var ctrl by mutableStateOf(Latch.OFF)
    var alt by mutableStateOf(Latch.OFF)
    var showFunctionKeys by mutableStateOf(false)

    val modifiers: KeyModifiers get() = KeyModifiers(ctrl = ctrl != Latch.OFF, alt = alt != Latch.OFF)

    /** One-shot modifiers turn off after a key; locked ones stay. */
    fun consume() {
        if (ctrl == Latch.ONCE) ctrl = Latch.OFF
        if (alt == Latch.ONCE) alt = Latch.OFF
    }

    companion object {
        fun next(latch: Latch) = when (latch) {
            Latch.OFF -> Latch.ONCE
            Latch.ONCE -> Latch.LOCKED
            Latch.LOCKED -> Latch.OFF
        }
    }
}
