package com.bit.notification

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.bit.agent.runtime.AgentPendingAlert
import java.util.Locale

/**
 * Android 16+ ("Baklava") Promoted Ongoing Notifications ("Live Updates") helpers.
 *
 * Pure policy/label functions are kept parameterised so they can be unit-tested on JVM
 * without a device, matching AndroidHarness's LiveUpdate semantics.
 */
object LiveUpdateSupport {

    const val IDLE_STATUS = "Idle"
    const val BACKGROUND_IDLE_STATUS = "Running in background"

    /**
     * Active-only promotion gate: idle foreground services must never be promoted into an
     * empty OS status-bar pill / Now Bar / Live Alert chip.
     */
    fun isLiveUpdatePromotable(
        alertsEnabled: Boolean,
        liveUpdatesEnabled: Boolean,
        isActive: Boolean,
        statusText: String,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        val normalized = statusText.trim()
        return alertsEnabled &&
            liveUpdatesEnabled &&
            isActive &&
            normalized.isNotBlank() &&
            normalized != IDLE_STATUS &&
            normalized != BACKGROUND_IDLE_STATUS &&
            sdkInt >= Build.VERSION_CODES.BAKLAVA
    }

    /**
     * Short glanceable chip label (1–2 words) for collapsed OS Live Alert / Now Bar / status-bar pills.
     */
    fun liveUpdateShortLabel(
        status: String,
        pendingAlert: AgentPendingAlert? = null
    ): String? {
        if (pendingAlert != null) {
            return if (pendingAlert.isQuestion) "Reply" else "Approve"
        }
        val line = status.lineSequence().firstOrNull()?.trim().orEmpty()
        return when {
            line.startsWith("Waiting for your approval", ignoreCase = true) ||
                line.startsWith("Needs approval", ignoreCase = true) -> "Approve"
            line.startsWith("Waiting for your answer", ignoreCase = true) ||
                line.startsWith("Waiting for answer", ignoreCase = true) -> "Reply"
            line.startsWith("Installing", ignoreCase = true) -> "Install"
            line.startsWith("Retrying", ignoreCase = true) ||
                line.startsWith("Model response delayed", ignoreCase = true) ||
                line.startsWith("Waiting for the model", ignoreCase = true) -> "Retry"
            line.startsWith("Thinking", ignoreCase = true) ||
                line.startsWith("Agent initializing", ignoreCase = true) -> "Think"
            line.startsWith("Writing response", ignoreCase = true) ||
                line.startsWith("Responding", ignoreCase = true) -> "Write"
            line.startsWith("Generating code", ignoreCase = true) ||
                line.startsWith("Writing", ignoreCase = true) ||
                line.startsWith("Editing", ignoreCase = true) -> "Coding"
            line.startsWith("Reading", ignoreCase = true) ||
                line.startsWith("Searching", ignoreCase = true) ||
                line.startsWith("Listing", ignoreCase = true) -> "Read"
            line.startsWith("Working", ignoreCase = true) ||
                line.startsWith("Running", ignoreCase = true) ||
                line.startsWith("BIT is working", ignoreCase = true) ||
                line.startsWith("Executing", ignoreCase = true) -> "Working"
            line == IDLE_STATUS || line == BACKGROUND_IDLE_STATUS || line.isEmpty() -> "Running"
            else -> null
        }
    }

    fun liveUpdateFallbackText(status: String): String =
        status.lineSequence().firstOrNull()?.trim().orEmpty().take(24)

    fun liveUpdateShortText(
        status: String,
        pendingAlert: AgentPendingAlert? = null
    ): String = liveUpdateShortLabel(status, pendingAlert)
        ?: liveUpdateFallbackText(status).ifBlank { "Working" }

    enum class LiveUpdateVendor(
        val label: String,
        val steps: String
    ) {
        SAMSUNG(
            label = "Samsung One UI",
            steps = "Samsung shows these as Now Bar cards. If the card only appears in the notification shade, open Developer options and turn on \"Live notifications for all apps\", then reopen BIT."
        ),
        GOOGLE(
            label = "Pixel / stock Android",
            steps = "Pixel and stock Android 16 show these as Live updates on the lock screen and in the status bar. Allow live updates for BIT in notification settings."
        ),
        XIAOMI(
            label = "Xiaomi HyperOS",
            steps = "HyperOS may not surface third-party live updates yet. BIT notifications still work; if HyperOS adds support this card will appear automatically."
        ),
        COLOR_OS(
            label = "OnePlus / OPPO / realme",
            steps = "ColorOS and OxygenOS call these Live alerts. Allow live alerts for BIT in Settings -> Notifications & status bar, then start a run."
        ),
        ORIGIN_OS(
            label = "vivo / iQOO",
            steps = "OriginOS may not surface third-party live updates yet. The ongoing notification still works, and this card appears automatically once supported."
        ),
        MAGIC_OS(
            label = "HONOR MagicOS",
            steps = "MagicOS may not surface third-party live updates yet. The ongoing notification still works, and this card appears automatically once supported."
        ),
        NEAR_STOCK(
            label = "Near-stock Android",
            steps = "This device runs near-stock Android 16. Allow live updates for BIT in notification settings."
        ),
        OTHER(
            label = "Android",
            steps = "If your Android 16 device supports live updates, allow them for BIT in notification settings. Otherwise the ongoing notification still works."
        )
    }

    fun detectLiveUpdateVendor(manufacturer: String, brand: String): LiveUpdateVendor {
        val id = "$manufacturer $brand".lowercase(Locale.ROOT)
        fun any(vararg keys: String) = keys.any { it in id }
        return when {
            any("samsung") -> LiveUpdateVendor.SAMSUNG
            any("google") -> LiveUpdateVendor.GOOGLE
            any("xiaomi", "redmi", "poco") -> LiveUpdateVendor.XIAOMI
            any("oneplus", "oppo", "realme") -> LiveUpdateVendor.COLOR_OS
            any("vivo", "iqoo") -> LiveUpdateVendor.ORIGIN_OS
            any("honor") -> LiveUpdateVendor.MAGIC_OS
            any("motorola", "moto", "nothing", "sony", "asus", "nokia", "lenovo") -> LiveUpdateVendor.NEAR_STOCK
            else -> LiveUpdateVendor.OTHER
        }
    }

    val liveUpdateVendor: LiveUpdateVendor
        get() = detectLiveUpdateVendor(Build.MANUFACTURER, Build.BRAND)

    fun liveUpdateDeviceName(
        manufacturer: String = Build.MANUFACTURER,
        model: String = Build.MODEL
    ): String {
        val mfr = manufacturer.trim().replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }
        val mdl = model.trim()
        return if (mfr.isEmpty()) mdl else if (mdl.startsWith(mfr, ignoreCase = true)) mdl else "$mfr $mdl"
    }

    enum class LiveUpdateState(val description: String) {
        READY("Live updates are allowed for BIT on this device."),
        BLOCKED("Android has not allowed live updates for BIT yet. Enable them in notification settings below."),
        UNSUPPORTED("Live updates need Android 16 or newer.")
    }

    fun liveUpdateState(context: Context): LiveUpdateState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return LiveUpdateState.UNSUPPORTED
        }
        val allowed = runCatching {
            context.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications()
        }.getOrNull()
        return if (allowed == true) LiveUpdateState.READY else LiveUpdateState.BLOCKED
    }

    fun openLiveUpdateSettings(context: Context) {
        val pkg = context.packageName
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                )
            }
            if (liveUpdateVendor == LiveUpdateVendor.XIAOMI) {
                add(
                    Intent("miui.intent.action.APP_NOTIFICATION_SETTINGS")
                        .putExtra("extra_pkgname", pkg)
                )
            }
            add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            )
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:$pkg"))
            )
        }
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }
}
