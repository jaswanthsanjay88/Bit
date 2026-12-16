package com.bit.update

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private enum class UpdateStage { PROMPT, DOWNLOADING, READY_TO_INSTALL, ERROR }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateBottomSheet(
    update: UpdateInfo,
    updateChecker: UpdateChecker? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val downloader = remember { UpdateDownloader(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var stage by remember { mutableStateOf(UpdateStage.PROMPT) }
    var downloadId by remember { mutableStateOf(-1L) }
    var progress by remember { mutableFloatStateOf(0f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var receiverRef by remember { mutableStateOf<android.content.BroadcastReceiver?>(null) }

    val beginDownloadAndInstall = remember(update, downloader) {
        {
            errorMessage = null
            val id = downloader.startDownload(update)
            if (id == -1L) {
                errorMessage = "Unable to start download for this release."
                stage = UpdateStage.ERROR
            } else {
                downloadId = id
                receiverRef = downloader.registerInstallOnComplete(
                    downloadId = id,
                    onError = { msg ->
                        errorMessage = msg
                        stage = UpdateStage.ERROR
                    },
                    onComplete = {
                        progress = 1.0f
                        stage = UpdateStage.READY_TO_INSTALL
                    }
                )
                stage = UpdateStage.DOWNLOADING
            }
        }
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (downloader.canInstallUnknownApps()) {
            if (stage == UpdateStage.READY_TO_INSTALL) {
                val err = downloader.installDownloadedApk(downloadId)
                if (err != null) {
                    errorMessage = err
                    stage = UpdateStage.ERROR
                }
            } else {
                beginDownloadAndInstall()
            }
        } else {
            errorMessage = "Enable 'Install unknown apps' permission for BIT to install updates."
            stage = UpdateStage.ERROR
        }
    }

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

    LaunchedEffect(stage) {
        if (stage == UpdateStage.DOWNLOADING) {
            while (stage == UpdateStage.DOWNLOADING) {
                downloader.getDownloadProgress(downloadId)?.let { p ->
                    progress = p.coerceAtMost(0.99f)
                }
                delay(250)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainer,
        contentColor = scheme.onSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .size(width = 36.dp, height = 5.dp)
                    .background(scheme.onSurfaceVariant.copy(alpha = 0.28f), CircleShape)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (update.isPrerelease) "Pre-release update" else "Software update",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.primary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${update.title} (${update.version})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = "Current v${update.currentVersion} · ${formatSize(update.sizeBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 200.dp),
                shape = RoundedCornerShape(16.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.25f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    MarkdownText(
                        markdown = update.changelog.ifBlank { "Bug fixes and performance improvements." },
                        modifier = Modifier.fillMaxWidth(),
                        color = scheme.onSurface,
                        secondaryColor = scheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            when (stage) {
                UpdateStage.PROMPT -> {
                    Button(
                        onClick = {
                            if (!downloader.canInstallUnknownApps()) {
                                val permIntent = downloader.createInstallPermissionIntent()
                                if (permIntent != null) {
                                    installPermissionLauncher.launch(permIntent)
                                } else {
                                    downloader.requestInstallPermission()
                                }
                                return@Button
                            }
                            beginDownloadAndInstall()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = "Download & Install",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            updateChecker?.skipVersion(update.version)
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = scheme.onSurfaceVariant
                        )
                    ) {
                        Text("Not now", fontSize = 15.sp)
                    }
                }

                UpdateStage.DOWNLOADING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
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
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest
                    )
                }

                UpdateStage.READY_TO_INSTALL -> {
                    Button(
                        onClick = {
                            if (!downloader.canInstallUnknownApps()) {
                                val permIntent = downloader.createInstallPermissionIntent()
                                if (permIntent != null) {
                                    installPermissionLauncher.launch(permIntent)
                                } else {
                                    downloader.requestInstallPermission()
                                }
                                return@Button
                            }
                            val err = downloader.installDownloadedApk(downloadId)
                            if (err != null) {
                                errorMessage = err
                                stage = UpdateStage.ERROR
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = "Install update",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                UpdateStage.ERROR -> {
                    Text(
                        text = errorMessage ?: "Download failed. Please try again.",
                        color = scheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { stage = UpdateStage.PROMPT },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Try again", fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown size"
    val mb = bytes / (1024.0 * 1024.0)
    return "%.1f MB".format(mb)
}
