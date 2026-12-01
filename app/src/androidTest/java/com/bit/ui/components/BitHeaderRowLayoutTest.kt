package com.bit.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ChatLayoutPrefs
import com.bit.ui.theme.ChatSpacingPreset
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

class BitHeaderRowLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun assertHeaderVerticallyCentered(
        title: String,
        subtitle: String?,
        preset: ChatSpacingPreset,
        fontScale: Float
    ) {
        var tolerancePx = 2f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            tolerancePx = with(Density(baseDensity.density, fontScale)) { 1f * density } + 0.75f
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale)
            ) {
                BitTheme(
                    fontScaleOverride = fontScale,
                    appearanceOverride = AppearancePrefs(
                        chatLayout = ChatLayoutPrefs(
                            lineSpacingMultiplier = preset.lineSpacingMultiplier,
                            sideMarginDp = preset.sideMarginDp
                        ),
                        fontScale = fontScale
                    )
                ) {
                    BitHeaderRow(
                        title = title,
                        subtitle = subtitle,
                        onBack = {},
                        applyStatusBarInsets = false,
                        actions = {
                            FloatingGlassCircleButton(
                                icon = TnIcons.Search,
                                contentDescription = "Search",
                                onClick = {},
                                modifier = androidx.compose.ui.Modifier.testTag(BitHeaderDefaults.TAG_ACTION_CIRCLE)
                            )
                        }
                    )
                }
            }
        }

        val navBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_NAV_CIRCLE).fetchSemanticsNode().boundsInRoot
        val actionBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_ACTION_CIRCLE).fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_TITLE).fetchSemanticsNode().boundsInRoot

        val navCenterY = (navBounds.top + navBounds.bottom) / 2f
        val actionCenterY = (actionBounds.top + actionBounds.bottom) / 2f
        assertTrue(
            "Action circle centerY=$actionCenterY differed from nav circle centerY=$navCenterY",
            abs(navCenterY - actionCenterY) <= tolerancePx
        )

        if (subtitle == null) {
            val titleCenterY = (titleBounds.top + titleBounds.bottom) / 2f
            assertTrue(
                "Title '$title' centerY=$titleCenterY differed from circle centerY=$navCenterY (tol=$tolerancePx, preset=$preset, fontScale=$fontScale)",
                abs(titleCenterY - navCenterY) <= tolerancePx
            )
        } else {
            val subBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_SUBTITLE).fetchSemanticsNode().boundsInRoot
            val blockCenterY = (titleBounds.top + subBounds.bottom) / 2f
            assertTrue(
                "Two-line header '$title' block centerY=$blockCenterY differed from circle centerY=$navCenterY (tol=$tolerancePx, preset=$preset, fontScale=$fontScale)",
                abs(blockCenterY - navCenterY) <= tolerancePx
            )
        }
    }

    @Test
    fun modelStoreAndSubpages_headerTitleAlignedWithin1Dp_inCompactComfortableAnd200PercentScale() {
        val pages = listOf(
            "Model Store" to null,
            "Installed" to null,
            "Providers" to null,
            "Advanced" to null,
            "Bit Free (Kilo)" to "12 models, community gateway",
            "Settings" to null,
            "Usage and statistics" to null,
            "System Update" to null,
            "Learn BIT" to null,
            "Memory Vault" to null,
            "Automations" to "Background engine active",
            "Main Workspace" to "PRoot Sandbox Container",
            "My Chat" to "Main Workspace"
        )
        val matrix = listOf(
            ChatSpacingPreset.COMPACT to 1.0f,
            ChatSpacingPreset.COMFORTABLE to 1.0f,
            ChatSpacingPreset.COMFORTABLE to 2.0f
        )
        pages.forEach { (title, sub) ->
            matrix.forEach { (preset, scale) ->
                assertHeaderVerticallyCentered(title, sub, preset, scale)
            }
        }
    }

    @Test
    fun pageChrome_collapsedTitleCenteredWithin1Dp_withCirclesFixed() {
        var tolerancePx = 2f
        composeRule.setContent {
            val density = LocalDensity.current
            tolerancePx = density.density + 0.75f
            BitTheme {
                PageChrome(
                    title = "Model Store",
                    collapseProgress = 1f,
                    onBack = {},
                    onToggleSearch = {},
                    onRefresh = {}
                )
            }
        }
        val navBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_NAV_CIRCLE).fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithTag(BitHeaderDefaults.TAG_TITLE).fetchSemanticsNode().boundsInRoot
        val navCenterY = (navBounds.top + navBounds.bottom) / 2f
        val titleCenterY = (titleBounds.top + titleBounds.bottom) / 2f
        assertTrue(
            "PageChrome collapsed title centerY=$titleCenterY vs nav circle centerY=$navCenterY",
            abs(titleCenterY - navCenterY) <= tolerancePx
        )
    }
}
