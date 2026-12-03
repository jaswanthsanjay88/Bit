package com.bit.notification

import android.os.Build
import com.bit.agent.runtime.AgentPendingAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiveUpdateSupportTest {

    @Test
    fun `idle and disabled states never promote to Live Updates`() {
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = false,
                statusText = "Thinking...",
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = LiveUpdateSupport.IDLE_STATUS,
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = LiveUpdateSupport.BACKGROUND_IDLE_STATUS,
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = "   ",
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = false,
                isActive = true,
                statusText = "Thinking...",
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = false,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = "Thinking...",
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
        assertFalse(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = "Thinking...",
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM
            )
        )
    }

    @Test
    fun `active Baklava runs promote to Live Updates`() {
        assertTrue(
            LiveUpdateSupport.isLiveUpdatePromotable(
                alertsEnabled = true,
                liveUpdatesEnabled = true,
                isActive = true,
                statusText = "Thinking...",
                sdkInt = Build.VERSION_CODES.BAKLAVA
            )
        )
    }

    @Test
    fun `short critical chip labels map known states and truncate tool actions to 24 chars`() {
        assertEquals("Think", LiveUpdateSupport.liveUpdateShortText("Thinking..."))
        assertEquals("Write", LiveUpdateSupport.liveUpdateShortText("Writing response..."))
        assertEquals("Coding", LiveUpdateSupport.liveUpdateShortText("Generating code..."))
        assertEquals("Read", LiveUpdateSupport.liveUpdateShortText("Reading MainActivity.kt"))
        assertEquals("Approve", LiveUpdateSupport.liveUpdateShortText("Waiting for your approval"))
        assertEquals("Reply", LiveUpdateSupport.liveUpdateShortText("Waiting for your answer"))
        assertEquals("Retry", LiveUpdateSupport.liveUpdateShortText("Retrying (2/3)"))
        assertEquals("Working", LiveUpdateSupport.liveUpdateShortText("Working on workspace task"))

        val approvalAlert = AgentPendingAlert(
            sessionId = "chat-1",
            toolName = "shell",
            headline = "Run ./gradlew assembleDebug",
            isQuestion = false
        )
        assertEquals("Approve", LiveUpdateSupport.liveUpdateShortText("Thinking...", approvalAlert))

        val questionAlert = AgentPendingAlert(
            sessionId = "chat-1",
            toolName = "ask_user",
            headline = "Which flavor?",
            isQuestion = true
        )
        assertEquals("Reply", LiveUpdateSupport.liveUpdateShortText("Thinking...", questionAlert))

        val custom = LiveUpdateSupport.liveUpdateShortText("Analyzing very long module dependency graph\nline2")
        assertEquals(24, custom.length)
        assertEquals("Analyzing very long modu", custom)
    }

    @Test
    fun `vendor detection identifies major OEM skins`() {
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.SAMSUNG,
            LiveUpdateSupport.detectLiveUpdateVendor("samsung", "samsung")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.GOOGLE,
            LiveUpdateSupport.detectLiveUpdateVendor("Google", "google")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.COLOR_OS,
            LiveUpdateSupport.detectLiveUpdateVendor("OnePlus", "OnePlus")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.COLOR_OS,
            LiveUpdateSupport.detectLiveUpdateVendor("OPPO", "realme")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.XIAOMI,
            LiveUpdateSupport.detectLiveUpdateVendor("Xiaomi", "Redmi")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.ORIGIN_OS,
            LiveUpdateSupport.detectLiveUpdateVendor("vivo", "iQOO")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.MAGIC_OS,
            LiveUpdateSupport.detectLiveUpdateVendor("HONOR", "HONOR")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.NEAR_STOCK,
            LiveUpdateSupport.detectLiveUpdateVendor("Nothing", "Nothing")
        )
        assertEquals(
            LiveUpdateSupport.LiveUpdateVendor.OTHER,
            LiveUpdateSupport.detectLiveUpdateVendor("Infinix", "Infinix")
        )
        assertEquals("Google Pixel 9", LiveUpdateSupport.liveUpdateDeviceName("Google", "Pixel 9"))
        assertEquals("Google Pixel 9", LiveUpdateSupport.liveUpdateDeviceName("Google", "Google Pixel 9"))
    }

    @Test
    fun `bundled android-build and bit-environment skills include full reference bundles`() {
        val assetRoots = listOf(File("src/main/assets/skills"), File("app/src/main/assets/skills"))
        val skillsRoot = assetRoots.firstOrNull { it.isDirectory }
            ?: error("Could not locate assets/skills directory")

        val requiredFiles = listOf(
            "android-build/SKILL.md",
            "android-build/references/gradle-on-device.md",
            "android-build/references/release.md",
            "android-build/scripts/build-apk.sh",
            "android-build/templates/hello-java/AndroidManifest.xml",
            "android-build/templates/hello-java/gitignore.txt",
            "android-build/templates/hello-java/res/values/strings.xml",
            "android-build/templates/hello-java/src/com/example/hello/MainActivity.java",
            "bit-environment/SKILL.md",
            "bit-environment/references/device-access.md",
            "bit-environment/references/packages-and-builds.md",
            "bit-environment/references/integrations-and-sessions.md",
            "bit-environment/references/recovery-and-diagnostics.md",
            "bit-environment/references/workspaces-and-paths.md",
            "bit-environment/references/tools-and-workflows.md",
            "bit-environment/templates/environment-check.txt"
        )

        for (rel in requiredFiles) {
            val file = File(skillsRoot, rel)
            assertTrue("Missing bundled skill asset: $rel", file.isFile)
            assertTrue("Empty bundled skill asset: $rel", file.readText().isNotBlank())
        }
    }
}
