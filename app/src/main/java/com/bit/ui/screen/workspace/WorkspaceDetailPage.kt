package com.bit.ui.screen.workspace

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import coil3.compose.AsyncImage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.global.Standards
import com.bit.models.table_schema.WorkspaceEntity
import com.bit.repo.WorkspaceRepository
import com.bit.ui.components.AppleSegmentedPill
import com.bit.ui.components.ItemPosition
import com.bit.ui.components.PhysicsSwipeToDelete
import com.bit.ui.icons.TnIcons
import com.bit.ui.screen.settings.NavRow
import com.bit.ui.screen.settings.SettingsGroupTone
import com.bit.ui.screen.settings.SettingsRow
import com.bit.ui.screen.settings.SettingsSectionCard
import com.bit.ui.screen.settings.SwitchRow
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors
import com.bit.ui.theme.bouncyClick
import com.bit.viewmodel.WorkspaceDetailViewModel
import kotlinx.coroutines.launch
import me.rerere.workspace.RootfsInstallStage
import androidx.activity.compose.BackHandler
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceDetailPage(
    workspaceId: String,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onOpenTerminal: (WorkspaceEntity, String?) -> Unit,
    onEditingFileChanged: (Boolean) -> Unit = {},
    viewModel: WorkspaceDetailViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val bitHaptics = LocalBitHaptics.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(workspaceId) {
        viewModel.loadWorkspace(workspaceId)
    }

    val workspace by viewModel.workspace.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val currentPath by viewModel.currentPath.collectAsStateWithLifecycle()
    val currentArea by viewModel.currentArea.collectAsStateWithLifecycle()
    val installProgress by viewModel.installProgress.collectAsStateWithLifecycle()
    val installError by viewModel.installError.collectAsStateWithLifecycle()
    val isInstalling by viewModel.isInstalling.collectAsStateWithLifecycle()
    val availableDistros by viewModel.availableDistros.collectAsStateWithLifecycle()
    val installedDistro by viewModel.installedDistro.collectAsStateWithLifecycle()
    val pythonVersion by viewModel.pythonVersion.collectAsStateWithLifecycle()
    val gitVersion by viewModel.gitVersion.collectAsStateWithLifecycle()
    val nodeVersion by viewModel.nodeVersion.collectAsStateWithLifecycle()
    val npmVersion by viewModel.npmVersion.collectAsStateWithLifecycle()
    val androidSdkVersion by viewModel.androidSdkVersion.collectAsStateWithLifecycle()
    val gradleVersion by viewModel.gradleVersion.collectAsStateWithLifecycle()
    val isProvisioningPython by viewModel.isProvisioningPython.collectAsStateWithLifecycle()

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var editingFile by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var viewingFile by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    var viewingFileArea by remember { mutableStateOf(WorkspaceStorageArea.FILES) }
    var htmlPreviewFile by remember { mutableStateOf<java.io.File?>(null) }
    var gitSnapshot by remember { mutableStateOf<com.bit.workspace.GitStatusSnapshot?>(null) }
    var fileSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(editingFile) {
        onEditingFileChanged(editingFile != null)
    }

    LaunchedEffect(workspaceId, selectedTab, files) {
        if (selectedTab == 1 || selectedTab == 2) {
            gitSnapshot = com.bit.workspace.JGitWorkspaceClient.status(viewModel.resolveFilesRoot())
        }
    }

    BackHandler(enabled = editingFile != null) {
        editingFile = null
        onEditingFileChanged(false)
    }

    var showCreateFileDialog by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var pendingConsentDistro by remember { mutableStateOf<com.bit.repo.LinuxDistro?>(null) }
    var pendingConsentCustomUrl by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var showProcessesSheet by remember { mutableStateOf(false) }
    var showChangesSheet by remember { mutableStateOf(false) }
    var pendingDeleteFile by remember { mutableStateOf<WorkspaceFileEntry?>(null) }

    val allProcesses by com.bit.workspace.WorkspaceProcessManager.processes.collectAsStateWithLifecycle()
    val activeProcessesCount = remember(allProcesses, workspaceId) {
        allProcesses.count { it.workspaceId == workspaceId && it.status == com.bit.workspace.WorkspaceProcessStatus.RUNNING }
    }
    val allSessionChanges by com.bit.agent.harness.coding.SessionChangesTracker.changes.collectAsStateWithLifecycle()
    val activeChanges = remember(allSessionChanges, workspaceId) {
        com.bit.agent.harness.coding.SessionChangesTracker.getChanges(workspaceId).filter { !it.isDeleted }
    }

    // SAF Import Launcher
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = queryFileName(context, uri) ?: "imported_file"
            viewModel.importFile(fileName, uri) { result ->
                result.onSuccess {
                    Toast.makeText(context, "Imported $fileName", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // SAF Export Launcher
    var pendingExportEntry by remember { mutableStateOf<WorkspaceFileEntry?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val entry = pendingExportEntry
        if (uri != null && entry != null) {
            viewModel.exportFile(entry, uri) { result ->
                result.onSuccess {
                    Toast.makeText(context, "Exported ${entry.name}", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        pendingExportEntry = null
    }

    val ws = workspace
    if (ws == null) {
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val currentEditing = editingFile
    if (currentEditing != null) {
        WorkspaceFileEditorPage(
            workspaceId = workspaceId,
            area = currentArea,
            path = currentEditing.path,
            onBack = {
                editingFile = null
                onEditingFileChanged(false)
            },
            viewModel = viewModel
        )
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = ws.name,
                subtitle = installedDistro?.prettyName ?: "Linux Sandbox",
                onBack = onBack,
                backIcon = Icons.AutoMirrored.Rounded.ArrowBack,
                backgroundColor = MaterialTheme.colorScheme.background,
                actions = {
                    IconButton(
                        onClick = {
                            bitHaptics.pop()
                            showProcessesSheet = true
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = TnIcons.Terminal,
                                contentDescription = if (activeProcessesCount > 0) "Processes ($activeProcessesCount)" else "Processes",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            if (activeProcessesCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .background(Color(0xFF22C55E), CircleShape)
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .padding(horizontal = Standards.SpacingMd)
        ) {
            val gitChanged = (gitSnapshot?.staged?.size ?: 0) + (gitSnapshot?.unstaged?.size ?: 0)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                AppleSegmentedPill(
                    options = listOf(
                        0 to "Environment",
                        1 to if (files.isNotEmpty()) "Files (${files.size})" else "Files",
                        2 to if (gitChanged > 0) "Git ($gitChanged)" else "Git"
                    ),
                    selected = selectedTab,
                    onSelect = { selectedTab = it }
                )
            }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (targetState > initialState) {
                    (slideInHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(300, easing = com.bit.ui.theme.Motion.EmphasizedDecelerate),
                        initialOffsetX = { (it * 0.20f).toInt() }
                    ) + fadeIn(androidx.compose.animation.core.tween(200, easing = com.bit.ui.theme.Motion.EmphasizedDecelerate))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(250, easing = com.bit.ui.theme.Motion.EmphasizedAccelerate),
                        targetOffsetX = { -(it * 0.12f).toInt() }
                    ) + fadeOut(androidx.compose.animation.core.tween(150, easing = com.bit.ui.theme.Motion.EmphasizedAccelerate)))
                } else {
                    (slideInHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(300, easing = com.bit.ui.theme.Motion.EmphasizedDecelerate),
                        initialOffsetX = { -(it * 0.20f).toInt() }
                    ) + fadeIn(androidx.compose.animation.core.tween(200, easing = com.bit.ui.theme.Motion.EmphasizedDecelerate))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(250, easing = com.bit.ui.theme.Motion.EmphasizedAccelerate),
                        targetOffsetX = { (it * 0.12f).toInt() }
                    ) + fadeOut(androidx.compose.animation.core.tween(150, easing = com.bit.ui.theme.Motion.EmphasizedAccelerate)))
                }
            },
            label = "workspace_tab_content"
        ) { tab ->
            when (tab) {
                0 -> {
                    val workspaceFilesRoot = remember(ws.id, ws.root) { viewModel.resolveFilesRoot() }
                    EnvironmentTabContent(
                        workspace = ws,
                        workspaceFilesRoot = workspaceFilesRoot,
                        installedDistro = installedDistro,
                        availableDistros = availableDistros,
                        isInstalling = isInstalling,
                        installProgress = installProgress,
                        installError = installError,
                        pythonVersion = pythonVersion,
                        gitVersion = gitVersion,
                        nodeVersion = nodeVersion,
                        npmVersion = npmVersion,
                        androidSdkVersion = androidSdkVersion,
                        gradleVersion = gradleVersion,
                        isProvisioningPython = isProvisioningPython,
                        onInstallDistro = { distro ->
                            bitHaptics.pop()
                            if (distro.isDownloaded) {
                                viewModel.installRootfs(distro.downloadUrl, distro.sha256)
                            } else {
                                pendingConsentDistro = distro
                            }
                        },
                        onInstallPython = {
                            bitHaptics.pop()
                            viewModel.installToolchain()
                        },
                        onInstallAndroidSdk = {
                            bitHaptics.pop()
                            viewModel.installAndroidSdk()
                        },
                        onRefreshPython = {
                            bitHaptics.selection()
                            viewModel.checkPython()
                        },
                        onCustomUrl = {
                            bitHaptics.pop()
                            showCustomUrlDialog = true
                        },
                        onToolApprovalChange = { tool, needsApproval ->
                            bitHaptics.selection()
                            viewModel.setToolApproval(tool, needsApproval)
                        },
                        onOpenTerminal = { onOpenTerminal(ws, null) },
                    )
                }
                1 -> {
                    FilesTabContent(
                        currentPath = currentPath,
                        currentArea = currentArea,
                        files = files,
                        onAreaChange = { viewModel.switchArea(it) },
                        onOpenDir = {
                            bitHaptics.selection()
                            viewModel.openDirectory(it)
                        },
                        onGoUp = {
                            bitHaptics.selection()
                            viewModel.goUp()
                        },
                        onRefresh = {
                            bitHaptics.pop()
                            viewModel.refresh()
                        },
                        onNewFile = {
                            bitHaptics.pop()
                            showCreateFileDialog = true
                        },
                        onNewFolder = {
                            bitHaptics.pop()
                            showCreateFolderDialog = true
                        },
                        activeChanges = activeChanges,
                        gitStatusByPath = if (currentArea == WorkspaceStorageArea.FILES) gitSnapshot?.statusByPath.orEmpty() else emptyMap(),
                        searchQuery = fileSearchQuery,
                        onSearchQueryChange = { fileSearchQuery = it },
                        resolveHostFile = { entry -> viewModel.resolveHostFile(entry.path, currentArea) },
                        onOpenChanges = {
                            bitHaptics.selection()
                            showChangesSheet = true
                        },
                        onImport = {
                            bitHaptics.pop()
                            importLauncher.launch(arrayOf("*/*"))
                        },
                        onOpenFile = { entry ->
                            bitHaptics.selection()
                            val hostFile = viewModel.resolveHostFile(entry.path, currentArea)
                            val cat = com.bit.workspace.OpenTargetResolver.classify(entry.name, hostFile)
                            when (cat) {
                                com.bit.workspace.OpenTargetCategory.WEB_HTML -> {
                                    htmlPreviewFile = hostFile
                                }
                                com.bit.workspace.OpenTargetCategory.APK -> {
                                    com.bit.browser.LocalWorkspaceAssetBridge.installApk(context, hostFile)
                                        .onFailure { Toast.makeText(context, "APK install failed: ${it.message}", Toast.LENGTH_SHORT).show() }
                                }
                                com.bit.workspace.OpenTargetCategory.CODE -> {
                                    editingFile = entry
                                }
                                else -> {
                                    viewingFileArea = currentArea
                                    viewingFile = entry
                                }
                            }
                        },
                        onExportFile = { entry ->
                            bitHaptics.pop()
                            pendingExportEntry = entry
                            exportLauncher.launch(entry.name)
                        },
                        onDeleteFile = {
                            bitHaptics.pop()
                            pendingDeleteFile = it
                        },
                    )
                }
                2 -> {
                    val repoDir = remember(ws.id, ws.root) { viewModel.resolveFilesRoot() }
                    WorkspaceGitTab(
                        repoDir = repoDir,
                        onOpenFile = { relPath ->
                            val clean = relPath.trimStart('/')
                            editingFile = WorkspaceFileEntry(
                                name = clean.substringAfterLast('/'),
                                path = clean,
                                isDirectory = false,
                                sizeBytes = java.io.File(repoDir, clean).length(),
                                updatedAt = java.io.File(repoDir, clean).lastModified()
                            )
                        },
                        onRefreshWorkspaceFiles = { viewModel.refresh() },
                        onStatusUpdated = { snap -> gitSnapshot = snap }
                    )
                }
            }
        }
    }

    // Delete File/Folder Confirmation Dialog
    if (pendingDeleteFile != null) {
        val target = pendingDeleteFile!!
        AlertDialog(
            onDismissRequest = { pendingDeleteFile = null },
            icon = {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(if (target.isDirectory) "Delete Folder?" else "Delete File?")
            },
            text = {
                val itemCount = remember(target.path) {
                    if (target.isDirectory) viewModel.countItemsInDirectory(target.path) else 0
                }
                Text(
                    if (target.isDirectory) {
                        if (itemCount > 0)
                            "Are you sure you want to permanently delete \"${target.name}\" and its $itemCount items? A ShadowGit backup snapshot will be created before deletion."
                        else
                            "Are you sure you want to permanently delete empty folder \"${target.name}\"?"
                    } else {
                        "Are you sure you want to permanently delete \"${target.name}\"? A ShadowGit backup snapshot will be created before deletion."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        bitHaptics.thud()
                        viewModel.deleteFile(target)
                        Toast.makeText(context, "Deleted \"${target.name}\"", Toast.LENGTH_SHORT).show()
                        pendingDeleteFile = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteFile = null },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cancel")
                }
            },
            shape = RoundedCornerShape(24.dp)
        )
    }

    // Custom URL Dialog
    if (showCustomUrlDialog) {
        var customUrl by remember { mutableStateOf("") }
        var customSha by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCustomUrlDialog = false },
            title = { Text("Install Custom Rootfs") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Enter direct HTTP/HTTPS link to a .tar.xz or .tar.gz rootfs archive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Custom Rootfs URL",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        OutlinedTextField(
                            value = customUrl,
                            onValueChange = { customUrl = it },
                            placeholder = { Text("https://example.com/rootfs.tar.xz") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Expected SHA-256 (Optional)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        OutlinedTextField(
                            value = customSha,
                            onValueChange = { customSha = it },
                            placeholder = { Text("64-character hex hash") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customUrl.isNotBlank()) {
                            val url = customUrl.trim()
                            val sha = customSha.trim().ifBlank { null }
                            showCustomUrlDialog = false
                            pendingConsentCustomUrl = url to sha
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Next")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomUrlDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Rootfs Download Consent Dialog for Catalog Distro
    pendingConsentDistro?.let { distro ->
        RootfsDownloadConsentDialog(
            distroName = "${distro.name} ${distro.version}",
            downloadSizeText = distro.sizeText,
            sha256 = distro.sha256,
            onConfirm = {
                val d = distro
                pendingConsentDistro = null
                viewModel.installRootfs(d.downloadUrl, d.sha256)
            },
            onDismiss = {
                pendingConsentDistro = null
            }
        )
    }

    // Rootfs Download Consent Dialog for Custom URL
    pendingConsentCustomUrl?.let { (url, sha) ->
        RootfsDownloadConsentDialog(
            distroName = "Custom Linux Distribution",
            downloadSizeText = "External Mirror",
            sha256 = sha,
            onConfirm = {
                pendingConsentCustomUrl = null
                viewModel.installRootfs(url, sha)
            },
            onDismiss = {
                pendingConsentCustomUrl = null
            }
        )
    }

    // Create File Dialog
    if (showCreateFileDialog) {
        var newFileName by remember { mutableStateOf("") }
        var initialContent by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFileDialog = false },
            title = { Text("New Workspace File") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text("File name (e.g. main.py, test.sh)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = initialContent,
                        onValueChange = { initialContent = it },
                        label = { Text("Content (Optional)") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFileName.isNotBlank()) {
                            val relPath = if (currentPath.isBlank()) newFileName.trim() else "$currentPath/${newFileName.trim()}"
                            scope.launch {
                                runCatching {
                                    viewModel.writeText(relPath, initialContent)
                                }.onSuccess { entry ->
                                    showCreateFileDialog = false
                                    editingFile = entry
                                }.onFailure { e ->
                                    Toast.makeText(context, "Failed to create file: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFileDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Create Folder Dialog
    if (showCreateFolderDialog) {
        var newFolderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name (e.g. src, components)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFolderName.isNotBlank()) {
                            val relPath = if (currentPath.isBlank()) newFolderName.trim() else "$currentPath/${newFolderName.trim()}"
                            scope.launch {
                                runCatching {
                                    viewModel.createFolder(relPath)
                                }.onSuccess {
                                    showCreateFolderDialog = false
                                }.onFailure { e ->
                                    Toast.makeText(context, "Failed to create folder: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showProcessesSheet) {
        WorkspaceProcessesSheet(
            workspace = ws,
            onDismiss = { showProcessesSheet = false },
            onOpenTerminal = { targetProcId ->
                showProcessesSheet = false
                onOpenTerminal(ws, targetProcId)
            }
        )
    }

    if (showChangesSheet) {
        WorkspaceChangesSheet(
            workspaceId = workspaceId,
            workspace = ws,
            onDismiss = { showChangesSheet = false },
            onOpenFile = { entry ->
                editingFile = entry
            },
            onChangesReverted = {
                viewModel.loadWorkspace(workspaceId)
            }
        )
    }

    viewingFile?.let { entry ->
        val hostFile = viewModel.resolveHostFile(entry.path, viewingFileArea)
        val siblings = remember(files, viewingFileArea) {
            files.filter {
                !it.isDirectory &&
                    com.bit.workspace.OpenTargetResolver.classify(it.name) == com.bit.workspace.OpenTargetCategory.IMAGE
            }.map { viewModel.resolveHostFile(it.path, viewingFileArea) }
        }
        WorkspaceFileViewerSheet(
            workspaceId = workspaceId,
            area = viewingFileArea,
            file = hostFile,
            relativePath = entry.path,
            siblingImages = siblings,
            onOpenHtmlPreview = { file ->
                viewingFile = null
                htmlPreviewFile = file
            },
            onDismiss = {
                viewingFile = null
                viewModel.refresh()
            }
        )
    }

    htmlPreviewFile?.let { file ->
        val root = viewModel.resolveFilesRoot()
        val rel = runCatching { file.canonicalFile.relativeTo(root.canonicalFile).path.replace('\\', '/') }
            .getOrDefault(file.name)
        com.bit.ui.components.WebPreviewSheet(
            initialTarget = "${com.bit.workspace.OpenTargetResolver.ASSET_BASE_URL}/${ws.root}/$rel",
            workspaceId = ws.root,
            onOpenSourceInEditor = { path ->
                htmlPreviewFile = null
                editingFile = WorkspaceFileEntry(
                    name = path.substringAfterLast('/'),
                    path = path.trimStart('/'),
                    isDirectory = false,
                    sizeBytes = file.length(),
                    updatedAt = file.lastModified()
                )
            },
            onDismiss = { htmlPreviewFile = null }
        )
    }
    }
}

@Composable
private fun EnvironmentTabContent(
    workspace: WorkspaceEntity,
    workspaceFilesRoot: java.io.File,
    installedDistro: com.bit.repo.InstalledDistroInfo?,
    availableDistros: List<com.bit.repo.LinuxDistro>,
    isInstalling: Boolean,
    installProgress: me.rerere.workspace.RootfsInstallProgress?,
    installError: String?,
    pythonVersion: String?,
    gitVersion: String? = null,
    nodeVersion: String? = null,
    npmVersion: String? = null,
    androidSdkVersion: String? = null,
    gradleVersion: String? = null,
    isProvisioningPython: Boolean,
    onInstallDistro: (com.bit.repo.LinuxDistro) -> Unit,
    onInstallPython: () -> Unit,
    onInstallAndroidSdk: () -> Unit,
    onRefreshPython: () -> Unit,
    onCustomUrl: () -> Unit,
    onToolApprovalChange: (String, Boolean) -> Unit,
    onOpenTerminal: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    var showDistroSwitcher by remember { mutableStateOf(false) }
    val isReady = workspace.shellStatus == WorkspaceShellStatus.READY.name && installedDistro != null
    val workspaceSkillsCount by produceState(initialValue = 0, key1 = workspaceFilesRoot) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.bit.skills.SkillManager.getInstance(context).scanWorkspaceSkills(workspaceFilesRoot).size }.getOrDefault(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (isReady) {
            val distroIconRes = when {
                installedDistro.isUbuntu -> com.bit.R.drawable.ic_distro_ubuntu
                installedDistro.isAlpine -> com.bit.R.drawable.ic_distro_alpine
                installedDistro.isDebian -> com.bit.R.drawable.ic_distro_debian
                else -> com.bit.R.drawable.ic_distro_linux
            }

            SettingsSectionCard(header = "Linux environment") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(id = distroIconRes),
                        contentDescription = installedDistro.prettyName,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        tint = Color.Unspecified
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = installedDistro.prettyName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${installedDistro.arch} · ${installedDistro.packageManager}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "Ready",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = ext.positive
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = 60.dp, end = 16.dp),
                    color = scheme.outlineVariant.copy(alpha = 0.42f)
                )
                NavRow(
                    title = "Terminal",
                    icon = TnIcons.Terminal,
                    tone = SettingsGroupTone.MODELS_CHAT,
                    trailingValue = "Open shell",
                    onClick = onOpenTerminal
                )
                SettingsRow(
                    title = "Workspace skills",
                    subtitle = ".agent/skills",
                    icon = TnIcons.Sparkles,
                    tone = SettingsGroupTone.AGENT_TOOLS
                ) {
                    Text(
                        text = if (workspaceSkillsCount > 0) "$workspaceSkillsCount active" else "None",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
                NavRow(
                    title = if (showDistroSwitcher) "Hide distributions" else "Switch distribution",
                    icon = TnIcons.Package,
                    tone = SettingsGroupTone.SYSTEM,
                    trailingValue = installedDistro.sizeText,
                    showDivider = false,
                    onClick = { showDistroSwitcher = !showDistroSwitcher }
                )
            }

            val pyText = when {
                pythonVersion != null -> pythonVersion.replace("Python ", "v")
                isProvisioningPython -> "Installing..."
                else -> "Not installed"
            }
            val gitText = when {
                gitVersion != null -> gitVersion
                isProvisioningPython -> "Installing..."
                else -> "Not installed"
            }
            val nodeText = when {
                nodeVersion != null && npmVersion != null -> "$nodeVersion · npm $npmVersion"
                nodeVersion != null -> nodeVersion
                isProvisioningPython -> "Installing..."
                else -> "Not installed"
            }
            val sdkText = when {
                androidSdkVersion != null && gradleVersion != null -> "$androidSdkVersion · Gradle"
                androidSdkVersion != null -> androidSdkVersion
                gradleVersion != null -> gradleVersion
                isProvisioningPython -> "Installing..."
                else -> "Not installed"
            }
            val hasDevTools = pythonVersion != null && nodeVersion != null && gitVersion != null
            val hasAndroidTools = androidSdkVersion != null && gradleVersion != null

            SettingsSectionCard(
                header = "Toolchain",
                footer = if (isProvisioningPython) "Installing toolchain packages in background..." else null
            ) {
                ToolchainStatusRow("Python", pyText, pythonVersion != null, onClick = onRefreshPython)
                ToolchainStatusRow("Git & gh CLI", gitText, gitVersion != null)
                ToolchainStatusRow("Node & npm", nodeText, nodeVersion != null)
                ToolchainStatusRow(
                    label = "Android SDK & Gradle",
                    value = sdkText,
                    installed = androidSdkVersion != null || gradleVersion != null,
                    showDivider = isProvisioningPython || !hasDevTools || !hasAndroidTools
                )
                if (isProvisioningPython) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                } else {
                    if (!hasDevTools) {
                        SettingsRow(
                            title = "Install Python, Git & Node",
                            icon = TnIcons.Download,
                            tone = SettingsGroupTone.RUNTIME_GREEN,
                            showDivider = !hasAndroidTools,
                            onClick = onInstallPython
                        ) {
                            Text(
                                text = "Install",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = scheme.primary
                            )
                        }
                    }
                    if (!hasAndroidTools) {
                        SettingsRow(
                            title = "Install Android SDK & Gradle",
                            icon = TnIcons.Download,
                            tone = SettingsGroupTone.MODELS_CHAT,
                            showDivider = false,
                            onClick = onInstallAndroidSdk
                        ) {
                            Text(
                                text = "Install",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = scheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (isInstalling) {
            val stageName = when (installProgress?.stage) {
                RootfsInstallStage.DOWNLOADING -> "Downloading archive..."
                RootfsInstallStage.VERIFYING -> "Verifying SHA-256 signature..."
                RootfsInstallStage.EXTRACTING -> "Extracting filesystem (${installProgress.entriesExtracted} files)..."
                RootfsInstallStage.CONFIGURING -> "Configuring sandbox..."
                RootfsInstallStage.INSTALLED -> "Finalizing..."
                null -> "Preparing environment..."
            }
            val displayMessage = installProgress?.customStageMessage ?: stageName
            val remaining = installProgress?.estimatedSecondsRemaining

            SettingsSectionCard(header = "Setting up environment") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = displayMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (remaining != null && remaining > 0) {
                            Text(
                                text = "~${remaining}s",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    val total = installProgress?.totalBytes
                    val read = installProgress?.bytesRead ?: 0L
                    if (total != null && total > 0) {
                        val progress = (read.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "${read / (1024 * 1024)} MB of ${total / (1024 * 1024)} MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        if (!isInstalling && (!isReady || showDistroSwitcher)) {
            SettingsSectionCard(
                header = if (isReady) "Available distributions" else "Linux distributions",
                footer = installError?.let { "Setup error: $it" }
                    ?: "Downloads are SHA-256 verified before extraction."
            ) {
                availableDistros.forEach { distro ->
                    LinuxDistroItemRow(
                        distro = distro,
                        onInstall = { onInstallDistro(distro) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 60.dp, end = 16.dp),
                        color = scheme.outlineVariant.copy(alpha = 0.42f)
                    )
                }
                NavRow(
                    title = "Custom rootfs URL",
                    subtitle = ".tar.xz or .tar.gz archive",
                    icon = TnIcons.Link,
                    tone = SettingsGroupTone.SYSTEM,
                    showDivider = false,
                    onClick = onCustomUrl
                )
            }
        }

        SettingsSectionCard(
            header = "Tool approvals",
            footer = "Require confirmation before BIT runs these actions in this workspace."
        ) {
            val approvals = workspace.toolApprovalOverrides()
            SwitchRow(
                title = "Shell commands",
                icon = TnIcons.Terminal,
                tone = SettingsGroupTone.SYSTEM,
                checked = approvals["workspace_shell"] ?: true,
                onCheckedChange = { onToolApprovalChange("workspace_shell", it) }
            )
            SwitchRow(
                title = "Write files",
                icon = TnIcons.Code,
                tone = SettingsGroupTone.MODELS_CHAT,
                checked = approvals["workspace_write_file"] ?: false,
                onCheckedChange = { onToolApprovalChange("workspace_write_file", it) }
            )
            SwitchRow(
                title = "Edit files",
                icon = TnIcons.Difference,
                tone = SettingsGroupTone.AGENT_TOOLS,
                checked = approvals["workspace_edit_file"] ?: false,
                showDivider = false,
                onCheckedChange = { onToolApprovalChange("workspace_edit_file", it) }
            )
        }
    }
}

@Composable
private fun ToolchainStatusRow(
    label: String,
    value: String,
    installed: Boolean,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 50.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (installed) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = scheme.outlineVariant.copy(alpha = 0.42f)
            )
        }
    }
}

@Composable
private fun LinuxDistroItemRow(
    distro: com.bit.repo.LinuxDistro,
    onInstall: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val itemIconRes = when (distro.id) {
        "ubuntu" -> com.bit.R.drawable.ic_distro_ubuntu
        "alpine" -> com.bit.R.drawable.ic_distro_alpine
        "debian" -> com.bit.R.drawable.ic_distro_debian
        else -> com.bit.R.drawable.ic_distro_linux
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInstall)
            .defaultMinSize(minHeight = 62.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(id = itemIconRes),
            contentDescription = distro.name,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp)),
            tint = Color.Unspecified
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = distro.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = distro.version,
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
            }
            Text(
                text = distro.description,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = CircleShape,
            color = if (distro.isDownloaded) scheme.primaryContainer else scheme.surfaceContainerHighest
        ) {
            Text(
                text = if (distro.isDownloaded) "Use cached" else distro.sizeText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (distro.isDownloaded) scheme.onPrimaryContainer else scheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun FilesTabContent(
    currentPath: String,
    currentArea: WorkspaceStorageArea,
    files: List<WorkspaceFileEntry>,
    onAreaChange: (WorkspaceStorageArea) -> Unit,
    onOpenDir: (String) -> Unit,
    onGoUp: () -> Unit,
    onRefresh: () -> Unit,
    onNewFile: () -> Unit,
    onNewFolder: () -> Unit,
    activeChanges: List<com.bit.agent.harness.coding.SessionFileChange> = emptyList(),
    gitStatusByPath: Map<String, com.bit.workspace.GitBadge> = emptyMap(),
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    resolveHostFile: (WorkspaceFileEntry) -> java.io.File? = { null },
    onOpenChanges: () -> Unit = {},
    onImport: () -> Unit,
    onOpenFile: (WorkspaceFileEntry) -> Unit,
    onExportFile: (WorkspaceFileEntry) -> Unit,
    onDeleteFile: (WorkspaceFileEntry) -> Unit,
) {
    val statusSuccess = WorkspaceStatusColors.success()
    val filteredFiles = remember(files, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) files else files.filter { it.name.contains(q, ignoreCase = true) }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            AppleSegmentedPill(
                options = listOf(
                    WorkspaceStorageArea.FILES to "/workspace",
                    WorkspaceStorageArea.LINUX to "Rootfs (/)"
                ),
                selected = currentArea,
                onSelect = onAreaChange
            )
        }

        Spacer(Modifier.height(10.dp))

        val basePath = if (currentArea == WorkspaceStorageArea.FILES) "/workspace" else ""
        val displayPath = if (currentPath.isBlank()) (if (basePath.isBlank()) "/" else basePath) else "$basePath/$currentPath"

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onGoUp,
                    enabled = currentPath.isNotBlank(),
                ) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Up")
                }

                Text(
                    text = displayPath,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (currentArea == WorkspaceStorageArea.FILES) {
                    IconButton(onClick = onNewFile) {
                        Icon(Icons.Rounded.Add, contentDescription = "New File")
                    }
                    IconButton(onClick = onNewFolder) {
                        Icon(TnIcons.FolderPlus, contentDescription = "New Folder")
                    }
                    IconButton(onClick = onImport) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = "Import")
                    }
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                }
            }
        }

        if (currentArea == WorkspaceStorageArea.FILES && activeChanges.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenChanges)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Difference,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = statusSuccess
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "${activeChanges.size} ${if (activeChanges.size == 1) "file" else "files"} changed",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    val totalAdded = activeChanges.sumOf { it.added }
                    val totalRemoved = activeChanges.sumOf { it.removed }
                    if (totalAdded > 0) {
                        Text(
                            text = "+$totalAdded",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = statusSuccess
                        )
                    }
                    if (totalRemoved > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "-$totalRemoved",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = TnIcons.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search files",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }, modifier = Modifier.size(22.dp)) {
                        Icon(TnIcons.X, contentDescription = "Clear search", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (filteredFiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (currentArea == WorkspaceStorageArea.FILES) TnIcons.Folder else TnIcons.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Text(
                        text = if (currentArea == WorkspaceStorageArea.FILES) "Empty folder" else "Rootfs not installed",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (currentArea == WorkspaceStorageArea.FILES)
                            "Create a file or import assets to start working."
                        else
                            "Choose a distribution in Environment to explore system files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                    if (currentArea == WorkspaceStorageArea.FILES) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onImport) { Text("Import") }
                            FilledTonalButton(onClick = onNewFile, shape = CircleShape) { Text("New file") }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = com.bit.ui.components.DesignTokens.bottomContentPadding(24.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(filteredFiles, key = { _, it -> it.path }) { index, entry ->
                    val position = when {
                        filteredFiles.size == 1 -> ItemPosition.ONLY
                        index == 0 -> ItemPosition.FIRST
                        index == filteredFiles.lastIndex -> ItemPosition.LAST
                        else -> ItemPosition.MIDDLE
                    }

                    val change = remember(activeChanges, entry.path) {
                        activeChanges.firstOrNull {
                            it.relPath == entry.path ||
                            it.relPath.endsWith("/${entry.path}") ||
                            entry.path.endsWith("/${it.relPath}")
                        }
                    }
                    val gitBadge = remember(gitStatusByPath, entry.path, entry.isDirectory) {
                        val rel = entry.path.trimStart('/')
                        gitStatusByPath[rel] ?: if (entry.isDirectory) {
                            val prefix = if (rel.isEmpty()) "" else "$rel/"
                            gitStatusByPath.entries.firstOrNull { it.key.startsWith(prefix) }?.value
                        } else null
                    }
                    val hostFile = remember(entry.path, currentArea) { resolveHostFile(entry) }
                    PhysicsSwipeToDelete(
                        onDelete = {
                            onDeleteFile(entry)
                        },
                        position = position,
                        modifier = Modifier.animateItem()
                    ) { cardShape ->
                        FileEntryRow(
                            entry = entry,
                            hostFile = hostFile,
                            change = change,
                            gitBadge = gitBadge,
                            shape = cardShape,
                            onClick = {
                                if (entry.isDirectory) {
                                    onOpenDir(entry.path)
                                } else {
                                    onOpenFile(entry)
                                }
                            },
                            onExport = { onExportFile(entry) },
                            onDelete = { onDeleteFile(entry) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileEntryRow(
    entry: WorkspaceFileEntry,
    hostFile: java.io.File? = null,
    change: com.bit.agent.harness.coding.SessionFileChange? = null,
    gitBadge: com.bit.workspace.GitBadge? = null,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp),
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val ext = MaterialTheme.extendedColors
    var showMenu by remember { mutableStateOf(false) }
    val hasChange = change != null && !entry.isDirectory
    val greenColor = WorkspaceStatusColors.success()
    val category = remember(entry.name, entry.isDirectory) {
        if (entry.isDirectory) null else com.bit.workspace.OpenTargetResolver.classify(entry.name)
    }
    val itemIcon = when {
        entry.isDirectory -> TnIcons.Folder
        category == com.bit.workspace.OpenTargetCategory.WEB_HTML -> TnIcons.Globe
        category == com.bit.workspace.OpenTargetCategory.CODE -> TnIcons.Code
        category == com.bit.workspace.OpenTargetCategory.ARCHIVE -> TnIcons.Package
        category == com.bit.workspace.OpenTargetCategory.APK -> TnIcons.Package
        category == com.bit.workspace.OpenTargetCategory.VIDEO -> TnIcons.PlayerPlay
        else -> fileIconFor(entry.name, entry.isDirectory)
    }
    val isThumbPreview = !entry.isDirectory && hostFile != null && hostFile.exists() &&
        (category == com.bit.workspace.OpenTargetCategory.IMAGE ||
            category == com.bit.workspace.OpenTargetCategory.GIF ||
            category == com.bit.workspace.OpenTargetCategory.SVG)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (entry.isDirectory) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        else if (hasChange) greenColor.copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isThumbPreview) {
                        AsyncImage(
                            model = hostFile,
                            contentDescription = entry.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                        )
                    } else {
                        Icon(
                            imageVector = itemIcon,
                            contentDescription = null,
                            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
                                   else if (hasChange) greenColor
                                   else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (hasChange) greenColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!entry.isDirectory) {
                    Text(
                        text = formatFileSize(entry.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (gitBadge != null) {
                val badgeColor = when (gitBadge) {
                    com.bit.workspace.GitBadge.ADDED -> ext.positive
                    com.bit.workspace.GitBadge.MODIFIED -> ext.warning
                    com.bit.workspace.GitBadge.DELETED -> MaterialTheme.colorScheme.error
                    com.bit.workspace.GitBadge.UNTRACKED -> MaterialTheme.colorScheme.tertiary
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Text(
                        text = gitBadge.code,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (hasChange) {
                if (change!!.added > 0) {
                    Text(
                        text = "+${change.added}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = greenColor,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                if (change.removed > 0) {
                    Text(
                        text = "-${change.removed}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
            }

            Box {
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onClick()
                            }
                        )
                        if (hostFile != null && hostFile.exists()) {
                            DropdownMenuItem(
                                text = { Text("Share") },
                                leadingIcon = { Icon(TnIcons.Share, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val mime = com.bit.workspace.OpenTargetResolver.mimeTypeFor(entry.name, category ?: com.bit.workspace.OpenTargetCategory.BINARY)
                                    com.bit.browser.LocalWorkspaceAssetBridge.shareFile(context, hostFile, mime)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Open externally") },
                                leadingIcon = { Icon(Icons.Rounded.Launch, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val mime = com.bit.workspace.OpenTargetResolver.mimeTypeFor(entry.name, category ?: com.bit.workspace.OpenTargetCategory.BINARY)
                                    com.bit.browser.LocalWorkspaceAssetBridge.openWithExternalChooser(context, hostFile, mime)
                                }
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text("Copy path") },
                        leadingIcon = { Icon(TnIcons.Copy, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            clipboard.setText(AnnotatedString(entry.path))
                            Toast.makeText(context, "Copied ${entry.path}", Toast.LENGTH_SHORT).show()
                        }
                    )
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Export via SAF") },
                            leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onExport()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val exp = (Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt()
    val pre = "KMGTPE"[exp - 1]
    return String.format("%.1f %sB", bytes / Math.pow(1024.0, exp.toDouble()), pre)
}

private fun queryFileName(context: Context, uri: Uri): String? {
    val cursor = context.contentResolver.query(uri, null, null, null, null) ?: return null
    return cursor.use {
        if (it.moveToFirst()) {
            val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0) it.getString(nameIndex) else null
        } else null
    }
}

@Composable
private fun RootfsDownloadConsentDialog(
    distroName: String,
    downloadSizeText: String,
    sha256: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bitHaptics = LocalBitHaptics.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Linux Environment Installation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Prominent Google Play disclosure notice
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Installs an open-source Linux environment for running code — binaries are downloaded directly from official open-source distribution mirrors and are not distributed via Google Play.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                        lineHeight = 18.sp
                    )
                }

                // Distribution details
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Distribution", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(distroName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Download Size", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(downloadSizeText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Integrity", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = if (!sha256.isNullOrBlank()) "SHA-256 Verified" else "Custom (Unverified)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (!sha256.isNullOrBlank()) Color(0xFF22C55E) else MaterialTheme.colorScheme.error
                        )
                    }
                }

                // Sandboxing guarantee
                Text(
                    text = "Runs 100% on-device inside an unprivileged PRoot user-space sandbox strictly within BIT's private app storage. No root access, and no access to external files, photos, or device partitions.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    bitHaptics.pop()
                    onConfirm()
                },
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("I Understand, Download & Install")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    bitHaptics.selection()
                    onDismiss()
                }
            ) {
                Text("Cancel")
            }
        },
        shape = RoundedCornerShape(24.dp)
    )
}
