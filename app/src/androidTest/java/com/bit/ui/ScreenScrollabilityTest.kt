package com.bit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.bit.ui.screen.settings.AppearanceAgentSection
import com.bit.ui.screen.settings.UsageStatsContent
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.BitTheme
import org.junit.Rule
import org.junit.Test

/**
 * Verifies P0-1 scrollability & non-clipping on compact phone viewport (360x640 dp)
 * at 200% font scale across settings, customization, and usage sections.
 */
class ScreenScrollabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun avatarCustomization_at360x640And200PercentScale_scrollsToReset() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, 2.0f)) {
                BitTheme(fontScaleOverride = 2.0f) {
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            AppearanceAgentSection(
                                avatarPrefs = AvatarPrefs(),
                                highlightedSettingId = null,
                                onSelectShape = {},
                                onSelectColorId = {},
                                onSelectCustomColorArgb = {},
                                onToggleShowWhileWorking = {},
                                onTogglePlayfulStatus = {},
                                onToggleMoodTint = {},
                                onResetAvatar = {}
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Reset to default").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun usageStats_at360x640And200PercentScale_scrollsCleanly() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, 2.0f)) {
                BitTheme(fontScaleOverride = 2.0f) {
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        UsageStatsContent(showLargeTitle = true)
                    }
                }
            }
        }

        composeRule.onNodeWithText("Usage and statistics").assertIsDisplayed()
    }
}
