package com.bit.ui.screen.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.SnackbarHostState
import com.bit.viewmodel.SettingsViewModel

/**
 * Legacy helper delegating to [AppearanceSettingsScreen] so all callers share one merged
 * Appearance experience without duplicate UI or the removed Typography preview card.
 */
internal fun LazyListScope.themeSettingsSection(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    highlightedSettingId: String? = null,
    onHighlightConsumed: () -> Unit = {}
) {
    item(key = "merged_appearance_host") {
        AppearanceSettingsScreen(
            viewModel = viewModel,
            snackbarHostState = snackbarHostState,
            highlightedSettingId = highlightedSettingId,
            onHighlightConsumed = onHighlightConsumed,
            modifier = androidx.compose.ui.Modifier.fillParentMaxHeight()
        )
    }
}

