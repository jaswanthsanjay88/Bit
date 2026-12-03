package com.bit.ui.onboarding

import androidx.compose.ui.unit.dp
import com.bit.models.vault.ChatInfo
import com.bit.ui.bitbot.AvatarPalette
import com.bit.ui.components.DesignTokens
import com.bit.ui.screen.home.buildGroupedChatsMap
import com.bit.ui.theme.AvatarPrefs
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies Reveal-style sidebar tokens, Offline mode drawer filtering,
 * and WCAG >= 4.5:1 hero container text contrast across every AvatarPalette color & M3 theme.
 */
class RevealSidebarAndHeroContrastTest {

    @Test
    fun revealSidebarTokens_matchSpecification() {
        assertEquals(0.83f, DesignTokens.SidebarWidthFraction, 0.001f)
        assertEquals(36.dp, DesignTokens.MainCornerRadiusOnSidebarOpen)
        assertEquals(0.97f, DesignTokens.MainScaleOnSidebarOpen, 0.001f)
        assertEquals((-96).dp, DesignTokens.SidebarParallaxOffsetDp)
        assertEquals(0.50f, DesignTokens.SidebarParallaxMinAlpha, 0.001f)
        assertEquals(0.16f, DesignTokens.SidebarScrimAlpha, 0.001f)
        assertEquals(0.45f, DesignTokens.SidebarSnapThreshold, 0.001f)
        assertEquals(24.dp, DesignTokens.SidebarEdgeDragZoneDp)
        assertEquals(150, DesignTokens.SidebarReducedCrossfadeMs)
        assertEquals(0.45f, DesignTokens.SidebarSpringResponseSec, 0.001f)
        assertEquals(0.88f, DesignTokens.SidebarSpringDampingRatio, 0.001f)
    }

    @Test
    fun buildGroupedChatsMap_usesEarlierLabelAndHidesAutomationsInOfflineMode() {
        val now = System.currentTimeMillis()
        val oldChat = ChatInfo(chatId = "old", title = "Old note", createdAt = 1_000L, lastMessageTime = 1_000L, messageCount = 2)
        val autoChat = ChatInfo(chatId = "auto", title = "Daily brief", createdAt = now, lastMessageTime = now, messageCount = 1, origin = "automation")

        val agentGroups = buildGroupedChatsMap(
            looseChats = listOf(oldChat, autoChat),
            allChats = listOf(oldChat, autoChat),
            pinnedChatIds = emptySet(),
            includeAutomations = true
        )
        assertTrue(agentGroups.containsKey("Earlier"))
        assertFalse(agentGroups.containsKey("Older"))
        assertTrue(agentGroups.containsKey("Automations"))

        val offlineGroups = buildGroupedChatsMap(
            looseChats = listOf(oldChat, autoChat),
            allChats = listOf(oldChat, autoChat),
            pinnedChatIds = emptySet(),
            includeAutomations = false
        )
        assertTrue(offlineGroups.containsKey("Earlier"))
        assertFalse(offlineGroups.containsKey("Automations"))
    }

    @Test
    fun heroFieldColors_maintainAccessibleContrastAcrossAllAvatarSwatchesAndModes() {
        val colorIds = listOf(AvatarPalette.ID_WHITE, AvatarPalette.ID_THEME) +
            AvatarPalette.presets.map { it.id }

        BitPresetThemes.forEach { preset ->
            listOf(
                Triple("light", preset.lightScheme, false to false),
                Triple("dark", preset.darkScheme, true to false),
                Triple("amoled", preset.amoledScheme, true to true)
            ).forEach { (modeName, scheme, flags) ->
                val (isDark, isAmoled) = flags
                colorIds.forEach { colorId ->
                    val heroColors = resolveOnboardingHeroColors(
                        avatarPrefs = AvatarPrefs(colorId = colorId),
                        scheme = scheme,
                        isDark = isDark,
                        isAmoled = isAmoled
                    )
                    val ratio = contrastRatio(heroColors.onContainer, heroColors.container)
                    assertTrue(
                        "[${preset.id}/$modeName/$colorId] onContainer contrast ($ratio) must be >= 4.5",
                        ratio >= 4.5f
                    )
                }
            }
        }
    }
}
