package com.bit.ui.components

import android.content.Context
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.NVApplication
import com.bit.R
import com.bit.repo.LinuxDistro
import com.bit.repo.WorkspaceRepository
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.AppleTokens
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.LocalDarkMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstallStage

@Immutable
data class WorkspaceInstallPromptState(
    val visible: Boolean = false,
    val workspaceId: String? = null,
    val workspaceName: String = "Main Workspace",
    val distros: List<LinuxDistro> = emptyList(),
    val isInstalling: Boolean = false,
    val installingDistro: LinuxDistro? = null,
    val progress: RootfsInstallProgress? = null,
    val isCompleted: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * App-wide prompt & in-place installer shown whenever the user switches from
 * Offline mode to BYOK/Agent mode and no workspace has a Linux rootfs installed yet.
 */
object WorkspaceSetupPromptController {
    private const val TAG = "WorkspaceSetupPrompt"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(WorkspaceInstallPromptState())
    val state: StateFlow<WorkspaceInstallPromptState> = _state.asStateFlow()

    @Volatile
    private var installJob: Job? = null

    fun checkAndPromptIfNeeded(context: Context) {
        val current = _state.value
        if (current.visible || current.isInstalling) return

        val app = context.applicationContext as? NVApplication ?: return
        scope.launch {
            runCatching {
                val repo = app.workspaceRepository
                val existing = repo.getAll()
                val anyInstalled = existing.any { ws ->
                    runCatching { repo.manager.hasRootfs(ws.root) }.getOrDefault(false)
                }
                if (anyInstalled) return@launch

                val targetWs = repo.getOrCreateWorkspace()
                val distros = repo.getAvailableDistros()
                _state.update { latest ->
                    if (latest.isInstalling || latest.visible) {
                        latest
                    } else {
                        WorkspaceInstallPromptState(
                            visible = true,
                            workspaceId = targetWs.id,
                            workspaceName = targetWs.name,
                            distros = distros,
                        )
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed checking workspace rootfs readiness: ${e.message}")
            }
        }
    }

    fun startInstall(context: Context, distro: LinuxDistro) {
        if (_state.value.isInstalling) return
        val app = context.applicationContext as? NVApplication ?: return

        installJob?.cancel()
        installJob = scope.launch {
            val repo = app.workspaceRepository
            try {
                val ws = repo.getOrCreateWorkspace(_state.value.workspaceId)
                _state.update {
                    it.copy(
                        visible = true,
                        workspaceId = ws.id,
                        workspaceName = ws.name,
                        isInstalling = true,
                        installingDistro = distro,
                        progress = RootfsInstallProgress(stage = RootfsInstallStage.DOWNLOADING),
                        isCompleted = false,
                        errorMessage = null,
                    )
                }

                val ok = repo.installRootfs(
                    id = ws.id,
                    url = distro.downloadUrl,
                    expectedSha256 = distro.sha256,
                ) { progress ->
                    _state.update { it.copy(progress = progress) }
                }

                val updatedDistros = runCatching { repo.getAvailableDistros() }.getOrDefault(_state.value.distros)
                if (ok) {
                    val wasVisible = _state.value.visible
                    _state.update {
                        it.copy(
                            isInstalling = false,
                            isCompleted = true,
                            errorMessage = null,
                            distros = updatedDistros,
                        )
                    }
                    withContext(Dispatchers.Main) {
                        BitToastManager.showSuccess("${distro.name} workspace ready")
                    }
                    if (!wasVisible) {
                        _state.value = WorkspaceInstallPromptState()
                    }
                } else {
                    _state.update {
                        it.copy(
                            visible = true,
                            isInstalling = false,
                            isCompleted = false,
                            distros = updatedDistros,
                            errorMessage = "Workspace installation did not finish. Please check your connection and try again.",
                        )
                    }
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isInstalling = false) }
            } catch (e: Exception) {
                Log.e(TAG, "Workspace rootfs install failed", e)
                val updatedDistros = runCatching { repo.getAvailableDistros() }.getOrDefault(_state.value.distros)
                _state.update {
                    it.copy(
                        visible = true,
                        isInstalling = false,
                        isCompleted = false,
                        distros = updatedDistros,
                        errorMessage = e.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Could not install Linux workspace.",
                    )
                }
            }
        }
    }

    fun dismiss() {
        val current = _state.value
        if (current.isInstalling) {
            // Keep install running in background; notify via BitToastManager when done.
            _state.update { it.copy(visible = false) }
        } else {
            _state.value = WorkspaceInstallPromptState()
        }
    }
}

@Composable
fun WorkspaceInstallPromptHost() {
    val state by WorkspaceSetupPromptController.state.collectAsStateWithLifecycle()
    if (!state.visible) return

    val context = LocalContext.current
    val haptics = LocalBitHaptics.current
    val isDark = LocalDarkMode.current
    val scheme = MaterialTheme.colorScheme
    val primaryText = if (isDark) Color.White else Color.Black
    val secondaryText = AppleTokens.sheetSecondary
    val accentColor = scheme.primary

    AppleModalSheet(
        onDismiss = { WorkspaceSetupPromptController.dismiss() }
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tileTint = if (state.isCompleted) AppleTokens.success else accentColor
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tileTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isCompleted) TnIcons.CircleCheckCutout else TnIcons.Terminal,
                    contentDescription = null,
                    tint = tileTint,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        state.isCompleted -> "Workspace Ready"
                        state.isInstalling -> "Installing ${state.installingDistro?.name ?: "Workspace"}..."
                        else -> "Install Linux Workspace"
                    },
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        state.isCompleted -> "Python 3 & coding agent shell ready in ${state.workspaceName}."
                        state.isInstalling -> "Setting up ${state.workspaceName} for shell & coding tools..."
                        else -> "Agent mode uses an on-device Linux sandbox (Python 3, Git & shell) in ${state.workspaceName}."
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = secondaryText
                )
            }
        }

        val phaseKey = when {
            state.isCompleted -> "done"
            state.isInstalling -> "installing"
            else -> "select"
        }

        AnimatedContent(
            targetState = phaseKey,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "workspace_prompt_phase"
        ) { phase ->
            when (phase) {
                "done" -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppleGroupBox {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.CircleCheckCutout,
                                    contentDescription = null,
                                    tint = AppleTokens.success,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${state.installingDistro?.name ?: "Linux"} ${state.installingDistro?.version.orEmpty()}".trim(),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = primaryText
                                    )
                                    Text(
                                        text = "Linux rootfs and Python 3 runtime installed",
                                        fontSize = 13.sp,
                                        color = secondaryText
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                haptics.action()
                                WorkspaceSetupPromptController.dismiss()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                        ) {
                            Text("Done", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                "installing" -> {
                    val distro = state.installingDistro
                    val progress = state.progress
                    val stageText = when (progress?.stage) {
                        RootfsInstallStage.DOWNLOADING -> {
                            val read = formatPromptBytes(progress.bytesRead)
                            val total = progress.totalBytes?.takeIf { it > 0 }?.let { " / ${formatPromptBytes(it)}" }.orEmpty()
                            "Downloading archive ($read$total)..."
                        }
                        RootfsInstallStage.VERIFYING -> "Verifying SHA-256 signature..."
                        RootfsInstallStage.EXTRACTING -> "Extracting rootfs (${progress.entriesExtracted} files)..."
                        RootfsInstallStage.CONFIGURING ->
                            progress.customStageMessage ?: "Configuring sandbox & installing Python 3..."
                        RootfsInstallStage.INSTALLED ->
                            progress.customStageMessage ?: "Linux workspace ready!"
                        null -> "Preparing workspace..."
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AppleGroupBox {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = distroDrawableRes(distro?.id)),
                                        contentDescription = distro?.name,
                                        tint = Color.Unspecified,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = distro?.name ?: "Linux",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = primaryText
                                        )
                                        Text(
                                            text = stageText,
                                            fontSize = 13.sp,
                                            color = accentColor,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                val total = progress?.totalBytes
                                val read = progress?.bytesRead ?: 0L
                                if (progress?.stage == RootfsInstallStage.DOWNLOADING && total != null && total > 0L) {
                                    val fraction = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    LinearProgressIndicator(
                                        progress = { fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(99.dp))
                                    )
                                }
                            }
                        }

                        TextButton(
                            onClick = {
                                haptics.selection()
                                WorkspaceSetupPromptController.dismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Continue in Background",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = secondaryText
                            )
                        }
                    }
                }

                else -> {
                    val recommended = state.distros.firstOrNull { it.isRecommended } ?: state.distros.firstOrNull()
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        state.errorMessage?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AppleTokens.failure.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = TnIcons.AlertCircleCutout,
                                        contentDescription = null,
                                        tint = AppleTokens.failure,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = err,
                                        fontSize = 13.sp,
                                        color = AppleTokens.failure,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        if (state.distros.isNotEmpty()) {
                            AppleGroupBox {
                                state.distros.forEachIndexed { index, distro ->
                                    if (index > 0) {
                                        AppleSeparator(startPaddingDp = 66)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                haptics.action()
                                                WorkspaceSetupPromptController.startInstall(context, distro)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            painter = painterResource(id = distroDrawableRes(distro.id)),
                                            contentDescription = distro.name,
                                            tint = Color.Unspecified,
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = distro.name,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = primaryText
                                                )
                                                if (distro.isDownloaded) {
                                                    PromptBadge(
                                                        label = "Downloaded",
                                                        tint = AppleTokens.success
                                                    )
                                                } else if (distro.isRecommended) {
                                                    PromptBadge(
                                                        label = "Recommended",
                                                        tint = secondaryText
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${distro.version} · ${distro.sizeText}",
                                                fontSize = 13.sp,
                                                color = secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(99.dp),
                                            color = accentColor.copy(alpha = 0.14f),
                                        ) {
                                            Text(
                                                text = if (distro.isDownloaded) "Instant Install" else "Install",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = accentColor,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (recommended != null) {
                            Button(
                                onClick = {
                                    haptics.action()
                                    WorkspaceSetupPromptController.startInstall(context, recommended)
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accentColor.copy(alpha = 0.15f),
                                    contentColor = accentColor
                                ),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                            ) {
                                Text(
                                    text = if (recommended.isDownloaded) {
                                        "Instant Install ${recommended.name}"
                                    } else {
                                        "Install ${recommended.name} (${recommended.sizeText})"
                                    },
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        TextButton(
                            onClick = {
                                haptics.selection()
                                WorkspaceSetupPromptController.dismiss()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Not Now",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = secondaryText
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptBadge(label: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AppleTokens.neutralTagFill)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

private fun distroDrawableRes(distroId: String?): Int = when (distroId) {
    "ubuntu" -> R.drawable.ic_distro_ubuntu
    "alpine" -> R.drawable.ic_distro_alpine
    "debian" -> R.drawable.ic_distro_debian
    else -> R.drawable.ic_distro_linux
}

private fun formatPromptBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(java.util.Locale.US, "%.1f GB", gb)
        mb >= 1.0 -> String.format(java.util.Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(java.util.Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}
