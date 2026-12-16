package com.bit.ui.components

import com.bit.data.AppMode
import com.bit.models.enums.ProviderType
import com.bit.ui.screen.settings.CodeActivityTotals
import com.bit.ui.screen.settings.InstalledModelMeta
import com.bit.ui.screen.settings.ModelPrices
import com.bit.ui.screen.settings.SETTINGS_SEARCH_INDEX
import com.bit.ui.screen.settings.StatsWindow
import com.bit.ui.screen.settings.UsageMessageRecord
import com.bit.ui.screen.settings.aggregateUsageRecords
import com.bit.ui.screen.settings.extractCodeLineDelta
import com.bit.ui.screen.settings.extractEffectiveTokens
import com.bit.ui.screen.settings.isCategoryVisibleInMode
import com.bit.ui.screen.settings.resolveModelUsageIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensAndSettingsUiTest {

    @Test
    fun `tab transition direction matches ordered tab indices`() {
        assertEquals(1, computeTabTransitionDirection(fromIndex = 0, toIndex = 2))
        assertEquals(-1, computeTabTransitionDirection(fromIndex = 3, toIndex = 1))
        assertEquals(0, computeTabTransitionDirection(fromIndex = 1, toIndex = 1))
    }

    @Test
    fun `tab transition timings enforce strict non-overlap within 260ms budget`() {
        assertTrue(
            "Exit must finish before enter starts so alpha is zero in between",
            TabTransitionTokens.OUT_DURATION_MS <= TabTransitionTokens.IN_DELAY_MS
        )
        assertTrue(
            "Total transition duration must stay within 260 ms",
            TabTransitionTokens.TOTAL_DURATION_MS <= 260
        )
        assertEquals(100, TabTransitionTokens.REDUCE_MOTION_DURATION_MS)
    }

    @Test
    fun `settings search index maps groups cleanly and places operating mode, site icons, and haptics correctly`() {
        val groups = SETTINGS_SEARCH_INDEX.map { it.groupName }.toSet()
        assertTrue("Guide" in groups)
        assertTrue("Models and chat" in groups)
        assertTrue("Agent and tools" in groups)
        assertTrue("System" in groups)
        assertTrue("About" in groups)

        val usageEntry = SETTINGS_SEARCH_INDEX.firstOrNull { it.id == "usage_stats" }
        assertEquals("System", usageEntry?.groupName)
        assertEquals("System", usageEntry?.categoryName)

        val siteIconsEntry = SETTINGS_SEARCH_INDEX.firstOrNull { it.id == "appearance_show_site_icons" }
        assertEquals("Show site icons", siteIconsEntry?.title)
        assertEquals("theme", siteIconsEntry?.categoryId)
        assertEquals("Appearance", siteIconsEntry?.categoryName)
        assertTrue(siteIconsEntry?.keywords?.any { it.contains("site icons") } == true)

        val opModeEntry = SETTINGS_SEARCH_INDEX.firstOrNull { it.id == "privacy_operating_mode" }
        assertEquals("operating_mode", opModeEntry?.categoryId)
        assertEquals("Models and chat", opModeEntry?.groupName)

        val hapticsEntry = SETTINGS_SEARCH_INDEX.firstOrNull { it.id == "system_haptics" }
        assertEquals("haptics", hapticsEntry?.categoryId)
        assertEquals("System", hapticsEntry?.groupName)
    }

    @Test
    fun `usage identity pricing and code diff helpers work accurately`() {
        val installed = mapOf(
            "local-uuid-1" to InstalledModelMeta(name = "Qwen 3.5 4B", providerType = ProviderType.GGUF)
        )
        val localIdentity = resolveModelUsageIdentity("local-uuid-1", installed)
        assertEquals("Qwen 3.5 4B", localIdentity.displayName)
        assertEquals("On-device", localIdentity.providerName)
        assertTrue(localIdentity.isFreeOrLocal)

        val geminiIdentity = resolveModelUsageIdentity("gemini-2.5-flash", installed)
        assertEquals("gemini-2.5-flash", geminiIdentity.displayName)
        assertEquals("Google Gemini", geminiIdentity.providerName)
        assertFalse(geminiIdentity.isFreeOrLocal)

        val freeIdentity = resolveModelUsageIdentity("free-openrouter:deepseek/deepseek-chat:free", installed)
        assertEquals("BIT Free Cloud", freeIdentity.providerName)
        assertTrue(freeIdentity.isFreeOrLocal)
        assertEquals(0.0, ModelPrices.estimatePrice(freeIdentity.displayName, 50_000, 10_000, 0, isFreeOrLocal = true), 0.0001)

        // Token fallback when only totalTokens was captured
        val (inTok, outTok) = extractEffectiveTokens(tokensEvaluated = 0, tokensPredicted = 0, reasoningTokens = 0, totalTokens = 420)
        assertEquals(0L, inTok)
        assertEquals(420L, outTok)

        // todo_write must be ignored; JSON edit/write counts real added and removed lines
        val todoDelta = extractCodeLineDelta("todo_write", """{"todos":[{"content":"task"}]}""")
        assertEquals(0L, todoDelta.edits)
        assertEquals(0L, todoDelta.added)

        val editDelta = extractCodeLineDelta("edit_file", """{"path":"A.kt","old_str":"a\nb","new_str":"c\nd\ne"}""")
        assertEquals(1L, editDelta.edits)
        assertEquals(3L, editDelta.added)
        assertEquals(2L, editDelta.removed)

        val snap = aggregateUsageRecords(
            records = listOf(
                UsageMessageRecord(
                    chatId = "c1",
                    timestamp = 500L,
                    modelId = "local-uuid-1",
                    tokensEvaluated = 100L,
                    tokensPredicted = 50L,
                    reasoningTokens = 0L,
                    totalTokens = 150L,
                    cachedTokens = 20L,
                    codeDelta = editDelta
                ),
                UsageMessageRecord(
                    chatId = "c2",
                    timestamp = 600L,
                    modelId = "gemini-2.5-flash",
                    tokensEvaluated = 0L,
                    tokensPredicted = 0L,
                    reasoningTokens = 0L,
                    totalTokens = 300L,
                    cachedTokens = 0L,
                    codeDelta = CodeActivityTotals()
                )
            ),
            window = StatsWindow(0L, 1000L),
            installedModels = installed
        )
        assertEquals(450L, snap.bundle.total)
        assertEquals(2L, snap.bundle.requests)
        assertEquals(2, snap.bundle.sessionCount)
        assertEquals(3L, snap.code.added)
        assertEquals(2L, snap.code.removed)
        assertEquals(1L, snap.code.edits)
        assertEquals(2, snap.byModel.size)
    }

    @Test
    fun `web access and services unlock when offline model is present even outside offline mode`() {
        assertTrue(isCategoryVisibleInMode("web_access", AppMode.OFFLINE))
        assertFalse(isCategoryVisibleInMode("web_access", AppMode.CLOUD, hasOfflineModel = false))
        assertFalse(isCategoryVisibleInMode("web_access", AppMode.BOTH, hasOfflineModel = false))
        assertTrue(isCategoryVisibleInMode("services", AppMode.OFFLINE))
        assertFalse(isCategoryVisibleInMode("services", AppMode.BOTH, hasOfflineModel = false))

        assertTrue(isCategoryVisibleInMode("web_access", AppMode.BOTH, hasOfflineModel = true))
        assertTrue(isCategoryVisibleInMode("services", AppMode.BOTH, hasOfflineModel = true))
        assertTrue(isCategoryVisibleInMode("hardware", AppMode.BOTH, hasOfflineModel = true))
    }
}
