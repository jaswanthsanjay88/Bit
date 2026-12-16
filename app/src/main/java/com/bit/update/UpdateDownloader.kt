package com.bit.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

class UpdateDownloader(private val context: Context) {

    companion object {
        private const val TAG = "UpdateDownloader"
        private val TRUSTED_PREFIX = "https://github.com/${GithubApiFactory.OWNER}/${GithubApiFactory.REPO}/releases/download/"

        internal fun isTrustedReleaseDownloadUrl(url: String): Boolean {
            val parsed = runCatching { java.net.URI(url) }.getOrNull() ?: return false
            if (!parsed.scheme.equals("https", ignoreCase = true)) return false
            if (!parsed.host.equals("github.com", ignoreCase = true)) return false
            return url.startsWith(TRUSTED_PREFIX)
        }

        fun openPlayStore(context: Context) {
            val marketUri = Uri.parse("market://details?id=${context.packageName}")
            val marketIntent = Intent(Intent.ACTION_VIEW, marketUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            try {
                context.startActivity(marketIntent)
            } catch (_: Exception) {
                val webUri = Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    private val downloadManager: DownloadManager
        get() = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private val apkFileName = "bit-update.apk"
    private var expectedSha256: String? = null

    fun startDownload(update: UpdateInfo): Long {
        if (!UpdateChecker.isGitHubUpdateSupported(context)) {
            Log.w(TAG, "Blocked download: GitHub updates are disabled on this installation.")
            return -1L
        }
        if (!isTrustedReleaseDownloadUrl(update.downloadUrl)) {
            Log.e(TAG, "Blocked untrusted download URL: ${update.downloadUrl}")
            return -1L
        }

        expectedSha256 = update.apkSha256

        try {
            val file = localUpdateFile()
            if (file.exists()) file.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clean old update file: ${e.message}")
        }

        val request = DownloadManager.Request(Uri.parse(update.downloadUrl))
            .setTitle("BIT ${update.version}")
            .setDescription("Downloading update")
            .setDestinationInExternalFilesDir(
                context,
                Environment.DIRECTORY_DOWNLOADS,
                apkFileName
            )
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        return downloadManager.enqueue(request)
    }

    fun getDownloadProgress(downloadId: Long): Float? {
        if (downloadId == -1L) return null
        val query = DownloadManager.Query().setFilterById(downloadId)
        return try {
            downloadManager.query(query)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val bytesDownloadedIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val bytesTotalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                if (bytesDownloadedIdx < 0 || bytesTotalIdx < 0) return null
                val downloaded = cursor.getLong(bytesDownloadedIdx)
                val total = cursor.getLong(bytesTotalIdx)
                if (total <= 0) return null
                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun registerInstallOnComplete(
        downloadId: Long,
        onError: (String) -> Unit = {},
        onComplete: () -> Unit = {}
    ): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (completedId != downloadId) return

                val query = DownloadManager.Query().setFilterById(completedId)
                try {
                    downloadManager.query(query)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            val status = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1

                            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                val error = installDownloadedApk(completedId)
                                if (error == null) {
                                    onComplete()
                                } else {
                                    onError(error)
                                }
                            } else {
                                val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                                val reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else -1
                                onError("Download failed (code $reason)")
                            }
                        }
                    }
                } catch (e: Exception) {
                    onError(e.message ?: "Download error")
                }

                try {
                    context.unregisterReceiver(this)
                } catch (_: Exception) {}
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
        return receiver
    }

    fun installDownloadedApk(downloadId: Long? = null): String? {
        if (!UpdateChecker.isGitHubUpdateSupported(context)) {
            return "In-app APK installation is disabled for store builds."
        }

        val apkFile = localUpdateFile()
        if (apkFile.exists() && apkFile.length() > 0L) {
            validateApk(apkFile, expectedSha256)?.let { reason ->
                runCatching { apkFile.delete() }
                return reason
            }
        }

        if (!canInstallUnknownApps()) {
            requestInstallPermission()
            return "Please allow 'Install unknown apps' for BIT in Settings, then tap Install."
        }

        var uri: Uri? = if (apkFile.exists() && apkFile.length() > 0L) {
            runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
            }.getOrNull()
        } else {
            null
        }

        if (uri == null && downloadId != null && downloadId != -1L) {
            try {
                val query = DownloadManager.Query().setFilterById(downloadId)
                downloadManager.query(query)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        if (statusIdx >= 0 && cursor.getInt(statusIdx) == DownloadManager.STATUS_SUCCESSFUL) {
                            uri = downloadManager.getUriForDownloadedFile(downloadId)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "getUriForDownloadedFile failed: ${e.message}")
            }
        }

        if (uri == null) {
            return "Downloaded APK file is missing or empty."
        }

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = android.content.ClipData.newRawUri("apk_update", uri)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        return try {
            context.startActivity(installIntent)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start package installer: ${e.message}", e)
            e.message ?: "Could not launch package installer."
        }
    }

    private fun validateApk(apkFile: File, sha256Expected: String?): String? {
        if (!sha256Expected.isNullOrBlank()) {
            val actual = sha256Of(apkFile)
            if (!actual.equals(sha256Expected, ignoreCase = true)) {
                return "Update checksum verification failed."
            }
        }

        val pm = context.packageManager
        val signingFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(signingFlag.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, signingFlag)
        } ?: return "Downloaded file is not a valid Android package."

        if (archiveInfo.packageName != context.packageName) {
            return "Package ID mismatch (${archiveInfo.packageName})."
        }

        val currentInfo: PackageInfo? = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(signingFlag.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, signingFlag)
            }
        } catch (_: Exception) {
            null
        }

        if (currentInfo != null) {
            val currentCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                currentInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                currentInfo.versionCode.toLong()
            }
            val nextCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            if (nextCode < currentCode) {
                return "Downloaded APK version code ($nextCode) is older than installed ($currentCode)."
            }

            val currentSigs = signingCertDigests(currentInfo)
            val archiveSigs = signingCertDigests(archiveInfo)
            if (currentSigs.isNotEmpty() && archiveSigs.isNotEmpty() &&
                currentSigs.intersect(archiveSigs).isEmpty()
            ) {
                return "Update signing certificate does not match the installed app."
            }
        }

        val supportedAbis = Build.SUPPORTED_ABIS.toSet()
        val nativeAbis = readNativeAbis(apkFile)
        if (nativeAbis.isNotEmpty() && nativeAbis.intersect(supportedAbis).isEmpty()) {
            return "APK architecture ($nativeAbis) is incompatible with this device."
        }

        return null
    }

    private fun readNativeAbis(apkFile: File): Set<String> = try {
        ZipFile(apkFile).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                .mapNotNull { entry ->
                    val parts = entry.name.split("/")
                    parts.getOrNull(1)
                }
                .toSet()
        }
    } catch (_: Exception) {
        emptySet()
    }

    private fun signingCertDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners ?: emptyArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun localUpdateFile(): File = File(
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
        apkFileName
    )

    fun canInstallUnknownApps(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createInstallPermissionIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val specific = Intent(
            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        if (specific.resolveActivity(context.packageManager) != null) {
            return specific
        }
        val general = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
        if (general.resolveActivity(context.packageManager) != null) {
            return general
        }
        return Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun requestInstallPermission() {
        val intent = createInstallPermissionIntent() ?: return
        if (context !is android.app.Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure { e ->
            Log.e(TAG, "Failed to open Install Unknown Apps settings: ${e.message}", e)
        }
    }
}
