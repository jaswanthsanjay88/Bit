package com.bit.ui.screen.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.BuildConfig
import com.bit.ui.icons.TnIcons
import com.bit.update.UpdateCheckResult
import com.bit.update.UpdateChecker
import com.bit.update.UpdateDownloader
import com.bit.update.UpdateInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val updateChecker = remember { UpdateChecker(context) }
    val downloader = remember { UpdateDownloader(context) }
    val isPlayStore = remember { UpdateChecker.isInstalledFromGooglePlay(context) }

    var isChecking by remember { mutableStateOf(true) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }

    fun checkUpdate(manual: Boolean = false) {
        scope.launch {
            isChecking = true
            if (manual) updateChecker.clearSkippedVersion()
            updateResult = updateChecker.checkForUpdate(respectSkipped = !manual)
            isChecking = false
        }
    }

    LaunchedEffect(Unit) {
        checkUpdate(manual = false)
    }

    Scaffold(
        modifier = modifier,
        containerColor = scheme.background,
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = "Software Update",
                onBack = onBack,
                backIcon = TnIcons.ArrowLeft,
                backgroundColor = scheme.background,
                actions = {
                    if (!isChecking && !isPlayStore) {
                        com.bit.ui.components.FloatingGlassCircleButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Check for updates",
                            onClick = { checkUpdate(manual = true) }
                        )
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(scheme.background),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    SettingsSectionCard(header = "Current version") {
                        InfoRow(
                            title = "Version",
                            value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            icon = Icons.Rounded.SystemUpdate,
                            tone = SettingsGroupTone.SYSTEM,
                            showDivider = true
                        )
                        InfoRow(
                            title = "Source",
                            value = when {
                                isPlayStore -> "Google Play"
                                BuildConfig.ENABLE_GITHUB_UPDATES -> "GitHub Releases"
                                else -> "Bundle"
                            },
                            icon = if (isPlayStore) Icons.Rounded.Shop else Icons.Rounded.Download,
                            tone = SettingsGroupTone.SYSTEM,
                            showDivider = true
                        )
                        InfoRow(
                            title = "Architecture",
                            value = Build.SUPPORTED_ABIS.firstOrNull() ?: "universal",
                            icon = TnIcons.Cpu,
                            tone = SettingsGroupTone.SYSTEM,
                            showDivider = false
                        )
                    }
                }

                item {
                    if (isChecking) {
                        SettingsSectionCard(header = "Status") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Checking for updates",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = scheme.onSurface
                                )
                            }
                        }
                    } else {
                        when (val result = updateResult) {
                            is UpdateCheckResult.UpdateAvailable -> {
                                UpdateAvailableSection(
                                    info = result.info,
                                    downloader = downloader
                                )
                            }

                            is UpdateCheckResult.UpToDate -> {
                                SettingsSectionCard(
                                    header = "Status",
                                    footer = "Checked against the latest compatible ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()} release."
                                ) {
                                    StatusRow(
                                        title = "BIT is up to date",
                                        statusLabel = "Latest",
                                        icon = Icons.Rounded.CheckCircle,
                                        tone = SettingsGroupTone.SYSTEM,
                                        statusColors = scheme.primaryContainer to scheme.onPrimaryContainer,
                                        showDivider = false
                                    )
                                }
                            }

                            is UpdateCheckResult.DisabledForStoreInstall -> {
                                SettingsSectionCard(
                                    header = "Distribution",
                                    footer = if (isPlayStore) {
                                        "Updates are delivered automatically by Google Play."
                                    } else {
                                        "In-app updates are disabled for this build."
                                    }
                                ) {
                                    StatusRow(
                                        title = if (isPlayStore) "Managed by Google Play" else "Store build",
                                        statusLabel = if (isPlayStore) "Play Store" else "Managed",
                                        icon = Icons.Rounded.Shop,
                                        tone = SettingsGroupTone.SYSTEM,
                                        statusColors = scheme.secondaryContainer to scheme.onSecondaryContainer,
                                        showDivider = isPlayStore
                                    )
                                    if (isPlayStore) {
                                        NavRow(
                                            title = "Open on Google Play",
                                            icon = Icons.Rounded.OpenInNew,
                                            tone = SettingsGroupTone.SYSTEM,
                                            onClick = { UpdateDownloader.openPlayStore(context) },
                                            showDivider = false
                                        )
                                    }
                                }
                            }

                            is UpdateCheckResult.Error -> {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    SettingsSectionCard(
                                        header = "Status",
                                        footer = result.message
                                    ) {
                                        StatusRow(
                                            title = "Unable to check",
                                            statusLabel = "Error",
                                            icon = Icons.Rounded.Warning,
                                            tone = SettingsGroupTone.SYSTEM,
                                            statusColors = scheme.errorContainer to scheme.onErrorContainer,
                                            showDivider = true
                                        )
                                        NavRow(
                                            title = "Check again",
                                            icon = Icons.Rounded.Refresh,
                                            tone = SettingsGroupTone.SYSTEM,
                                            onClick = { checkUpdate(manual = true) },
                                            showDivider = false
                                        )
                                    }
                                }
                            }

                            null -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailableSection(
    info: UpdateInfo,
    downloader: UpdateDownloader
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var downloadId by remember { mutableLongStateOf(-1L) }
    var isDownloading by remember { mutableStateOf(false) }
    var isReady by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var receiverRef by remember { mutableStateOf<android.content.BroadcastReceiver?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            receiverRef?.let {
                try {
                    context.unregisterReceiver(it)
                } catch (_: Exception) {
                }
            }
        }
    }

    LaunchedEffect(isDownloading) {
        while (isDownloading) {
            downloader.getDownloadProgress(downloadId)?.let { p ->
                progress = p.coerceAtMost(0.99f)
            }
            delay(250)
        }
    }

    SettingsSectionCard(
        header = if (info.isPrerelease) "Pre-release available" else "Update available",
        footer = errorMessage
    ) {
        StatusRow(
            title = info.title,
            statusLabel = info.version,
            icon = Icons.Rounded.Download,
            tone = SettingsGroupTone.SYSTEM,
            statusColors = scheme.primaryContainer to scheme.onPrimaryContainer,
            showDivider = true
        )

        if (info.sizeBytes > 0L) {
            InfoRow(
                title = "Download size",
                value = "%.1f MB".format(info.sizeBytes / (1024.0 * 1024.0)),
                icon = TnIcons.Package,
                tone = SettingsGroupTone.SYSTEM,
                showDivider = info.changelog.isNotBlank() || true
            )
        }

        if (info.changelog.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "What's new",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                com.bit.update.MarkdownText(
                    markdown = info.changelog.take(800),
                    modifier = Modifier.fillMaxWidth(),
                    color = scheme.onSurface,
                    secondaryColor = scheme.onSurfaceVariant
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isDownloading) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Downloading update",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        color = scheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = scheme.primary,
                    trackColor = scheme.surfaceContainerHighest
                )
            } else {
                val installPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    if (downloader.canInstallUnknownApps()) {
                        if (isReady) {
                            val err = downloader.installDownloadedApk(downloadId)
                            if (err != null) errorMessage = err
                        } else {
                            errorMessage = null
                            val id = downloader.startDownload(info)
                            if (id == -1L) {
                                errorMessage = "Unable to start download."
                            } else {
                                downloadId = id
                                isDownloading = true
                                receiverRef = downloader.registerInstallOnComplete(
                                    downloadId = id,
                                    onError = { msg ->
                                        isDownloading = false
                                        errorMessage = msg
                                    },
                                    onComplete = {
                                        isDownloading = false
                                        isReady = true
                                        progress = 1.0f
                                    }
                                )
                            }
                        }
                    } else {
                        errorMessage = "Enable 'Install unknown apps' permission for BIT to install updates."
                    }
                }
                Button(
                    onClick = {
                        if (isReady) {
                            if (!downloader.canInstallUnknownApps()) {
                                val permIntent = downloader.createInstallPermissionIntent()
                                if (permIntent != null) installPermissionLauncher.launch(permIntent)
                                else downloader.requestInstallPermission()
                                return@Button
                            }
                            val err = downloader.installDownloadedApk(downloadId)
                            if (err != null) errorMessage = err
                            return@Button
                        }
                        if (!downloader.canInstallUnknownApps()) {
                            val permIntent = downloader.createInstallPermissionIntent()
                            if (permIntent != null) installPermissionLauncher.launch(permIntent)
                            else downloader.requestInstallPermission()
                            return@Button
                        }
                        errorMessage = null
                        val id = downloader.startDownload(info)
                        if (id == -1L) {
                            errorMessage = "Unable to start download."
                        } else {
                            downloadId = id
                            isDownloading = true
                            receiverRef = downloader.registerInstallOnComplete(
                                downloadId = id,
                                onError = { msg ->
                                    isDownloading = false
                                    errorMessage = msg
                                },
                                onComplete = {
                                    isDownloading = false
                                    isReady = true
                                    progress = 1.0f
                                }
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = if (isReady) "Install Update" else "Download & Install",
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (info.releasePageUrl.isNotBlank()) {
                TextButton(
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(info.releasePageUrl))
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("View release on GitHub")
                }
            }
        }
    }
}
