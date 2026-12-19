package com.bit.github.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.bit.github.GitHubAuthManager
import com.bit.ui.icons.TnIcons

/**
 * Connect GitHub Screen & Integration Panel.
 * Supports GitHub App OAuth Device Authorization Grant, user code display,
 * automatic onResume polling, manual refresh, and encrypted Keystore management.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectGitHubScreen(
    authManager: GitHubAuthManager = GitHubAuthManager.getInstance(LocalContext.current),
    onNavigateBack: () -> Unit = {},
    onConnected: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by authManager.state.collectAsStateWithLifecycle()

    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showPatSheet by remember { mutableStateOf(false) }
    var patInput by remember { mutableStateOf("") }
    var allowWorkflow by remember { mutableStateOf(false) }
    val hasClientId = remember(authManager) { authManager.isOAuthConfigured }

    // Auto-detect completion when app returns to foreground
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                authManager.checkDeviceFlowOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.isConnected) {
        if (state.isConnected && state.deviceCode != null) {
            onConnected()
        }
    }

    fun openBrowser(url: String) {
        try {
            val customTabsIntent = CustomTabsIntent.Builder().build()
            customTabsIntent.launchUrl(context, Uri.parse(url))
        } catch (_: Exception) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "Could not open browser: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun copyToClipboard(text: String, label: String = "GitHub Code") {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Copied $text to clipboard", Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        topBar = {
            com.bit.ui.components.BitHeaderRow(
                title = "GitHub Integration",
                onBack = onNavigateBack,
                backIcon = TnIcons.ArrowLeft,
                backgroundColor = MaterialTheme.colorScheme.surface
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Spacer(modifier = Modifier.height(4.dp))

            if (!state.isConnected) {
                // ── DISCONNECTED STATE ──
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TnIcons.BrandGithub,
                                    contentDescription = "GitHub",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Text(
                            text = "Connect GitHub",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "Connect your account to clone private repositories and manage commits directly within your sandboxed Linux workspace.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        // If Device Code is active
                        if (state.deviceCode != null) {
                            val code = state.deviceCode!!
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = ButtonDefaults.outlinedButtonBorder(true),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Your One-Time Code",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = code.userCode,
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                letterSpacing = 2.sp
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        IconButton(
                                            onClick = { copyToClipboard(code.userCode) },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = TnIcons.Copy,
                                                contentDescription = "Copy Code",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Enter this code on GitHub to authorize BIT.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // "Continue to GitHub" button
                            Button(
                                onClick = {
                                    copyToClipboard(code.userCode)
                                    openBrowser(code.verificationUri)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(imageVector = TnIcons.BrandGithub, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Continue to GitHub")
                            }

                            // "Refresh connection" text button
                            TextButton(
                                onClick = { authManager.checkDeviceFlowOnResume() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(imageVector = TnIcons.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Refresh connection")
                            }

                            // Cancel button
                            TextButton(
                                onClick = { authManager.cancelSignIn() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Cancel")
                            }
                        } else {
                            // Device code not yet requested
                            Button(
                                onClick = { authManager.startDeviceFlow(workflow = allowWorkflow) },
                                enabled = !state.isBusy && hasClientId,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(imageVector = TnIcons.BrandGithub, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Continue to GitHub")
                            }

                            if (hasClientId) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = allowWorkflow,
                                        onCheckedChange = { allowWorkflow = it },
                                        enabled = !state.isBusy
                                    )
                                    Text(
                                        text = "Allow editing GitHub Actions workflows",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Text(
                                    text = "GitHub sign-in is unavailable in this build. You can use a Personal Access Token.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Progress Indicator
                        if (state.isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        // Status message or error
                        if (state.message != null && state.error == null) {
                            Text(
                                text = state.message!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (state.error != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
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
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = state.error!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }

                        // PAT option: primary when OAuth Client ID is unavailable, secondary otherwise
                        if (state.deviceCode == null) {
                            if (!hasClientId) {
                                Button(
                                    onClick = { showPatSheet = true },
                                    enabled = !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Use a Personal Access Token")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { showPatSheet = true },
                                    enabled = !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Or connect with Personal Access Token")
                                }
                            }
                        } else {
                            TextButton(
                                onClick = { showPatSheet = true },
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Text("Or connect with Personal Access Token", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            } else {
                // ── CONNECTED STATE ──
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // User Avatar
                        if (!state.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = state.avatarUrl,
                                contentDescription = state.login,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = state.login?.take(1)?.uppercase() ?: "G",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "@${state.login.orEmpty()}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = "Connected & Secured in Keystore",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        val savedCred = remember(state.isConnected, state.message) { authManager.loadCredential() }
                        val isAppUserToken = savedCred?.token?.startsWith("ghu_") == true
                        val manageUrl = if (isAppUserToken) {
                            "https://github.com/settings/installations"
                        } else if (!savedCred?.clientId.isNullOrBlank() && savedCred?.oauth == true) {
                            "https://github.com/settings/connections/applications/${savedCred.clientId}"
                        } else {
                            "https://github.com/settings/tokens"
                        }

                        // "Manage repository access" button
                        OutlinedButton(
                            onClick = { openBrowser(manageUrl) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(imageVector = TnIcons.Wrench, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isAppUserToken) "Manage repository access" else "Manage GitHub access")
                        }

                        if (isAppUserToken) {
                            Text(
                                text = "GitHub App sign-in can push, pull, and create repositories when Repository creation is Read and write and you have approved it. If creating a repo fails after you add that permission, disconnect and sign in again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = { showPatSheet = true },
                                enabled = !state.isBusy,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Use Personal Access Token instead")
                            }
                        }

                        // "Refresh connection" button
                        Button(
                            onClick = { authManager.refreshConnection() },
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(imageVector = TnIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Refresh connection")
                        }

                        // Disconnect button
                        OutlinedButton(
                            onClick = { showDisconnectDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(imageVector = TnIcons.Trash, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Disconnect")
                        }

                        if (state.isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        if (state.message != null) {
                            Text(
                                text = state.message!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    // Disconnect confirmation dialog
    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text("Disconnect GitHub?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text("This will remove your encrypted GitHub token from the Android Keystore. You will need to re-authenticate to clone private repositories or push changes.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDisconnectDialog = false
                        authManager.disconnect()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // PAT bottom sheet (fallback)
    if (showPatSheet) {
        AlertDialog(
            onDismissRequest = {
                showPatSheet = false
                patInput = ""
            },
            title = { Text("Personal Access Token", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "For fine-grained tokens, include the target repositories with Contents: read and write (and Workflows if editing CI files). Or use a classic token with repo scope.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { openBrowser("https://github.com/settings/tokens?type=beta") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Create a token on GitHub")
                    }
                    OutlinedTextField(
                        value = patInput,
                        onValueChange = { patInput = it },
                        label = { Text("Token (ghp_... or github_pat_...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val token = patInput.trim()
                        if (token.isNotEmpty()) {
                            showPatSheet = false
                            patInput = ""
                            authManager.connectWithPat(token)
                        }
                    },
                    enabled = patInput.isNotBlank()
                ) {
                    Text("Verify & connect")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showPatSheet = false
                        patInput = ""
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
