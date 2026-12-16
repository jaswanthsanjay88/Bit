package com.bit.ui.composer

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposerStateTest {

    @Test
    fun `deriveComposerMode maps running and content booleans accurately`() {
        assertEquals(ComposerMode.Idle, deriveComposerMode(isRunning = false, hasContent = false))
        assertEquals(ComposerMode.Typing, deriveComposerMode(isRunning = false, hasContent = true))
        assertEquals(ComposerMode.Running, deriveComposerMode(isRunning = true, hasContent = false))
        assertEquals(ComposerMode.RunningTyping, deriveComposerMode(isRunning = true, hasContent = true))
    }

    @Test
    fun `derivePrimaryAction swaps cleanly across idle typing and running`() {
        assertEquals(ComposerPrimaryAction.Voice, derivePrimaryAction(ComposerMode.Idle))
        assertEquals(ComposerPrimaryAction.Send, derivePrimaryAction(ComposerMode.Typing))
        assertEquals(ComposerPrimaryAction.Stop, derivePrimaryAction(ComposerMode.Running))
        assertEquals(ComposerPrimaryAction.Send, derivePrimaryAction(ComposerMode.RunningTyping))
        assertEquals(true, showPrimaryActionButton(ComposerMode.Idle))
        assertEquals(true, showPrimaryActionButton(ComposerMode.Typing))
        assertEquals(true, showPrimaryActionButton(ComposerMode.Running))
        assertEquals(true, showPrimaryActionButton(ComposerMode.RunningTyping))
    }

    @Test
    fun `resolveComposerPlaceholder matches running, plan, and home copy`() {
        assertEquals(
            "Describe what to plan...",
            resolveComposerPlaceholder(
                isRunning = false,
                attachedSkillName = null,
                isImageMode = false,
                isExpanded = false,
                isPlanMode = true
            )
        )
        assertEquals(
            "Plan, ask, build...",
            resolveComposerPlaceholder(
                isRunning = false,
                attachedSkillName = null,
                isImageMode = false,
                isExpanded = false
            )
        )
        assertEquals(
            "Queue a follow-up...",
            resolveComposerPlaceholder(
                isRunning = true,
                attachedSkillName = null,
                isImageMode = false,
                isExpanded = false
            )
        )
        assertEquals(
            "Instructions for Debug...",
            resolveComposerPlaceholder(
                isRunning = false,
                attachedSkillName = "Debug",
                isImageMode = false,
                isExpanded = true
            )
        )
        assertEquals(
            "Describe the image...",
            resolveComposerPlaceholder(
                isRunning = false,
                attachedSkillName = null,
                isImageMode = true,
                isExpanded = true
            )
        )
        assertEquals(
            "Describe the image...",
            resolveComposerPlaceholder(
                isRunning = false,
                attachedSkillName = null,
                isImageMode = true,
                isExpanded = false
            )
        )
        assertEquals(
            "Generating image...",
            resolveComposerPlaceholder(
                isRunning = true,
                attachedSkillName = null,
                isImageMode = true,
                isExpanded = false
            )
        )
    }

    @Test
    fun `motion specs stay aligned with calibrated damping and stiffness`() {
        assertEquals(0.82f, ComposerMotion.EXPAND_DAMPING_RATIO, 0.001f)
        assertEquals(195f, ComposerMotion.EXPAND_STIFFNESS, 0.001f)
        assertEquals(1.0f, ComposerMotion.COLLAPSE_DAMPING_RATIO, 0.001f)
        assertEquals(322f, ComposerMotion.COLLAPSE_STIFFNESS, 0.001f)
        assertEquals(0.9f, ComposerMotion.DRAG_RELEASE_DAMPING_RATIO, 0.001f)
        assertEquals(322f, ComposerMotion.DRAG_RELEASE_STIFFNESS, 0.001f)
        assertEquals(0.8f, ComposerMotion.BUTTON_SWAP_DAMPING_RATIO, 0.001f)
        assertEquals(632f, ComposerMotion.BUTTON_SWAP_STIFFNESS, 0.001f)
        assertEquals(100, ComposerMotion.REDUCE_MOTION_DURATION_MS)
        assertEquals(54f, ComposerMotion.CollapsedPillHeight.value, 0.01f)
        assertEquals(24f, ComposerMotion.ExpandedCornerRadius.value, 0.01f)
        assertEquals(10f, ComposerMotion.HorizontalInset.value, 0.01f)
        assertEquals(0.38f, ComposerMotion.SCRIM_TARGET_ALPHA, 0.001f)
    }
}
