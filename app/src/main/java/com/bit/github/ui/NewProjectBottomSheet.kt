package com.bit.github.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.github.parseGitHubRepoUrl
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.BitColors
import com.bit.workspace.ProjectPaths

/**
 * New Project Sheet providing two primary options:
 * 1. "Start from scratch" (validated unique project folder creation)
 * 2. "GitHub repository…" (picker for connected repos or public URL clone)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewProjectBottomSheet(
    existingFolderNames: List<String>,
    isGitHubConnected: Boolean,
    connectedLogin: String?,
    onDismiss: () -> Unit,
    onCreateProject: (name: String) -> Unit,
    onOpenConnectGitHub: () -> Unit,
    onOpenRepoPicker: () -> Unit,
    onCloneUrl: (url: String, folderName: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showScratchDialog by remember { mutableStateOf(false) }
    var scratchName by remember { mutableStateOf("") }
    var showPublicUrlSection by remember { mutableStateOf(!isGitHubConnected) }
    var publicUrlInput by remember { mutableStateOf("") }
    var publicFolderName by remember { mutableStateOf("") }
    var publicError by remember { mutableStateOf<String?>(null) }

    val scratchError = remember(scratchName, existingFolderNames) {
        if (scratchName.isNotBlank()) {
            ProjectPaths.validateFolderName(scratchName, existingFolderNames)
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
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "New Project",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Create an isolated workspace jail with its own agent chats & git snapshots",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Option 1: Start from scratch
            Surface(
                onClick = { showScratchDialog = true },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = TnIcons.FolderPlus,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Start from scratch",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Create a blank project folder and open a new agent chat bound to it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Option 2: GitHub repository…
            Surface(
                onClick = {
                    if (isGitHubConnected) {
                        onDismiss()
                        onOpenRepoPicker()
                    } else {
                        onDismiss()
                        onOpenConnectGitHub()
                    }
                },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = TnIcons.BrandGithub,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub repository…",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isGitHubConnected) {
                                "Clone from your repositories as @$connectedLogin"
                            } else {
                                "Connect GitHub or clone any public repository"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = TnIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Public repository URL paste section
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPublicUrlSection = !showPublicUrlSection },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = TnIcons.Globe,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Clone public repository by URL",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = if (showPublicUrlSection) TnIcons.ChevronUp else TnIcons.ChevronDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(visible = showPublicUrlSection) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Works without signing in. Paste owner/repo or https://github.com/owner/repo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedTextField(
                                value = publicUrlInput,
                                onValueChange = { input ->
                                    publicUrlInput = input
                                    publicError = null
                                    if (publicFolderName.isBlank() && input.isNotBlank()) {
                                        val candidate = input.trim().removeSuffix("/").removeSuffix(".git").substringAfterLast('/')
                                        if (candidate.isNotBlank() && !candidate.contains(":")) {
                                            publicFolderName = candidate
                                        }
                                    }
                                },
                                label = { Text("Repository URL or owner/repo") },
                                placeholder = { Text("e.g. facebook/react or https://github.com/torvalds/linux") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = publicFolderName,
                                onValueChange = {
                                    publicFolderName = it
                                    publicError = null
                                },
                                label = { Text("Destination folder name") },
                                isError = publicError != null,
                                supportingText = publicError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Button(
                                onClick = {
                                    try {
                                        val validatedUrl = parseGitHubRepoUrl(publicUrlInput)
                                        val targetName = publicFolderName.trim().ifBlank {
                                            validatedUrl.removeSuffix(".git").substringAfterLast('/')
                                        }
                                        val nameErr = ProjectPaths.validateFolderName(targetName, existingFolderNames)
                                        if (nameErr != null) {
                                            publicError = nameErr
                                            return@Button
                                        }
                                        onDismiss()
                                        onCloneUrl(validatedUrl, targetName)
                                    } catch (e: Exception) {
                                        publicError = e.message ?: "Invalid repository URL"
                                    }
                                },
                                enabled = publicUrlInput.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = TnIcons.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Clone Repository")
                            }
                        }
                    }
                }
            }
        }
    }

    // "Start from scratch" Name Dialog
    if (showScratchDialog) {
        AlertDialog(
            onDismissRequest = {
                showScratchDialog = false
                scratchName = ""
            },
            title = {
                Text(
                    text = "Start from scratch",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose a unique folder name for your new project inside your workspace.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = scratchName,
                        onValueChange = { scratchName = it },
                        label = { Text("Project folder name") },
                        placeholder = { Text("e.g. my-new-app") },
                        isError = scratchError != null,
                        supportingText = scratchError?.let {
                            { Text(it, color = MaterialTheme.colorScheme.error) }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = scratchName.trim()
                        if (scratchError == null && trimmed.isNotEmpty()) {
                            showScratchDialog = false
                            scratchName = ""
                            onDismiss()
                            onCreateProject(trimmed)
                        }
                    },
                    enabled = scratchName.isNotBlank() && scratchError == null
                ) {
                    Text("Create Project")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showScratchDialog = false
                        scratchName = ""
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
