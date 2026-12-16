package com.bit

import com.bit.api.ModelPrices
import com.bit.data.AppSettingsDataStore
import com.bit.network.HttpClient
import com.bit.skills.SlashCommandResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class BitV220RegressionTest {

    @Test
    fun slashMenuIgnoresPastedFilePathsAndUrls() {
        assertNull(SlashCommandResolver.menuQuery("/storage/emulated/0/Download/test.kt fix this"))
        assertNull(SlashCommandResolver.menuQuery("/data/user/0/com.bit/files/workspace/app.kt"))
        assertNull(SlashCommandResolver.menuQuery("open /app/src/main.kt"))
        assertNull(SlashCommandResolver.menuQuery("check https://example.com/a/b"))
    }

    @Test
    fun slashMenuMatchesValidCommandsAndArgs() {
        val typing = SlashCommandResolver.menuQuery("/pl") as? SlashCommandResolver.MenuQuery.Typing
        assertNotNull(typing)
        assertEquals("pl", typing!!.query)

        val args = SlashCommandResolver.menuQuery("/plan refactor settings") as? SlashCommandResolver.MenuQuery.Arguments
        assertNotNull(args)
        assertEquals("/plan", args!!.command)
        assertEquals("refactor settings", args.args)
    }

    @Test
    fun modelPricesCalculatesCacheReadWriteAndFreeTiers() {
        val localCost = ModelPrices.estimate(
            model = "qwen3-8b-q4",
            totalInputTokens = 1_000_000L,
            outputTokens = 500_000L,
            isLocal = true
        )
        assertEquals(0.0, localCost, 0.0001)

        val freeCost = ModelPrices.estimate(
            model = "openrouter/model:free",
            totalInputTokens = 1_000_000L,
            outputTokens = 1_000_000L
        )
        assertEquals(0.0, freeCost, 0.0001)

        val sonnetCost = ModelPrices.estimate(
            model = "claude-sonnet-4.6",
            totalInputTokens = 1_000_000L,
            outputTokens = 500_000L,
            cachedTokens = 400_000L,
            cacheWriteTokens = 100_000L
        )
        // uncached = 500k * 3.0 = 1.50; cached = 400k * 0.3 = 0.12; write = 100k * 3.75 = 0.375; out = 500k * 15.0 = 7.50
        assertEquals(9.495, sonnetCost, 0.001)

        val peakMillis = ZonedDateTime.of(2026, 6, 15, 2, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val offPeakMillis = ZonedDateTime.of(2026, 6, 15, 18, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val deepSeekPeak = ModelPrices.estimateAt("deepseek-v3", 1_000_000L, 1_000_000L, atMillis = peakMillis)
        val deepSeekOff = ModelPrices.estimateAt("deepseek-v3", 1_000_000L, 1_000_000L, atMillis = offPeakMillis)
        assertEquals(deepSeekPeak * 0.5, deepSeekOff, 0.0001)
    }

    @Test
    fun networkProxySettingsValidatesHostPortAndBypassList() {
        val disabled = AppSettingsDataStore.NetworkProxySettings(enabled = false, host = "127.0.0.1", port = 8080)
        assertNull(disabled.toProxyConfigOrNull("secret"))

        val invalidPort = AppSettingsDataStore.NetworkProxySettings(enabled = true, host = "127.0.0.1", port = 0)
        assertNull(invalidPort.toProxyConfigOrNull(""))

        val valid = AppSettingsDataStore.NetworkProxySettings(
            enabled = true,
            type = HttpClient.ProxyType.SOCKS,
            host = "10.0.0.2",
            port = 1080,
            username = "user",
            bypassCsv = "localhost, 127.0.0.1, *.local"
        )
        val config = valid.toProxyConfigOrNull("pw")
        assertNotNull(config)
        assertEquals(HttpClient.ProxyType.SOCKS, config!!.type)
        assertEquals(1080, config.port)
        assertTrue(config.bypass.contains("*.local"))
    }
}
