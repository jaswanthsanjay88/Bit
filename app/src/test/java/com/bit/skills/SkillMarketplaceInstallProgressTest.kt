package com.bit.skills

import com.bit.ui.components.GetButtonState
import com.bit.ui.screen.settings.SkillInstallStatus
import com.bit.ui.screen.settings.resolveSkillActionButtonState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillMarketplaceInstallProgressTest {

    @Test
    fun resolveSkillActionButtonState_mapsAllInstallPhasesCleanly() {
        assertEquals(
            GetButtonState.Available,
            resolveSkillActionButtonState(isInstalled = false, installStatus = null)
        )
        assertEquals(
            GetButtonState.Processing,
            resolveSkillActionButtonState(
                isInstalled = false,
                installStatus = SkillInstallStatus(progress = null, statusText = "Connecting…")
            )
        )
        assertEquals(
            GetButtonState.Downloading(0.45f),
            resolveSkillActionButtonState(
                isInstalled = false,
                installStatus = SkillInstallStatus(progress = 0.45f, statusText = "Downloading…")
            )
        )
        assertEquals(
            GetButtonState.Downloading(1f),
            resolveSkillActionButtonState(
                isInstalled = false,
                installStatus = SkillInstallStatus(progress = 1.4f, statusText = "Installed")
            )
        )
        assertEquals(
            GetButtonState.Installed,
            resolveSkillActionButtonState(
                isInstalled = true,
                installStatus = SkillInstallStatus(progress = 0.8f, statusText = "Installed")
            )
        )
    }

    @Test
    fun computeRepoDownloadProgress_supportsDeterminateAndZipStreamModes() {
        val (p1, label1) = SkillMarketplaceCatalog.computeRepoDownloadProgress(filesDownloaded = 2, totalFiles = 4)
        assertTrue("Expected determinate progress > 0.12f, got $p1", p1 > 0.45f && p1 < 0.6f)
        assertEquals("Downloading 2/4…", label1)

        val (pZip1, labelZip1) = SkillMarketplaceCatalog.computeRepoDownloadProgress(filesDownloaded = 1, totalFiles = 1)
        val (pZip4, labelZip4) = SkillMarketplaceCatalog.computeRepoDownloadProgress(filesDownloaded = 4, totalFiles = 4)
        assertTrue("Asymptotic zip progress must strictly increase ($pZip1 -> $pZip4)", pZip4 > pZip1)
        assertTrue(pZip4 <= 0.85f)
        assertEquals("Downloading 1 files…", labelZip1)
        assertEquals("Downloading 4 files…", labelZip4)
    }
}
