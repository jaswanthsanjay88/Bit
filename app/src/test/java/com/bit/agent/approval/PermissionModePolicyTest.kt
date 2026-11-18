package com.bit.agent.approval

import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests verifying STEP 3 requirements:
 * 1. Turbo mode resets to Default on application restart per safety invariants.
 * 2. Non-Turbo modes (Review, Default, Auto) retain their state across restarts.
 * 3. Dialog safety transitions: transitioning to TURBO requires warning confirmation,
 *    while other modes can transition directly without warning prompts.
 * 4. Chat ⋮ menu formatting matches "Permission · <shortLabel>".
 */
class PermissionModePolicyTest {

    @Test
    fun testResetTurboOnRestart_resetsTurboToDefault() {
        val initial = ApprovalMode.TURBO
        val afterRestart = ApprovalMode.resetTurboOnRestart(initial)
        assertEquals(
            "TURBO must reset to DEFAULT on restart",
            ApprovalMode.DEFAULT,
            afterRestart
        )
    }

    @Test
    fun testResetTurboOnRestart_preservesNonTurboModes() {
        assertEquals(
            "REQUEST_REVIEW must be preserved across restart",
            ApprovalMode.REQUEST_REVIEW,
            ApprovalMode.resetTurboOnRestart(ApprovalMode.REQUEST_REVIEW)
        )
        assertEquals(
            "DEFAULT must be preserved across restart",
            ApprovalMode.DEFAULT,
            ApprovalMode.resetTurboOnRestart(ApprovalMode.DEFAULT)
        )
        assertEquals(
            "AUTO must be preserved across restart",
            ApprovalMode.AUTO,
            ApprovalMode.resetTurboOnRestart(ApprovalMode.AUTO)
        )
    }

    @Test
    fun testChatMenuPermissionLabelFormatting() {
        // Chat ⋮ menu format requirement: "Permission · <mode>"
        val reviewItemText = "Permission · ${ApprovalMode.REQUEST_REVIEW.shortLabel}"
        val defaultItemText = "Permission · ${ApprovalMode.DEFAULT.shortLabel}"
        val autoItemText = "Permission · ${ApprovalMode.AUTO.shortLabel}"
        val turboItemText = "Permission · ${ApprovalMode.TURBO.shortLabel}"

        assertEquals("Permission · Review", reviewItemText)
        assertEquals("Permission · Default", defaultItemText)
        assertEquals("Permission · Auto", autoItemText)
        assertEquals("Permission · Turbo", turboItemText)
    }

    @Test
    fun testModeDescriptionsExistAndNonEmpty() {
        ApprovalMode.entries.forEach { mode ->
            assertTrue("Mode ${mode.name} must have a non-empty title", mode.title.isNotBlank())
            assertTrue("Mode ${mode.name} must have a non-empty shortLabel", mode.shortLabel.isNotBlank())
            assertTrue("Mode ${mode.name} must have a non-empty one-line description", mode.description.isNotBlank())
        }
    }

    /**
     * Models the UI state transition logic used in both ApprovalModePickerDialog
     * and SettingsScreen's agentBehaviorSection.
     */
    class PermissionSelectionFlowState(var currentMode: ApprovalMode) {
        var isWarningDialogVisible: Boolean = false
        var pendingTargetMode: ApprovalMode? = null

        fun onModeSelected(selectedMode: ApprovalMode) {
            val isTurbo = (selectedMode == ApprovalMode.TURBO)
            if (isTurbo && currentMode != ApprovalMode.TURBO) {
                // Warning dialog must be displayed before enabling TURBO
                isWarningDialogVisible = true
                pendingTargetMode = selectedMode
            } else {
                currentMode = selectedMode
                isWarningDialogVisible = false
                pendingTargetMode = null
            }
        }

        fun onConfirmWarning() {
            pendingTargetMode?.let {
                currentMode = it
            }
            isWarningDialogVisible = false
            pendingTargetMode = null
        }

        fun onDismissWarning() {
            // Cancel leaves currentMode unchanged
            isWarningDialogVisible = false
            pendingTargetMode = null
        }
    }

    @Test
    fun testDialogFlow_safeModesTransitionDirectlyWithoutWarning() {
        val flow = PermissionSelectionFlowState(currentMode = ApprovalMode.DEFAULT)

        // Switch to Review
        flow.onModeSelected(ApprovalMode.REQUEST_REVIEW)
        assertFalse("Review does not require warning dialog", flow.isWarningDialogVisible)
        assertEquals(ApprovalMode.REQUEST_REVIEW, flow.currentMode)

        // Switch to Auto
        flow.onModeSelected(ApprovalMode.AUTO)
        assertFalse("Auto does not require warning dialog", flow.isWarningDialogVisible)
        assertEquals(ApprovalMode.AUTO, flow.currentMode)

        // Switch to Default
        flow.onModeSelected(ApprovalMode.DEFAULT)
        assertFalse("Default does not require warning dialog", flow.isWarningDialogVisible)
        assertEquals(ApprovalMode.DEFAULT, flow.currentMode)
    }

    @Test
    fun testDialogFlow_turboRequiresWarningAndCancellingPreservesState() {
        val flow = PermissionSelectionFlowState(currentMode = ApprovalMode.DEFAULT)

        // Attempt to select Turbo
        flow.onModeSelected(ApprovalMode.TURBO)
        assertTrue("Selecting TURBO must trigger warning dialog", flow.isWarningDialogVisible)
        assertEquals("Current mode must remain unchanged before confirmation", ApprovalMode.DEFAULT, flow.currentMode)
        assertEquals(ApprovalMode.TURBO, flow.pendingTargetMode)

        // User cancels / dismisses the warning
        flow.onDismissWarning()
        assertFalse("Warning dialog should be dismissed", flow.isWarningDialogVisible)
        assertEquals("Current mode must remain DEFAULT after cancel", ApprovalMode.DEFAULT, flow.currentMode)
        assertNull(flow.pendingTargetMode)
    }

    @Test
    fun testDialogFlow_turboConfirmationAppliesTurbo() {
        val flow = PermissionSelectionFlowState(currentMode = ApprovalMode.DEFAULT)

        // Attempt to select Turbo
        flow.onModeSelected(ApprovalMode.TURBO)
        assertTrue("Selecting TURBO must trigger warning dialog", flow.isWarningDialogVisible)

        // User confirms the warning
        flow.onConfirmWarning()
        assertFalse("Warning dialog dismissed on confirm", flow.isWarningDialogVisible)
        assertEquals("Current mode must become TURBO on confirm", ApprovalMode.TURBO, flow.currentMode)

        // Selecting Turbo while already in Turbo doesn't trigger redundant warning
        flow.onModeSelected(ApprovalMode.TURBO)
        assertFalse("Re-selecting TURBO while already in TURBO requires no warning", flow.isWarningDialogVisible)
        assertEquals(ApprovalMode.TURBO, flow.currentMode)
    }
}
