package com.bit.ui.components

import androidx.compose.ui.text.style.LineHeightStyle
import com.bit.ui.theme.ChatLayoutPrefs
import com.bit.ui.theme.ChatSpacingPreset
import com.bit.ui.theme.createBitTypography
import com.bit.ui.theme.singleLineUiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HeaderTypographyIsolationTest {

    @Test
    fun `header and single-line UI typography uses centered lineHeightStyle without font padding`() {
        val typo = createBitTypography(scale = 1.0f)
        val headerStyles = listOf(
            typo.headlineLarge,
            typo.headlineMedium,
            typo.headlineSmall,
            typo.titleLarge,
            typo.titleMedium,
            typo.titleSmall,
            typo.labelLarge,
            typo.labelMedium,
            typo.labelSmall
        )
        headerStyles.forEach { style ->
            assertEquals(LineHeightStyle.Alignment.Center, style.lineHeightStyle?.alignment)
            assertEquals(LineHeightStyle.Trim.Both, style.lineHeightStyle?.trim)
            @Suppress("DEPRECATION")
            assertFalse(style.platformStyle?.paragraphStyle?.includeFontPadding ?: true)
        }
    }

    @Test
    fun `chat line spacing multiplier presets remain isolated from UI type scale`() {
        val compact = ChatLayoutPrefs(ChatSpacingPreset.COMPACT.lineSpacingMultiplier, ChatSpacingPreset.COMPACT.sideMarginDp)
        val comfortable = ChatLayoutPrefs(ChatSpacingPreset.COMFORTABLE.lineSpacingMultiplier, ChatSpacingPreset.COMFORTABLE.sideMarginDp)

        assertNotEquals(compact.lineSpacingMultiplier, comfortable.lineSpacingMultiplier, 0.01f)
        val typoA = createBitTypography(scale = 1.0f)
        val typoB = createBitTypography(scale = 2.0f)
        assertEquals(24f, typoA.titleLarge.lineHeight.value, 4.1f)
        assertEquals(typoA.titleLarge.lineHeight.value * 2f, typoB.titleLarge.lineHeight.value, 0.5f)
        val forced = singleLineUiStyle(typoB.titleLarge)
        assertEquals(LineHeightStyle.Alignment.Center, forced.lineHeightStyle?.alignment)
        assertEquals(LineHeightStyle.Trim.Both, forced.lineHeightStyle?.trim)
    }
}
