package com.bit.update

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.bit.BuildConfig

data class UpdateInfo(
    val version: String,
    val currentVersion: String,
    val title: String,
    val changelog: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val releasePageUrl: String,
    val apkSha256: String? = null,
    val isPrerelease: Boolean = false
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult()
    object UpToDate : UpdateCheckResult()
    object DisabledForStoreInstall : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object ForegroundUpdateChecks {
    val RETRY_DELAYS_MS = longArrayOf(0L, 10_000L, 30_000L)
    const val MIN_SUCCESS_CHECK_INTERVAL_MS = 60_000L

    fun shouldSkipCheck(
        nowMs: Long,
        lastSuccessfulCheckAtMs: Long
    ): Boolean {
        if (lastSuccessfulCheckAtMs <= 0L) return false
        return nowMs - lastSuccessfulCheckAtMs < MIN_SUCCESS_CHECK_INTERVAL_MS
    }
}

class UpdateChecker(
    private val context: Context,
    private val api: GithubApi = GithubApiFactory.create()
) {

    companion object {
        private const val TAG = "UpdateChecker"
        private const val PREFS_NAME = "bit_update_prefs"
        private const val KEY_SKIPPED_VERSION = "skipped_version"
        private const val KEY_LAST_INSTALLED_VERSION = "last_installed_version"

        private val KNOWN_ABIS = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

        val PLAY_STORE_INSTALLERS = setOf(
            "com.android.vending",
            "com.google.android.feedback"
        )

        fun isGitHubUpdateSupported(context: Context): Boolean {
            if (!BuildConfig.ENABLE_GITHUB_UPDATES) {
                return false
            }
            if (isInstalledFromGooglePlay(context)) {
                return false
            }
            if (isFirebaseTestLab(context)) {
                return false
            }
            return true
        }

        fun isInstalledFromGooglePlay(context: Context): Boolean {
            return try {
                val pm = context.packageManager
                val packageName = context.packageName
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val sourceInfo = pm.getInstallSourceInfo(packageName)
                    val isPlay = listOfNotNull(
                        sourceInfo.installingPackageName,
                        sourceInfo.initiatingPackageName,
                        sourceInfo.originatingPackageName
                    ).any { it in PLAY_STORE_INSTALLERS }
                    if (isPlay) return true
                }
                @Suppress("DEPRECATION")
                val installer = pm.getInstallerPackageName(packageName)
                installer in PLAY_STORE_INSTALLERS
            } catch (_: Exception) {
                false
            }
        }

        fun isFirebaseTestLab(context: Context): Boolean {
            return try {
                android.provider.Settings.System.getString(
                    context.contentResolver,
                    "firebase.test.lab"
                ) == "true"
            } catch (_: Exception) {
                false
            }
        }

        internal fun selectApkAsset(
            assets: List<GithubAsset>,
            supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()
        ): GithubAsset? {
            val apks = assets.filter {
                it.name.endsWith(".apk", ignoreCase = true) &&
                    UpdateDownloader.isTrustedReleaseDownloadUrl(it.browserDownloadUrl)
            }
            if (apks.isEmpty()) return null

            for (abi in supportedAbis) {
                apks.firstOrNull { it.name.contains(abi, ignoreCase = true) }?.let { return it }
            }
            apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }?.let { return it }

            return apks.firstOrNull { asset ->
                KNOWN_ABIS.none { abi -> asset.name.contains(abi, ignoreCase = true) }
            }
        }

        internal fun selectLatestRelease(
            releases: List<GithubRelease>,
            currentVersion: String,
            supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()
        ): Pair<GithubRelease, GithubAsset>? {
            val candidates = releases.mapNotNull { release ->
                if (release.draft) return@mapNotNull null
                val asset = selectApkAsset(release.assets, supportedAbis) ?: return@mapNotNull null
                if (!isNewerVersion(currentVersion, release.tagName)) return@mapNotNull null
                release to asset
            }
            if (candidates.isEmpty()) return null
            return candidates.maxWithOrNull { a, b ->
                compareVersions(a.first.tagName, b.first.tagName)
            }
        }

        internal fun parseSha256Digest(digest: String?): String? {
            if (digest.isNullOrBlank()) return null
            val raw = digest.trim().removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()
            return if (raw.length == 64 && raw.all { it in '0'..'9' || it in 'a'..'f' }) raw else null
        }

        internal fun isNewerVersion(current: String, latest: String): Boolean {
            return compareVersions(current, latest) < 0
        }

        internal fun compareVersions(a: String, b: String): Int {
            val (coreA, preA) = splitVersion(a)
            val (coreB, preB) = splitVersion(b)

            val maxLen = maxOf(coreA.size, coreB.size)
            for (i in 0 until maxLen) {
                val va = coreA.getOrElse(i) { 0 }
                val vb = coreB.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }

            if (preA == null && preB == null) return 0
            if (preA == null) return 1
            if (preB == null) return -1

            val segA = preA.split(".")
            val segB = preB.split(".")
            val preMax = maxOf(segA.size, segB.size)
            for (i in 0 until preMax) {
                val sa = segA.getOrNull(i)
                val sb = segB.getOrNull(i)
                if (sa == null) return -1
                if (sb == null) return 1
                val na = sa.toIntOrNull()
                val nb = sb.toIntOrNull()
                val cmp = when {
                    na != null && nb != null -> na.compareTo(nb)
                    na != null -> -1
                    nb != null -> 1
                    else -> sa.compareTo(sb, ignoreCase = true)
                }
                if (cmp != 0) return cmp
            }
            return 0
        }

        private fun splitVersion(version: String): Pair<List<Int>, String?> {
            val normalized = version.trim().removePrefix("v").removePrefix("V")
                .substringBefore("+")
            val dashIndex = normalized.indexOf('-')
            val corePart = if (dashIndex >= 0) normalized.substring(0, dashIndex) else normalized
            val prePart = if (dashIndex >= 0) normalized.substring(dashIndex + 1).takeIf { it.isNotBlank() } else null
            val core = corePart.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            return core to prePart
        }
    }

    private val prefs: SharedPreferences
        get() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun checkForUpdate(respectSkipped: Boolean = true): UpdateCheckResult {
        if (!isGitHubUpdateSupported(context)) {
            Log.i(TAG, "GitHub update check skipped: store-managed installation")
            return UpdateCheckResult.DisabledForStoreInstall
        }

        return try {
            val currentVersion = getCurrentVersionName()
                ?: return UpdateCheckResult.Error("Could not read current app version")

            val lastInstalled = prefs.getString(KEY_LAST_INSTALLED_VERSION, null)
            if (lastInstalled != null && lastInstalled != currentVersion) {
                prefs.edit()
                    .remove(KEY_SKIPPED_VERSION)
                    .putString(KEY_LAST_INSTALLED_VERSION, currentVersion)
                    .apply()
            } else if (lastInstalled == null) {
                prefs.edit()
                    .putString(KEY_LAST_INSTALLED_VERSION, currentVersion)
                    .apply()
            }

            val releases = api.getReleases(GithubApiFactory.OWNER, GithubApiFactory.REPO)
            val chosen = selectLatestRelease(releases, currentVersion)
                ?: return if (releases.none { !it.draft }) {
                    UpdateCheckResult.Error("No valid releases found")
                } else {
                    UpdateCheckResult.UpToDate
                }

            val (release, apkAsset) = chosen
            val skippedVersion = prefs.getString(KEY_SKIPPED_VERSION, null)
            val normalizedTag = release.tagName.trim().removePrefix("v").removePrefix("V")
            if (respectSkipped && skippedVersion == normalizedTag) {
                return UpdateCheckResult.UpToDate
            }

            UpdateCheckResult.UpdateAvailable(
                UpdateInfo(
                    version = release.tagName,
                    currentVersion = currentVersion,
                    title = release.name?.takeIf { it.isNotBlank() } ?: release.tagName,
                    changelog = release.body?.trim().orEmpty(),
                    downloadUrl = apkAsset.browserDownloadUrl,
                    sizeBytes = apkAsset.size,
                    releasePageUrl = release.htmlUrl,
                    apkSha256 = parseSha256Digest(apkAsset.digest),
                    isPrerelease = release.prerelease
                )
            )
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Unknown error checking for updates")
        }
    }

    fun skipVersion(versionTag: String) {
        val normalized = versionTag.trim().removePrefix("v").removePrefix("V")
        prefs.edit().putString(KEY_SKIPPED_VERSION, normalized).apply()
    }

    fun clearSkippedVersion() {
        prefs.edit().remove(KEY_SKIPPED_VERSION).apply()
    }

    private fun getCurrentVersionName(): String? = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
