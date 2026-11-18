package com.bit.github.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.github.GitHubApiClient
import com.bit.github.GitHubAuthManager
import com.bit.github.GitHubRepositoryItem
import com.bit.ui.icons.TnIcons
import com.bit.workspace.ProjectPaths
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/**
 * GitHub Repository Picker Bottom Sheet.
 * Features:
 * - Search filtering
 * - Private repository lock indicators
 * - Formatted last updated timestamp
 * - Pagination ("Load more repositories")
 * - Branch selector dropdown
 * - Editable folder name with live collision validation
 * - "Missing a repository? Configure access" banner
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubRepoPickerSheet(
    existingFolderNames: List<String>,
    authManager: GitHubAuthManager = GitHubAuthManager.getInstance(LocalContext.current),
    apiClient: GitHubApiClient = authManager.apiClient,
    onDismiss: () -> Unit,
    onCloneConfirmed: (repo: GitHubRepositoryItem, branch: String, folderName: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var searchQuery by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<GitHubRepositoryItem>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Configuration sub-dialog for selected repository
    var selectedRepo by remember { mutableStateOf<GitHubRepositoryItem?>(null) }
    var branches by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedBranch by remember { mutableStateOf("main") }
    var destinationFolderName by remember { mutableStateOf("") }
    var isLoadingBranches by remember { mutableStateOf(false) }

    fun loadPage(targetPage: Int) {
        if (isLoading) return
        isLoading = true
        errorMessage = null
        scope.launch {
            try {
                val token = authManager.getValidAccessToken()
                val fetched = apiClient.listUserRepositories(token, page = targetPage, perPage = 30)
                repos = if (targetPage == 1) fetched else (repos + fetched).distinctBy { it.id }
                page = targetPage
                hasMore = fetched.size >= 30
            } catch (e: Exception) {
                errorMessage = e.message ?: "Failed to load repositories"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadPage(1)
    }

    val filteredRepos = remember(repos, searchQuery) {
        if (searchQuery.isBlank()) repos
        else repos.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                    it.fullName.contains(searchQuery, ignoreCase = true) ||
                    (it.description?.contains(searchQuery, ignoreCase = true) == true)
        }
    }

    val folderError = remember(destinationFolderName, existingFolderNames) {
        if (destinationFolderName.isNotBlank()) {
            ProjectPaths.validateFolderName(destinationFolderName, existingFolderNames)
        } else null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "GitHub Repositories",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Select a repository to clone into your workspace",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { loadPage(1) }, enabled = !isLoading) {
                    Icon(imageVector = TnIcons.Restore, contentDescription = "Refresh")
                }
            }

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = {
                    Icon(imageVector = TnIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                },
                placeholder = { Text("Search repositories…") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // "Missing a repository? Configure access" banner
            Surface(
                onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/installations"))
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = TnIcons.Bulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Missing a repository? Configure GitHub access",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Loading / Error states
            if (isLoading && repos.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                }
            } else if (errorMessage != null && repos.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errorMessage ?: "Failed to load",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(onClick = { loadPage(1) }) {
                            Text("Retry")
                        }
                    }
                }
            } else {
                // Repositories List
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredRepos, key = { it.id }) { repo ->
                        RepositoryRow(
                            repo = repo,
                            onClick = {
                                selectedRepo = repo
                                destinationFolderName = repo.name
                                selectedBranch = repo.defaultBranch
                                isLoadingBranches = true
                                scope.launch {
                                    try {
                                        val token = authManager.getValidAccessToken()
                                        val bList = apiClient.listBranches(token, repo.owner, repo.name)
                                        branches = bList
                                        if (bList.isNotEmpty() && !bList.contains(selectedBranch)) {
                                            selectedBranch = bList.first()
                                        }
                                    } catch (_: Exception) {
                                        branches = listOf(repo.defaultBranch)
                                    } finally {
                                        isLoadingBranches = false
                                    }
                                }
                            }
                        )
                    }

                    if (hasMore) {
                        item {
                            TextButton(
                                onClick = { loadPage(page + 1) },
                                enabled = !isLoading,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("Load more repositories")
                            }
                        }
                    }
                }
            }
        }
    }

    // Clone configuration dialog for selected repository
    selectedRepo?.let { repo ->
        AlertDialog(
            onDismissRequest = { selectedRepo = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = TnIcons.BrandGithub, contentDescription = null, modifier = Modifier.size(24.dp))
                    Text("Clone ${repo.name}", fontWeight = FontWeight.SemiBold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Repository: ${repo.fullName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Destination folder name input
                    OutlinedTextField(
                        value = destinationFolderName,
                        onValueChange = { destinationFolderName = it },
                        label = { Text("Destination folder name") },
                        isError = folderError != null,
                        supportingText = folderError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Branch selector
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Branch to checkout",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isLoadingBranches) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val displayBranches = (branches.take(4) + listOf(selectedBranch)).distinct()
                                displayBranches.forEach { br ->
                                    FilterChip(
                                        selected = selectedBranch == br,
                                        onClick = { selectedBranch = br },
                                        label = { Text(br, maxLines = 1) },
                                        leadingIcon = if (selectedBranch == br) {
                                            { Icon(TnIcons.Check, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                        } else null
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = destinationFolderName.trim()
                        if (folderError == null && trimmed.isNotBlank()) {
                            val r = selectedRepo!!
                            val b = selectedBranch
                            selectedRepo = null
                            onDismiss()
                            onCloneConfirmed(r, b, trimmed)
                        }
                    },
                    enabled = destinationFolderName.isNotBlank() && folderError == null
                ) {
                    Icon(imageVector = TnIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clone into Project")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedRepo = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RepositoryRow(
    repo: GitHubRepositoryItem,
    onClick: () -> Unit
) {
    val dateText = remember(repo.updatedAt) {
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        sdf.format(Date(repo.updatedAt))
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (repo.isPrivate) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (repo.isPrivate) TnIcons.Lock else TnIcons.BrandGithub,
                        contentDescription = null,
                        tint = if (repo.isPrivate) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = repo.fullName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (repo.isPrivate) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.padding(start = 2.dp)
                        ) {
                            Text(
                                text = "Private",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                if (!repo.description.isNullOrBlank()) {
                    Text(
                        text = repo.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = TnIcons.GitBranch,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = repo.defaultBranch,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "• Updated $dateText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Icon(
                imageVector = TnIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
