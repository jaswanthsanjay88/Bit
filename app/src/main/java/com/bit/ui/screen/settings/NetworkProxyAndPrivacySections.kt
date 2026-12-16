package com.bit.ui.screen.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppSettingsDataStore
import com.bit.data.ProxyPasswordStore
import com.bit.network.HttpClient
import com.bit.ui.components.AppleSegmentedPill
import com.bit.ui.components.TurboBiometricAuth
import com.bit.ui.icons.TnIcons
import com.bit.viewmodel.SettingsViewModel

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
internal fun LazyListScope.privacyAndSecuritySection(
    viewModel: SettingsViewModel,
    highlightedSettingId: String? = null,
    onOpenBackups: () -> Unit
) {
    item(key = "privacy_lock_card") {
        val context = LocalContext.current
        val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
        val timeoutMinutes by viewModel.appLockTimeoutMinutes.collectAsStateWithLifecycle()
        val allowScreenshots by viewModel.allowScreenshots.collectAsStateWithLifecycle()
        var showPrivacyPolicySheet by remember { mutableStateOf(false) }

        if (showPrivacyPolicySheet) {
            PrivacyPolicySheet(onDismiss = { showPrivacyPolicySheet = false })
        }

        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            SettingsSectionCard(
                header = "App lock",
                footer = "Require device fingerprint, face unlock, or screen PIN when reopening BIT after backgrounding.",
                modifier = Modifier.settingsHighlightPulse("privacy_lock", highlightedSettingId, 20f)
            ) {
                SwitchRow(
                    title = "Biometric & PIN lock",
                    icon = Icons.Rounded.Fingerprint,
                    tone = SettingsGroupTone.MEMORY_PURPLE,
                    subtitle = if (appLockEnabled) "Enabled" else "Off",
                    checked = appLockEnabled,
                    showDivider = appLockEnabled,
                    onCheckedChange = { want ->
                        if (want) {
                            TurboBiometricAuth.requireTurboApproval(
                                context = context,
                                title = "Enable App Lock",
                                subtitle = "Confirm your fingerprint or device screen lock",
                                onApproved = { viewModel.setAppLockEnabled(true) },
                                onDenied = { msg ->
                                    if (msg.isNotBlank()) {
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        } else {
                            TurboBiometricAuth.requireTurboApproval(
                                context = context,
                                title = "Disable App Lock",
                                subtitle = "Verify your identity before turning off App Lock",
                                onApproved = { viewModel.setAppLockEnabled(false) },
                                onDenied = {}
                            )
                        }
                    }
                )
                if (appLockEnabled) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Lock after leaving app",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val options = listOf(
                            0 to "Immediately",
                            1 to "1 min",
                            5 to "5 min",
                            15 to "15 min"
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            options.forEach { (mins, label) ->
                                FilterChip(
                                    selected = timeoutMinutes == mins,
                                    onClick = { viewModel.setAppLockTimeoutMinutes(mins) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            SettingsSectionCard(
                header = "Screen & storage security",
                footer = "Databases, API keys, proxy credentials, and local workspaces are excluded from cloud backups and encrypted on-device via Android Keystore.",
                modifier = Modifier.settingsHighlightPulse("privacy_screenshots", highlightedSettingId, 20f)
            ) {
                SwitchRow(
                    title = "Block screenshots & screen capture",
                    icon = Icons.Rounded.Shield,
                    tone = SettingsGroupTone.SYSTEM,
                    subtitle = "Hide previews in Android Recents and block capture",
                    checked = !allowScreenshots,
                    showDivider = true,
                    onCheckedChange = { block -> viewModel.setAllowScreenshots(!block) }
                )
                NavRow(
                    title = "Encrypted Backups & Migration",
                    icon = Icons.Rounded.Storage,
                    tone = SettingsGroupTone.SYSTEM,
                    trailingValue = "AES-256",
                    showDivider = false,
                    onClick = onOpenBackups
                )
            }

            SettingsSectionCard(
                header = "Legal",
                modifier = Modifier.settingsHighlightPulse("privacy_policy", highlightedSettingId, 20f)
            ) {
                NavRow(
                    title = "Privacy Policy",
                    icon = Icons.Rounded.Description,
                    tone = SettingsGroupTone.SYSTEM,
                    subtitle = "On-device storage, zero telemetry & data handling",
                    showDivider = false,
                    onClick = { showPrivacyPolicySheet = true }
                )
            }
        }
    }
}

internal fun LazyListScope.networkProxySection(
    viewModel: SettingsViewModel,
    highlightedSettingId: String? = null
) {
    item(key = "network_proxy_card") {
        val context = LocalContext.current
        val saved by viewModel.networkProxySettings.collectAsStateWithLifecycle()
        val initialPassword = remember(context) { ProxyPasswordStore.getPassword(context) }

        var enabled by remember(saved) { mutableStateOf(saved.enabled) }
        var proxyType by remember(saved) { mutableStateOf(saved.type) }
        var host by remember(saved) { mutableStateOf(saved.host) }
        var portText by remember(saved) { mutableStateOf(saved.port.toString()) }
        var username by remember(saved) { mutableStateOf(saved.username) }
        var password by remember(initialPassword) { mutableStateOf(initialPassword) }
        var showPassword by remember { mutableStateOf(false) }
        var bypassCsv by remember(saved) { mutableStateOf(saved.bypassCsv) }

        val parsedPort = portText.trim().toIntOrNull()
        val isPortValid = parsedPort != null && parsedPort in 1..65535
        val isHostValid = !enabled || host.isNotBlank()

        SettingsSectionCard(
            header = "Global proxy",
            footer = "Routes BIT API, gateway, WebDAV, MCP, and skill downloads through your custom HTTP or SOCKS5 proxy. Credentials are Keystore-encrypted on device.",
            modifier = Modifier.settingsHighlightPulse("network_proxy", highlightedSettingId, 20f)
        ) {
            SwitchRow(
                title = "Use custom proxy",
                icon = Icons.Rounded.Public,
                tone = SettingsGroupTone.AGENT_TOOLS,
                subtitle = if (enabled && host.isNotBlank() && isPortValid) {
                    "${proxyType.name} · ${host.trim()}:$parsedPort"
                } else {
                    "System network / direct"
                },
                checked = enabled,
                showDivider = enabled,
                onCheckedChange = { next ->
                    enabled = next
                    if (!next) {
                        val updated = saved.copy(enabled = false)
                        viewModel.saveNetworkProxy(updated, password)
                    }
                }
            )
            if (enabled) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppleSegmentedPill(
                        options = listOf(
                            HttpClient.ProxyType.HTTP to "HTTP",
                            HttpClient.ProxyType.SOCKS to "SOCKS5"
                        ),
                        selected = proxyType,
                        onSelect = { proxyType = it }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text("Host") },
                            placeholder = { Text("127.0.0.1") },
                            isError = enabled && host.isBlank(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { next -> portText = next.filter { it.isDigit() }.take(5) },
                            label = { Text("Port") },
                            placeholder = { Text("8080") },
                            isError = !isPortValid,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username (optional)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password (optional)") },
                            singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Icon(
                                    imageVector = if (showPassword) TnIcons.EyeOff else TnIcons.Eye,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { showPassword = !showPassword }
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = bypassCsv,
                        onValueChange = { bypassCsv = it },
                        label = { Text("Bypass hosts / CIDRs") },
                        placeholder = { Text("localhost,127.0.0.1,10.0.0.0/8,192.168.0.0/16") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                enabled = false
                                host = ""
                                portText = "8080"
                                username = ""
                                password = ""
                                bypassCsv = "localhost,127.0.0.1,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16"
                                viewModel.clearNetworkProxy()
                                Toast.makeText(context, "Proxy cleared", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Reset")
                        }
                        Button(
                            onClick = {
                                val next = AppSettingsDataStore.NetworkProxySettings(
                                    enabled = enabled,
                                    type = proxyType,
                                    host = host.trim(),
                                    port = (parsedPort ?: 8080).coerceIn(1, 65535),
                                    username = username.trim(),
                                    bypassCsv = bypassCsv.trim()
                                )
                                viewModel.saveNetworkProxy(next, password)
                                Toast.makeText(context, "Proxy saved", Toast.LENGTH_SHORT).show()
                            },
                            enabled = isHostValid && isPortValid,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apply")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivacyPolicySheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = "BIT Privacy Policy",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Local-first & zero analytics",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            PolicyBlock(
                title = "1. Local Data & Vault Storage",
                body = "Chats, memory files, RAG indexes, local workspaces, and usage statistics stay in app-private storage on your device. Local GGUF models, speech synthesis, and speech recognition run offline without remote calls."
            )
            PolicyBlock(
                title = "2. No Telemetry or Analytics",
                body = "BIT contains no analytics SDKs, ad trackers, or telemetry uploaders. Crash logs remain locally on-device unless you explicitly export them."
            )
            PolicyBlock(
                title = "3. Keys, Tokens & Credentials",
                body = "API keys, GitHub OAuth credentials, Hugging Face tokens, and proxy passwords are stored with Android Keystore AES-256 encryption and excluded from Android cloud backups and unencrypted transfers."
            )
            PolicyBlock(
                title = "4. Network Requests & Proxy",
                body = "Requests leave your device only when you choose a cloud AI provider, connect an MCP server, enable web search/browser tools, or configure WebDAV sync. Optional HTTP and SOCKS5 proxy settings route traffic directly through your endpoint."
            )
            PolicyBlock(
                title = "5. Math & Sandboxed Execution",
                body = "Mathematical typesetting renders completely offline with bundled KaTeX assets inside an isolated WebView with network access, file access, storage, and popups disabled. Workspace shell commands execute inside your on-device PRoot container under your configured approval policy."
            )
            PolicyBlock(
                title = "6. User Controls",
                body = "Encrypted backups use AES-256-GCM with password-derived keys. You can enable biometric App Lock, block screenshots/screen recording, switch to Offline mode, or permanently erase all local data at any time from Settings."
            )

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PolicyBlock(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
