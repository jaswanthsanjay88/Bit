package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.LocalBitHaptics
import com.bit.ui.theme.extendedColors

/**
 * Apple Settings inset-grouped UI for Services & Models.
 */
fun LazyListScope.servicesAndModelsSection(
    hardwareTuningEnabled: Boolean,
    installedModels: List<Model>,
    tokenState: HfTokenState,
    testResult: HfTestResult?,
    onModelSelected: (Model) -> Unit,
    onEmbeddingSetup: () -> Unit,
    onModelEditor: () -> Unit,
    onNavigateToModelStore: () -> Unit = {},
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
    onTestConnection: () -> Unit
) {
    item(key = "services_models_card") {
        val scheme = MaterialTheme.colorScheme
        SettingsSectionCard(
            header = "Models",
            footer = "Tap a model to adjust sampling, context window, or prompt templates."
        ) {
            if (installedModels.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsTile(
                        icon = Icons.Rounded.AutoAwesome,
                        tone = SettingsGroupTone.MODELS_CHAT
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "No models installed",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "Download on-device GGUF or Whisper weights, or add a cloud provider.",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                    thickness = 0.5.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.30f)
                )
            } else {
                installedModels.forEach { model ->
                    val (iconVector, typeLabel, subtitleText) = modelRowPresentation(model)
                    NavRow(
                        title = model.modelName,
                        subtitle = subtitleText,
                        icon = iconVector,
                        tone = SettingsGroupTone.MODELS_CHAT,
                        trailingBadge = typeLabel,
                        trailingBadgeColors = scheme.surfaceContainerHigh to scheme.onSurfaceVariant,
                        showDivider = true,
                        onClick = { onModelSelected(model) }
                    )
                }
            }

            NavRow(
                title = "Browse Model Store",
                icon = Icons.Rounded.Download,
                tone = SettingsGroupTone.MODELS_CHAT,
                trailingValue = if (installedModels.isNotEmpty()) "${installedModels.size} installed" else null,
                showDivider = false,
                onClick = onNavigateToModelStore
            )
        }
    }

    item(key = "services_configuration_card") {
        SettingsSectionCard(
            header = "Configuration",
            footer = "Manage retrieval embeddings and raw model execution defaults."
        ) {
            NavRow(
                title = "RAG embeddings",
                subtitle = "Vector model for document and memory search",
                icon = Icons.Rounded.Storage,
                tone = SettingsGroupTone.MEMORY_PURPLE,
                showDivider = true,
                onClick = onEmbeddingSetup
            )
            NavRow(
                title = "Advanced model parameters",
                subtitle = "Temperature, top-k, context window, and threads",
                icon = Icons.Rounded.Tune,
                tone = SettingsGroupTone.SYSTEM,
                showDivider = false,
                onClick = onModelEditor
            )
        }
    }

    item(key = "services_huggingface_card") {
        AppleHuggingFaceSection(
            tokenState = tokenState,
            testResult = testResult,
            onSaveToken = onSaveToken,
            onClearToken = onClearToken,
            onTestConnection = onTestConnection
        )
    }
}

private fun modelRowPresentation(model: Model): Triple<androidx.compose.ui.graphics.vector.ImageVector, String, String> {
    return when (model.providerType) {
        ProviderType.GGUF -> Triple(TnIcons.Cpu, "GGUF", "On-device local weights")
        ProviderType.API -> Triple(TnIcons.World, "API", "Cloud inference endpoint")
        ProviderType.STT -> Triple(TnIcons.Microphone, "STT", "Speech-to-text recognizer")
        ProviderType.TTS -> Triple(TnIcons.Volume, "TTS", "Text-to-speech voice engine")
        ProviderType.DIFFUSION -> Triple(TnIcons.Photo, "Image", "Diffusion generation pipeline")
        ProviderType.VLM -> Triple(TnIcons.Eye, "Vision", "Multimodal vision model")
    }
}

@Composable
private fun AppleHuggingFaceSection(
    tokenState: HfTokenState,
    testResult: HfTestResult?,
    onSaveToken: (String) -> Unit,
    onClearToken: () -> Unit,
    onTestConnection: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    val haptics = LocalBitHaptics.current
    var tokenInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    val statusLabel = when (tokenState) {
        HfTokenState.SET -> "Connected"
        HfTokenState.NOT_SET -> "Not set"
        HfTokenState.SAVING -> "Saving…"
    }
    val statusColors = when (tokenState) {
        HfTokenState.SET -> ext.positiveContainer to ext.onPositiveContainer
        HfTokenState.NOT_SET -> scheme.surfaceContainerHigh to scheme.onSurfaceVariant
        HfTokenState.SAVING -> scheme.secondaryContainer to scheme.onSecondaryContainer
    }

    SettingsSectionCard(
        header = "HuggingFace Hub",
        footer = "Optional access token for downloading gated weights such as Llama, Gemma, and Mistral."
    ) {
        StatusRow(
            title = "Access token",
            statusLabel = statusLabel,
            icon = Icons.Rounded.Key,
            tone = SettingsGroupTone.SYSTEM,
            statusColors = statusColors,
            showDivider = true
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .padding(start = 54.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (tokenInput.isEmpty()) {
                    Text(
                        text = if (tokenState == HfTokenState.SET) "Replace token (hf_...)" else "Paste token (hf_...)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = scheme.onSurface
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation()
                )
            }
            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                Icon(
                    imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (passwordVisible) "Hide token" else "Show token",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        val canSave = tokenInput.isNotBlank() && tokenState != HfTokenState.SAVING
        val showSecondaryActions = tokenState == HfTokenState.SET

        HorizontalDivider(
            modifier = Modifier.padding(start = 54.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = scheme.outlineVariant.copy(alpha = 0.30f)
        )

        AppleInsetActionRow(
            label = "Save token",
            color = if (canSave) scheme.primary else scheme.onSurface.copy(alpha = 0.38f),
            enabled = canSave,
            showDivider = showSecondaryActions || testResult != null,
            onClick = {
                haptics.pop()
                onSaveToken(tokenInput)
                tokenInput = ""
            }
        )

        if (showSecondaryActions) {
            AppleInsetActionRow(
                label = "Test connection",
                color = scheme.primary,
                enabled = true,
                showDivider = true,
                onClick = {
                    haptics.selection()
                    onTestConnection()
                }
            )
            AppleInsetActionRow(
                label = "Remove token",
                color = scheme.error,
                enabled = true,
                showDivider = testResult != null,
                onClick = {
                    haptics.reject()
                    onClearToken()
                }
            )
        }

        AnimatedVisibility(visible = testResult != null) {
            testResult?.let { res ->
                val message = when (res) {
                    is HfTestResult.Success -> "Verified as @${res.username}"
                    is HfTestResult.Failed -> "Verification failed: ${res.error}"
                    is HfTestResult.Testing -> "Verifying connection…"
                }
                val toneColor = when (res) {
                    is HfTestResult.Success -> ext.positive
                    is HfTestResult.Failed -> scheme.error
                    is HfTestResult.Testing -> scheme.onSurfaceVariant
                }
                Surface(
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = toneColor,
                        modifier = Modifier.padding(start = 54.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleInsetActionRow(
    label: String,
    color: Color,
    enabled: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .then(
                    if (enabled) Modifier.clickable(onClick = onClick) else Modifier
                )
                .padding(start = 54.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = color
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )
        }
    }
}
