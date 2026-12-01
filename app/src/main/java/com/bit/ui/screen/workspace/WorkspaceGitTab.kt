package com.bit.ui.screen.workspace

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.agent.harness.coding.Diff
import com.bit.github.GitHubAuthManager
import com.bit.ui.components.BitSwitch
import com.bit.ui.icons.TnIcons
import com.bit.ui.run.DiffDisplayMode
import com.bit.ui.run.UnifiedOrSplitDiffBlock
import com.bit.ui.theme.MapleMonoFontFamily
import com.bit.ui.theme.extendedColors
import com.bit.workspace.GitBadge
import com.bit.workspace.GitBranchItem
import com.bit.workspace.GitCommitSummary
import com.bit.workspace.GitFileStatusItem
import com.bit.workspace.GitStashItem
import com.bit.workspace.GitStatusSnapshot
import com.bit.workspace.JGitWorkspaceClient
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class GitSubTab(val label: String) {
    CHANGES("Changes"),
    HISTORY("History"),
    STASH("Stash")
}

private data class GitDiffViewerRequest(
    val title: String,
    val subtitle: String,
    val relPath: String?,
    val diffText: String
)

/**
 * Native in-app Git UI powered by [JGitWorkspaceClient] (Eclipse JGit off main thread).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceGitTab(
    repoDir: File,
    onOpenFile: (String) -> Unit,
    onRefreshWorkspaceFiles: () -> Unit,
    onStatusUpdated: (GitStatusSnapshot) -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val scope = rememberCoroutineScope()

    var snapshot by remember(repoDir.absolutePath) { mutableStateOf<GitStatusSnapshot?>(null) }
    var commits by remember(repoDir.absolutePath) { mutableStateOf<List<GitCommitSummary>>(emptyList()) }
    var branches by remember(repoDir.absolutePath) { mutableStateOf<List<GitBranchItem>>(emptyList()) }
    var stashes by remember(repoDir.absolutePath) { mutableStateOf<List<GitStashItem>>(emptyList()) }
    var isBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var selectedSubTab by remember { mutableStateOf(GitSubTab.CHANGES) }

    var showCloneDialog by remember { mutableStateOf(false) }
    var showBranchesSheet by remember { mutableStateOf(false) }
    var showCommitSheet by remember { mutableStateOf(false) }
    var showRemoteDialog by remember { mutableStateOf(false) }
    var showStashSaveDialog by remember { mutableStateOf(false) }
    var pendingDiscardItem by remember { mutableStateOf<GitFileStatusItem?>(null) }
    var diffViewerRequest by remember { mutableStateOf<GitDiffViewerRequest?>(null) }

    fun loadGitToken(): String? = runCatching {
        GitHubAuthManager.getInstance(context).loadCredential()?.token
    }.getOrNull()

    fun reloadAll(triggerWorkspaceRefresh: Boolean = false) {
        scope.launch {
            val st = JGitWorkspaceClient.status(repoDir)
            snapshot = st
            onStatusUpdated(st)
            if (st.isRepo) {
                commits = JGitWorkspaceClient.history(repoDir, maxCount = 60)
                branches = JGitWorkspaceClient.branches(repoDir)
                stashes = JGitWorkspaceClient.stashList(repoDir)
            } else {
                commits = emptyList()
                branches = emptyList()
                stashes = emptyList()
            }
            if (triggerWorkspaceRefresh) onRefreshWorkspaceFiles()
        }
    }

    LaunchedEffect(repoDir.absolutePath) {
        reloadAll(triggerWorkspaceRefresh = false)
    }

    val current = snapshot
    if (current == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = scheme.primary)
        }
        return
    }

    if (!current.isRepo) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 24.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = scheme.primaryContainer,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(TnIcons.Folder, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
                }
            }
            Text(
                text = "Not a Git repository yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface
            )
            Text(
                text = "Initialize version control directly on-device or clone a repository into this workspace.",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        isBusy = true
                        scope.launch {
                            val res = JGitWorkspaceClient.initRepo(repoDir)
                            isBusy = false
                            res.onSuccess {
                                statusMessage = "Initialized repository on main"
                                reloadAll(triggerWorkspaceRefresh = true)
                            }.onFailure {
                                Toast.makeText(context, "Git init failed: ${it.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Initialize Git repository")
                }
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = { showCloneDialog = true },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clone")
                }
            }
        }

        if (showCloneDialog) {
            GitCloneDialog(
                hasSavedToken = !loadGitToken().isNullOrBlank(),
                onDismiss = { showCloneDialog = false },
                onConfirm = { url, useSavedToken ->
                    showCloneDialog = false
                    isBusy = true
                    scope.launch {
                        val token = if (useSavedToken) loadGitToken() else null
                        val res = JGitWorkspaceClient.cloneRepo(url, repoDir, token)
                        isBusy = false
                        res.onSuccess {
                            statusMessage = "Cloned repository"
                            reloadAll(triggerWorkspaceRefresh = true)
                        }.onFailure {
                            Toast.makeText(context, "Clone failed: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header status & remote bar
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = CircleShape,
                        color = scheme.primaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showBranchesSheet = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = current.branch.ifBlank { "main" },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onPrimaryContainer
                            )
                            Icon(TnIcons.ChevronDown, contentDescription = "Switch branch", tint = scheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
                        }
                    }

                    if (current.aheadCount > 0 || current.behindCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "↑${current.aheadCount} ↓${current.behindCount}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    IconButton(
                        enabled = !isBusy,
                        onClick = { reloadAll(triggerWorkspaceRefresh = true) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Git status", tint = scheme.onSurfaceVariant)
                    }

                    Button(
                        enabled = !isBusy && (current.staged.isNotEmpty() || commits.isNotEmpty()),
                        onClick = { showCommitSheet = true },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 38.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Commit", style = MaterialTheme.typography.labelLarge)
                    }
                }

                // Remote action row (Fetch / Pull / Push / Remote)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasRemote = current.remotes.isNotEmpty()
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = {
                            if (!hasRemote) {
                                showRemoteDialog = true
                            } else {
                                isBusy = true
                                scope.launch {
                                    val res = JGitWorkspaceClient.fetch(repoDir, loadGitToken())
                                    isBusy = false
                                    statusMessage = res.getOrElse { "Fetch failed: ${it.message}" }
                                    reloadAll()
                                }
                            }
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (hasRemote) "Fetch" else "Add remote", style = MaterialTheme.typography.labelMedium)
                    }

                    if (hasRemote) {
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                isBusy = true
                                scope.launch {
                                    val res = JGitWorkspaceClient.pull(repoDir, loadGitToken())
                                    isBusy = false
                                    statusMessage = res.getOrElse { "Pull failed: ${it.message}" }
                                    reloadAll(triggerWorkspaceRefresh = true)
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pull", style = MaterialTheme.typography.labelMedium)
                        }

                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                isBusy = true
                                scope.launch {
                                    val res = JGitWorkspaceClient.push(repoDir, loadGitToken())
                                    isBusy = false
                                    statusMessage = res.getOrElse { "Push failed: ${it.message}" }
                                    reloadAll()
                                }
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 36.dp)
                        ) {
                            Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Push", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    TextButton(
                        enabled = !isBusy,
                        onClick = { showRemoteDialog = true },
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Text(
                            text = current.remotes.firstOrNull()?.second?.substringAfter("://")?.take(28) ?: "Configure origin",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Sub-tabs: Changes | History | Stash
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            GitSubTab.entries.forEachIndexed { idx, tab ->
                val countSuffix = when (tab) {
                    GitSubTab.CHANGES -> " (${current.staged.size + current.unstaged.size})"
                    GitSubTab.HISTORY -> " (${commits.size})"
                    GitSubTab.STASH -> if (stashes.isNotEmpty()) " (${stashes.size})" else ""
                }
                SegmentedButton(
                    selected = selectedSubTab == tab,
                    onClick = { selectedSubTab = tab },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = GitSubTab.entries.size)
                ) {
                    Text(tab.label + countSuffix, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        when (selectedSubTab) {
            GitSubTab.CHANGES -> {
                GitChangesView(
                    staged = current.staged,
                    unstaged = current.unstaged,
                    isBusy = isBusy,
                    positiveColor = ext.positive,
                    warningColor = ext.warning,
                    onStageAll = {
                        isBusy = true
                        scope.launch {
                            JGitWorkspaceClient.stageAll(repoDir)
                            isBusy = false
                            reloadAll()
                        }
                    },
                    onStageFile = { item ->
                        scope.launch {
                            JGitWorkspaceClient.stageFile(repoDir, item.relPath)
                            reloadAll()
                        }
                    },
                    onUnstageFile = { item ->
                        scope.launch {
                            JGitWorkspaceClient.unstageFile(repoDir, item.relPath)
                            reloadAll()
                        }
                    },
                    onDiscardFile = { item -> pendingDiscardItem = item },
                    onInspectDiff = { item ->
                        scope.launch {
                            val diff = JGitWorkspaceClient.diffFile(repoDir, item.relPath, staged = item.staged)
                            diffViewerRequest = GitDiffViewerRequest(
                                title = item.relPath.substringAfterLast('/'),
                                subtitle = if (item.staged) "Staged · ${item.relPath}" else "Working tree · ${item.relPath}",
                                relPath = item.relPath,
                                diffText = diff
                            )
                        }
                    }
                )
            }

            GitSubTab.HISTORY -> {
                GitHistoryView(
                    commits = commits,
                    onInspectCommit = { commit ->
                        scope.launch {
                            val diff = JGitWorkspaceClient.commitDiff(repoDir, commit.fullHash)
                            diffViewerRequest = GitDiffViewerRequest(
                                title = commit.message.lineSequence().firstOrNull()?.take(48) ?: commit.shortHash,
                                subtitle = "${commit.shortHash} · ${commit.authorName}",
                                relPath = null,
                                diffText = diff
                            )
                        }
                    }
                )
            }

            GitSubTab.STASH -> {
                GitStashView(
                    stashes = stashes,
                    hasChanges = current.staged.isNotEmpty() || current.unstaged.isNotEmpty(),
                    onSaveStash = { showStashSaveDialog = true },
                    onApply = { item, drop ->
                        isBusy = true
                        scope.launch {
                            val res = JGitWorkspaceClient.stashApply(repoDir, item.index, dropAfter = drop)
                            isBusy = false
                            statusMessage = res.fold(
                                onSuccess = { if (drop) "Popped ${item.refName}" else "Applied ${item.refName}" },
                                onFailure = { "Stash failed: ${it.message}" }
                            )
                            reloadAll(triggerWorkspaceRefresh = true)
                        }
                    },
                    onDrop = { item ->
                        scope.launch {
                            JGitWorkspaceClient.stashDrop(repoDir, item.index)
                            reloadAll()
                        }
                    }
                )
            }
        }
    }

    // Discard confirmation
    pendingDiscardItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDiscardItem = null },
            title = { Text("Discard changes?") },
            text = {
                Text(
                    if (item.badge == GitBadge.UNTRACKED) "Delete untracked file \"${item.relPath}\"?"
                    else "Revert all unstaged edits in \"${item.relPath}\"? This cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                    onClick = {
                        pendingDiscardItem = null
                        scope.launch {
                            JGitWorkspaceClient.discardChanges(repoDir, item.relPath, item.badge)
                            reloadAll(triggerWorkspaceRefresh = true)
                        }
                    }
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDiscardItem = null }) { Text("Cancel") }
            }
        )
    }

    if (showRemoteDialog) {
        GitRemoteDialog(
            currentUrl = current.remotes.firstOrNull()?.second.orEmpty(),
            onDismiss = { showRemoteDialog = false },
            onSave = { url ->
                showRemoteDialog = false
                scope.launch {
                    val res = JGitWorkspaceClient.addRemote(repoDir, "origin", url)
                    statusMessage = res.fold(onSuccess = { "Updated origin remote" }, onFailure = { "Remote error: ${it.message}" })
                    reloadAll()
                }
            }
        )
    }

    if (showStashSaveDialog) {
        GitStashSaveDialog(
            onDismiss = { showStashSaveDialog = false },
            onSave = { msg ->
                showStashSaveDialog = false
                scope.launch {
                    val res = JGitWorkspaceClient.stashSave(repoDir, msg)
                    statusMessage = res.fold(onSuccess = { "Saved changes to stash" }, onFailure = { "Stash failed: ${it.message}" })
                    reloadAll(triggerWorkspaceRefresh = true)
                }
            }
        )
    }

    if (showBranchesSheet) {
        GitBranchesSheet(
            branches = branches,
            onDismiss = { showBranchesSheet = false },
            onSwitch = { b ->
                showBranchesSheet = false
                scope.launch {
                    val res = JGitWorkspaceClient.checkoutBranch(repoDir, b.name, isRemote = b.isRemote)
                    statusMessage = res.fold(onSuccess = { "Switched to ${b.name}" }, onFailure = { "Checkout failed: ${it.message}" })
                    reloadAll(triggerWorkspaceRefresh = true)
                }
            },
            onCreate = { name ->
                showBranchesSheet = false
                scope.launch {
                    val res = JGitWorkspaceClient.createBranch(repoDir, name, checkout = true)
                    statusMessage = res.fold(onSuccess = { "Created branch $name" }, onFailure = { "Branch failed: ${it.message}" })
                    reloadAll(triggerWorkspaceRefresh = true)
                }
            },
            onDelete = { b ->
                scope.launch {
                    val res = JGitWorkspaceClient.deleteBranch(repoDir, b.name)
                    statusMessage = res.fold(onSuccess = { "Deleted branch ${b.name}" }, onFailure = { "Delete failed: ${it.message}" })
                    reloadAll()
                }
            }
        )
    }

    if (showCommitSheet) {
        GitCommitSheet(
            stagedCount = current.staged.size,
            hasRemote = current.remotes.isNotEmpty(),
            hasHeadCommit = commits.isNotEmpty(),
            onDismiss = { showCommitSheet = false },
            onCommit = { message, authorName, authorEmail, amend, alsoPush ->
                showCommitSheet = false
                isBusy = true
                scope.launch {
                    if (current.staged.isEmpty() && current.unstaged.isNotEmpty() && !amend) {
                        JGitWorkspaceClient.stageAll(repoDir)
                    }
                    val commitRes = JGitWorkspaceClient.commit(
                        repoDir = repoDir,
                        message = message,
                        authorName = authorName,
                        authorEmail = authorEmail,
                        amend = amend
                    )
                    if (commitRes.isSuccess && alsoPush) {
                        val pushRes = JGitWorkspaceClient.push(repoDir, loadGitToken())
                        statusMessage = pushRes.fold(
                            onSuccess = { "Committed & pushed (${commitRes.getOrNull()?.shortHash})" },
                            onFailure = { "Committed ${commitRes.getOrNull()?.shortHash}, push failed: ${it.message}" }
                        )
                    } else {
                        statusMessage = commitRes.fold(
                            onSuccess = { "Committed ${it.shortHash}" },
                            onFailure = { "Commit failed: ${it.message}" }
                        )
                    }
                    isBusy = false
                    reloadAll(triggerWorkspaceRefresh = true)
                }
            }
        )
    }

    diffViewerRequest?.let { req ->
        GitDiffModal(
            request = req,
            onOpenFile = { rel ->
                diffViewerRequest = null
                onOpenFile(rel)
            },
            onDismiss = { diffViewerRequest = null }
        )
    }
}

@Composable
private fun GitChangesView(
    staged: List<GitFileStatusItem>,
    unstaged: List<GitFileStatusItem>,
    isBusy: Boolean,
    positiveColor: Color,
    warningColor: Color,
    onStageAll: () -> Unit,
    onStageFile: (GitFileStatusItem) -> Unit,
    onUnstageFile: (GitFileStatusItem) -> Unit,
    onDiscardFile: (GitFileStatusItem) -> Unit,
    onInspectDiff: (GitFileStatusItem) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    if (staged.isEmpty() && unstaged.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = positiveColor, modifier = Modifier.size(32.dp))
                Text("Working tree clean", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text("No staged, modified, or untracked files.", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (staged.isNotEmpty()) {
            item(key = "hdr_staged") {
                Text(
                    text = "Staged (${staged.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
            itemsIndexed(staged, key = { _, it -> "staged_${it.relPath}" }) { _, item ->
                GitStatusFileRow(
                    item = item,
                    positiveColor = positiveColor,
                    warningColor = warningColor,
                    onClick = { onInspectDiff(item) },
                    primaryActionLabel = "Unstage",
                    onPrimaryAction = { onUnstageFile(item) },
                    onDiscard = null
                )
            }
        }

        if (unstaged.isNotEmpty()) {
            item(key = "hdr_unstaged") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Changes (${unstaged.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(enabled = !isBusy, onClick = onStageAll) {
                        Text("Stage all", color = scheme.primary)
                    }
                }
            }
            itemsIndexed(unstaged, key = { _, it -> "unstaged_${it.relPath}" }) { _, item ->
                GitStatusFileRow(
                    item = item,
                    positiveColor = positiveColor,
                    warningColor = warningColor,
                    onClick = { onInspectDiff(item) },
                    primaryActionLabel = "Stage",
                    onPrimaryAction = { onStageFile(item) },
                    onDiscard = { onDiscardFile(item) }
                )
            }
        }
    }
}

@Composable
private fun GitStatusFileRow(
    item: GitFileStatusItem,
    positiveColor: Color,
    warningColor: Color,
    onClick: () -> Unit,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    onDiscard: (() -> Unit)?
) {
    val scheme = MaterialTheme.colorScheme
    val badgeColor = when (item.badge) {
        GitBadge.ADDED -> positiveColor
        GitBadge.MODIFIED -> warningColor
        GitBadge.DELETED -> scheme.error
        GitBadge.UNTRACKED -> scheme.tertiary
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = badgeColor.copy(alpha = 0.16f)
            ) {
                Text(
                    text = item.badge.code,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.relPath.substringAfterLast('/'),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val parent = item.relPath.substringBeforeLast('/', "")
                if (parent.isNotBlank()) {
                    Text(
                        text = parent,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onDiscard != null) {
                IconButton(onClick = onDiscard, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Restore, contentDescription = "Discard", tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
            TextButton(onClick = onPrimaryAction, modifier = Modifier.heightIn(min = 36.dp)) {
                Text(primaryActionLabel, color = scheme.primary)
            }
        }
    }
}

@Composable
private fun GitHistoryView(
    commits: List<GitCommitSummary>,
    onInspectCommit: (GitCommitSummary) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    if (commits.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No commits yet", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        itemsIndexed(commits, key = { _, it -> it.fullHash }) { idx, commit ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onInspectCommit(commit) }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val railColor = scheme.primary
                val lineColor = scheme.outlineVariant
                Canvas(modifier = Modifier.size(width = 18.dp, height = 42.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    if (idx > 0) {
                        drawLine(lineColor, Offset(cx, 0f), Offset(cx, cy), strokeWidth = 3f)
                    }
                    if (idx < commits.lastIndex) {
                        drawLine(lineColor, Offset(cx, cy), Offset(cx, size.height), strokeWidth = 3f)
                    }
                    drawCircle(railColor, radius = 6.dp.toPx(), center = Offset(cx, cy))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = commit.message.lineSequence().firstOrNull().orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${commit.shortHash} · ${commit.authorName} · ${fmt.format(Date(commit.timeSec * 1000L))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(TnIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            }
            if (idx < commits.lastIndex) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.25f), modifier = Modifier.padding(start = 38.dp))
            }
        }
    }
}

@Composable
private fun GitStashView(
    stashes: List<GitStashItem>,
    hasChanges: Boolean,
    onSaveStash: () -> Unit,
    onApply: (GitStashItem, drop: Boolean) -> Unit,
    onDrop: (GitStashItem) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Stashes (${stashes.size})", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            OutlinedButton(
                enabled = hasChanges,
                onClick = onSaveStash,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Outlined.Inventory2, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save stash")
            }
        }

        if (stashes.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No saved stashes", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(stashes, key = { _, it -> it.refName }) { _, item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(item.refName, style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                            Text(item.message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onApply(item, true) }) { Text("Pop") }
                                TextButton(onClick = { onApply(item, false) }) { Text("Apply") }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { onDrop(item) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Drop stash", tint = scheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitBranchesSheet(
    branches: List<GitBranchItem>,
    onDismiss: () -> Unit,
    onSwitch: (GitBranchItem) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (GitBranchItem) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var newBranchName by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Branches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = newBranchName,
                    onValueChange = { newBranchName = it },
                    placeholder = { Text("New branch name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    enabled = newBranchName.isNotBlank(),
                    onClick = { onCreate(newBranchName) },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Create")
                }
            }
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
            branches.forEach { branch ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (branch.isCurrent) scheme.primaryContainer.copy(alpha = 0.5f) else scheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { if (!branch.isCurrent) onSwitch(branch) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = branch.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (branch.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = scheme.onSurface
                            )
                            Text(
                                text = if (branch.isRemote) "Remote branch" else "Local branch",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        if (branch.isCurrent) {
                            Icon(Icons.Rounded.Check, contentDescription = "Current branch", tint = scheme.primary)
                        } else if (!branch.isRemote) {
                            IconButton(onClick = { onDelete(branch) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete branch", tint = scheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitCommitSheet(
    stagedCount: Int,
    hasRemote: Boolean,
    hasHeadCommit: Boolean,
    onDismiss: () -> Unit,
    onCommit: (message: String, authorName: String, authorEmail: String, amend: Boolean, alsoPush: Boolean) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var message by remember { mutableStateOf("") }
    var authorName by remember { mutableStateOf("BIT User") }
    var authorEmail by remember { mutableStateOf("bit@local.device") }
    var amend by remember { mutableStateOf(false) }
    var alsoPush by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = scheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (stagedCount > 0) "Commit $stagedCount staged file(s)" else "Stage all & Commit",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Commit message") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = authorName,
                    onValueChange = { authorName = it },
                    label = { Text("Author") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = authorEmail,
                    onValueChange = { authorEmail = it },
                    label = { Text("Email") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
            }
            if (hasHeadCommit) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Amend last commit", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    BitSwitch(checked = amend, onCheckedChange = { amend = it })
                }
            }
            if (hasRemote) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Commit and Push", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    BitSwitch(checked = alsoPush, onCheckedChange = { alsoPush = it })
                }
            }
            Button(
                enabled = message.isNotBlank(),
                onClick = { onCommit(message, authorName, authorEmail, amend, alsoPush) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(if (alsoPush) "Commit & Push" else "Commit changes")
            }
        }
    }
}

@Composable
private fun GitCloneDialog(
    hasSavedToken: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (url: String, useSavedToken: Boolean) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var useToken by remember { mutableStateOf(hasSavedToken) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clone repository") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("HTTPS Git URL") },
                    placeholder = { Text("https://github.com/owner/repo.git") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (hasSavedToken) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Use connected GitHub token", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        BitSwitch(checked = useToken, onCheckedChange = { useToken = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = url.isNotBlank(), onClick = { onConfirm(url, useToken) }) {
                Text("Clone")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun GitRemoteDialog(
    currentUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var url by remember { mutableStateOf(currentUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Origin remote URL") },
        text = {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("HTTPS Remote URL") },
                placeholder = { Text("https://github.com/owner/repo.git") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(enabled = url.isNotBlank(), onClick = { onSave(url) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun GitStashSaveDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var msg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save stash") },
        text = {
            OutlinedTextField(
                value = msg,
                onValueChange = { msg = it },
                label = { Text("Stash message (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onSave(msg) }) { Text("Stash") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun GitDiffModal(
    request: GitDiffViewerRequest,
    onOpenFile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    var mode by remember { mutableStateOf(DiffDisplayMode.UNIFIED) }
    val parsed = remember(request.diffText) { Diff.parseUnified(request.diffText) }
    val hunks = parsed.hunks
    var currentHunkIdx by remember(request.diffText) { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = scheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = scheme.onSurface)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(request.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(request.subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (request.relPath != null) {
                        TextButton(onClick = { onOpenFile(request.relPath) }) {
                            Text("Open", color = scheme.primary)
                        }
                    }
                }

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    DiffDisplayMode.entries.forEachIndexed { idx, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = DiffDisplayMode.entries.size)
                        ) {
                            Text(m.label)
                        }
                    }
                }

                if (hunks.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hunk ${currentHunkIdx + 1}/${hunks.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { if (currentHunkIdx > 0) currentHunkIdx-- },
                            enabled = currentHunkIdx > 0
                        ) {
                            Icon(TnIcons.ChevronUp, contentDescription = "Previous hunk")
                        }
                        IconButton(
                            onClick = { if (currentHunkIdx < hunks.lastIndex) currentHunkIdx++ },
                            enabled = currentHunkIdx < hunks.lastIndex
                        ) {
                            Icon(TnIcons.ChevronDown, contentDescription = "Next hunk")
                        }
                    }
                }

                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

                if (hunks.isEmpty()) {
                    if (request.diffText.isNotBlank()) {
                        Text(
                            text = request.diffText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = MapleMonoFontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp)
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No text diff available", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                } else {
                    val activeLines = hunks.getOrNull(currentHunkIdx)?.lines ?: hunks.flatMap { it.lines }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        UnifiedOrSplitDiffBlock(
                            lines = activeLines,
                            displayMode = mode,
                            positiveContainer = ext.positiveContainer,
                            onPositiveContainer = ext.onPositiveContainer
                        )
                    }
                }
            }
        }
    }
}
