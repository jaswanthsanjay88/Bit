package com.bit.ui.screen.settings

import android.speech.SpeechRecognizer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.data.LiveModeAccess
import com.bit.data.LiveModeSettings
import com.bit.data.AppSettingsDataStore
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.stt.CactusSttEngine
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Apple Settings inset-grouped UI for Live Mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyListScope.liveModeSettingsSection(
    viewModel: SettingsViewModel,
    installedModels: List<Model>,
    appMode: AppMode,
    onOpenVoiceSettings: () -> Unit
) {
    item(key = "live_mode_settings_root") {
        val context = LocalContext.current
        val haptics = LocalBitHaptics.current
        val scheme = MaterialTheme.colorScheme
        val live by viewModel.liveModeSettings.collectAsStateWithLifecycle()
        val sttEngineMode by viewModel.sttEngineMode.collectAsStateWithLifecycle()
        val hasCactus = remember(context) { CactusSttEngine.hasModelFiles(context) }
        val hasSystemRec = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
        var showModelPicker by rememberSaveable { mutableStateOf(false) }

        val selectableModels = remember(installedModels, appMode) {
            installedModels.filter { m ->
                m.providerType != ProviderType.TTS &&
                    m.providerType != ProviderType.STT &&
                    (appMode != AppMode.OFFLINE || m.providerType != ProviderType.API)
            }
        }
        val selectedModel = selectableModels.firstOrNull { it.id == live.modelId }
        val modelLabel = when {
            live.modelId.isNullOrBlank() -> "Chat model"
            selectedModel != null -> selectedModel.modelName
            else -> live.modelId!!
        }

        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            SettingsSectionCard(
                header = "Live Mode",
                footer = "Talk hands-free from the composer voice button. Spoken turns and replies are saved to your chat."
            ) {
                SwitchRow(
                    title = "Enable Live Mode",
                    subtitle = "Natural voice conversation without tapping send",
                    icon = Icons.Rounded.GraphicEq,
                    tone = SettingsGroupTone.VOICE_CORAL,
                    checked = live.enabled,
                    showDivider = false,
                    onCheckedChange = { on ->
                        viewModel.updateLiveModeSettings { it.copy(enabled = on) }
                    }
                )
            }

            SettingsSectionCard(
                header = "Model",
                footer = "Choose a fast model for spoken replies without interrupting the main chat agent."
            ) {
                NavRow(
                    title = "Voice conversation model",
                    icon = Icons.Rounded.AutoAwesome,
                    tone = SettingsGroupTone.MODELS_CHAT,
                    trailingValue = modelLabel,
                    showDivider = !live.modelId.isNullOrBlank(),
                    onClick = { showModelPicker = true }
                )
                if (!live.modelId.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable {
                                haptics.selection()
                                viewModel.updateLiveModeSettings { it.copy(modelId = null) }
                            }
                            .padding(start = 54.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Use the chat's model",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.primary
                        )
                    }
                }
            }

            SettingsSectionCard(
                header = "Capabilities",
                footer = "Live Mode never edits files or runs commands itself; it passes approved plans to the main agent."
            ) {
                val choices = listOf(
                    Triple(
                        LiveModeAccess.TALK,
                        "Talk only",
                        "No tools. Fastest replies from conversation context."
                    ),
                    Triple(
                        LiveModeAccess.READ,
                        "Read only",
                        "Can read files and search to answer without changing anything."
                    ),
                    Triple(
                        LiveModeAccess.START_TASKS,
                        "Read and start tasks",
                        "Hands approved plans to the main agent to build."
                    )
                )
                choices.forEachIndexed { idx, (value, title, desc) ->
                    val selected = (live.access == value)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) scheme.primaryContainer.copy(alpha = 0.18f) else Color.Transparent)
                            .selectable(selected = selected) {
                                haptics.selection()
                                viewModel.updateLiveModeSettings { it.copy(access = value) }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = scheme.onSurface
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = scheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (idx < choices.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.30f)
                        )
                    }
                }
            }

            var silence by remember { mutableFloatStateOf(live.silenceMs.toFloat()) }
            LaunchedEffect(live.silenceMs) { silence = live.silenceMs.toFloat() }
            val showSpeechRow = true

            SettingsSectionCard(
                header = "Timing and speech",
                footer = "Increase the pause duration if Live Mode replies before you finish speaking."
            ) {
                SwitchRow(
                    title = "Speak replies",
                    subtitle = "Read replies aloud and pause the mic until playback completes",
                    icon = Icons.Rounded.RecordVoiceOver,
                    tone = SettingsGroupTone.VOICE_CORAL,
                    checked = live.speakReplies,
                    showDivider = true,
                    onCheckedChange = { on ->
                        viewModel.updateLiveModeSettings { it.copy(speakReplies = on) }
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    val minSec = LiveModeSettings.MIN_SILENCE_MS / 1000f
                    val maxSec = LiveModeSettings.MAX_SILENCE_MS / 1000f
                    AppleDiscreteSliderRow(
                        title = "Pause before replying",
                        value = (silence / 1000f).coerceIn(minSec, maxSec),
                        valueRange = minSec..maxSec,
                        stepSize = 0.1f,
                        valueLabel = "${String.format(Locale.getDefault(), "%.1f", silence / 1000f)} s",
                        spokenUnit = "seconds",
                        onValueChange = { secs ->
                            silence = (secs * 1000f / 100f).roundToInt() * 100f
                        },
                        onValueFinished = {
                            viewModel.updateLiveModeSettings {
                                it.copy(
                                    silenceMs = silence.roundToInt().coerceIn(
                                        LiveModeSettings.MIN_SILENCE_MS,
                                        LiveModeSettings.MAX_SILENCE_MS
                                    )
                                )
                            }
                        },
                        formatNumericInput = { String.format(Locale.US, "%.1f", it) },
                        parseNumericInput = { it.toFloatOrNull() }
                    )
                }

                if (showSpeechRow) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                        thickness = 0.5.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.30f)
                    )
                    val engineLabel = when {
                        (appMode == AppMode.OFFLINE || sttEngineMode == AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE) && hasCactus ->
                            "Cactus Whistle"
                        appMode != AppMode.OFFLINE && sttEngineMode == AppSettingsDataStore.SttEngineMode.SYSTEM_DEFAULT && hasSystemRec ->
                            "Default STT"
                        hasCactus -> "Cactus Whistle"
                        else -> "Setup required"
                    }
                    NavRow(
                        title = "Voice & offline speech",
                        icon = Icons.Rounded.Mic,
                        tone = SettingsGroupTone.VOICE_CORAL,
                        trailingValue = engineLabel,
                        showDivider = false,
                        onClick = onOpenVoiceSettings
                    )
                }
            }
        }

        if (showModelPicker) {
            ModalBottomSheet(onDismissRequest = { showModelPicker = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Voice conversation model",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    SettingsSectionCard {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            item(key = "chat_default") {
                                val isSelected = live.modelId.isNullOrBlank()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.selection()
                                            viewModel.updateLiveModeSettings { it.copy(modelId = null) }
                                            showModelPicker = false
                                        }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Use the chat's model",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = scheme.onSurface
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = scheme.primary
                                        )
                                    }
                                }
                                if (selectableModels.isNotEmpty()) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        thickness = 0.5.dp,
                                        color = scheme.outlineVariant.copy(alpha = 0.30f)
                                    )
                                }
                            }
                            items(selectableModels, key = { it.id }) { m ->
                                val isSelected = live.modelId == m.id
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                haptics.selection()
                                                viewModel.updateLiveModeSettings { it.copy(modelId = m.id) }
                                                showModelPicker = false
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = m.modelName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = scheme.onSurface
                                            )
                                            Text(
                                                text = if (m.providerType == ProviderType.API) "Cloud API" else "Local GGUF",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Selected",
                                                tint = scheme.primary
                                            )
                                        }
                                    }
                                    if (selectableModels.lastOrNull()?.id != m.id) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.5.dp,
                                            color = scheme.outlineVariant.copy(alpha = 0.30f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
