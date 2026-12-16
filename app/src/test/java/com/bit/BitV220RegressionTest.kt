package com.bit

import com.bit.api.ModelPrices
import com.bit.data.AppSettingsDataStore
import com.bit.global.CpuTopology
import com.bit.global.DeviceTuner
import com.bit.global.HardwareProfile
import com.bit.global.PerformanceMode
import com.bit.network.HttpClient
import com.bit.skills.SlashCommandResolver
import com.bit.update.ForegroundUpdateChecks
import com.bit.update.GithubApiFactory
import com.bit.update.GithubAsset
import com.bit.update.GithubRelease
import com.bit.update.UpdateChecker
import com.bit.update.UpdateDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun updateVersionComparisonHandlesSemverAndPrerelease() {
        assertTrue(UpdateChecker.isNewerVersion("2.2.0-beta.3", "2.2.0"))
        assertTrue(UpdateChecker.isNewerVersion("2.2.0-beta.3", "2.2.0-beta.4"))
        assertTrue(UpdateChecker.isNewerVersion("2.2.0", "2.2.1"))
        assertFalse(UpdateChecker.isNewerVersion("2.2.0", "2.2.0-beta.9"))
        assertFalse(UpdateChecker.isNewerVersion("2.2.0", "v2.2.0"))
    }

    @Test
    fun updateReleaseSelectionPrefersMatchingAbiAndValidUrl() {
        assertEquals("Bit", GithubApiFactory.REPO)
        val trustedPrefix = "https://github.com/jaswanthsanjay88/Bit/releases/download/v2.2.1"
        val older = GithubRelease(
            tagName = "v2.2.0",
            name = "2.2.0",
            body = null,
            assets = listOf(
                GithubAsset("app-arm64-v8a-release.apk", "$trustedPrefix/app-arm64-v8a-release.apk", 10L, "application/vnd.android.package-archive")
            ),
            htmlUrl = "https://github.com/jaswanthsanjay88/Bit/releases/tag/v2.2.0"
        )
        val newer = GithubRelease(
            tagName = "v2.2.1",
            name = "2.2.1",
            body = "Fixes",
            assets = listOf(
                GithubAsset("app-armeabi-v7a-release.apk", "$trustedPrefix/app-armeabi-v7a-release.apk", 10L, "application/vnd.android.package-archive"),
                GithubAsset("app-arm64-v8a-release.apk", "$trustedPrefix/app-arm64-v8a-release.apk", 12L, "application/vnd.android.package-archive")
            ),
            htmlUrl = "https://github.com/jaswanthsanjay88/Bit/releases/tag/v2.2.1"
        )
        val draft = newer.copy(tagName = "v2.3.0", draft = true)

        val chosen = UpdateChecker.selectLatestRelease(
            releases = listOf(older, draft, newer),
            currentVersion = "2.2.0",
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
        )
        assertNotNull(chosen)
        assertEquals("v2.2.1", chosen!!.first.tagName)
        assertEquals("app-arm64-v8a-release.apk", chosen.second.name)
        assertFalse(UpdateDownloader.isTrustedReleaseDownloadUrl("https://evil.example.com/bit.apk"))
        assertTrue(UpdateDownloader.isTrustedReleaseDownloadUrl("$trustedPrefix/app-arm64-v8a-release.apk"))
        assertTrue(ForegroundUpdateChecks.shouldSkipCheck(nowMs = 120_000L, lastSuccessfulCheckAtMs = 90_000L))
        assertFalse(ForegroundUpdateChecks.shouldSkipCheck(nowMs = 200_000L, lastSuccessfulCheckAtMs = 90_000L))
    }

    @Test
    fun deviceTunerDefaultsToPerformanceMode() {
        val profile = HardwareProfile(
            totalRamMB = 8192,
            availableRamMB = 4096,
            cpuCores = 8,
            cpuArch = "arm64-v8a",
            isLowRamDevice = false,
            sdkVersion = 34,
            deviceModel = "TestDevice",
            scanTimestamp = 0L,
            cpuTopology = CpuTopology(primeCoreCount = 1, performanceCoreCount = 3, efficiencyCoreCount = 4, scanSucceeded = true)
        )
        val defaultParams = DeviceTuner.tune(profile, modelSizeMB = 1200, modelName = "test-q4")
        val perfParams = DeviceTuner.tune(profile, modelSizeMB = 1200, modelName = "test-q4", mode = PerformanceMode.PERFORMANCE)
        assertEquals(perfParams.threads, defaultParams.threads)
        assertEquals(perfParams.batchSize, defaultParams.batchSize)
    }
}
