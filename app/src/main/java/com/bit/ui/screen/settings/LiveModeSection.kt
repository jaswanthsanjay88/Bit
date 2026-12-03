package com.bit.ui.screen.settings

import android.speech.SpeechRecognizer
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.AppMode
import com.bit.data.LiveModeAccess
import com.bit.data.LiveModeSettings
import com.bit.models.enums.ProviderType
import com.bit.models.table_schema.Model
import com.bit.stt.SherpaSTTEngine
import com.bit.ui.screen.live.ExperimentalTag
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Settings screen for Live Mode, ported from AndroidHarness (`LiveModeSection`).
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
        val live by viewModel.liveModeSettings.collectAsStateWithLifecycle()
        val hasSherpa = remember(context) { SherpaSTTEngine.hasModelFiles(context) }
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

        val scheme = MaterialTheme.colorScheme
        val heroFill by animateColorAsState(
            if (live.enabled) scheme.primaryContainer else scheme.surfaceContainerHigh,
            label = "liveHeroFill"
        )
        val heroContent by animateColorAsState(
            if (live.enabled) scheme.onPrimaryContainer else scheme.onSurface,
            label = "liveHeroContent"
        )

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Hero Master Switch
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = heroFill,
                contentColor = heroContent,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.selection()
                        viewModel.updateLiveModeSettings { it.copy(enabled = !live.enabled) }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (live.enabled) scheme.primary else scheme.surfaceContainerHighest,
                        contentColor = if (live.enabled) scheme.onPrimary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.padding(11.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Live Mode",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            ExperimentalTag()
                        }
                        Text(
                            text = "Talk through ideas without tapping send. Replies are read aloud and the whole conversation is saved to the chat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = heroContent.copy(alpha = 0.8f)
                        )
                    }
                    Switch(
                        checked = live.enabled,
                        onCheckedChange = { on ->
                            haptics.selection()
                            viewModel.updateLiveModeSettings { it.copy(enabled = on) }
                        }
                    )
                }
            }

            Text(
                text = "Start Live Mode from the voice button on the message composer or from the + sheet while a task runs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )

            // Live Mode Model
            AppleSectionHeader("Live Mode model")
            AppleSettingsCard {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.selection()
                                showModelPicker = true
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Mode model",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = when {
                                    live.modelId.isNullOrBlank() -> "Use the chat's model"
                                    selectedModel != null -> selectedModel.modelName
                                    else -> live.modelId!!
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Choose model",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "A fast, light model keeps spoken replies quick. The main agent keeps its own model so a running task is not affected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!live.modelId.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = {
                                haptics.selection()
                                viewModel.updateLiveModeSettings { it.copy(modelId = null) }
                            }
                        ) {
                            Text("Use the chat's model")
                        }
                    }
                }
            }

            // What Live Mode can do (Access level)
            AppleSectionHeader("What Live Mode can do")
            AppleSettingsCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Live Mode never edits files or runs commands itself. To act, it hands the plan to the main agent with this chat's usual approvals.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val choices = listOf(
                        Triple(
                            LiveModeAccess.TALK,
                            "Talk only",
                            "No tools. Fastest replies, from the conversation alone."
                        ),
                        Triple(
                            LiveModeAccess.READ,
                            "Read only",
                            "Can read files and search to answer, never changes anything."
                        ),
                        Triple(
                            LiveModeAccess.START_TASKS,
                            "Read and start tasks",
                            "When you say go ahead, it sends the plan to the main agent to build. You can also send it with the button in Live Mode."
                        )
                    )
                    choices.forEachIndexed { idx, (value, title, desc) ->
                        val selected = (live.access == value)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected) {
                                    haptics.selection()
                                    viewModel.updateLiveModeSettings { it.copy(access = value) }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    haptics.selection()
                                    viewModel.updateLiveModeSettings { it.copy(access = value) }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < choices.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }
            }

            // Voice & silence timing
            AppleSectionHeader("Voice and timing")
            AppleSettingsCard {
                var silence by remember { mutableFloatStateOf(live.silenceMs.toFloat()) }
                LaunchedEffect(live.silenceMs) { silence = live.silenceMs.toFloat() }

                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.selection()
                                viewModel.updateLiveModeSettings { it.copy(speakReplies = !live.speakReplies) }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Speak replies",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Read each reply aloud using Sherpa or system TTS. The microphone waits until playback finishes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = live.speakReplies,
                            onCheckedChange = { on ->
                                haptics.selection()
                                viewModel.updateLiveModeSettings { it.copy(speakReplies = on) }
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Pause before replying",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${String.format(Locale.getDefault(), "%.1f", silence / 1000f)} s",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = silence,
                            onValueChange = { silence = (it / 100f).roundToInt() * 100f },
                            valueRange = LiveModeSettings.MIN_SILENCE_MS.toFloat()..LiveModeSettings.MAX_SILENCE_MS.toFloat(),
                            onValueChangeFinished = {
                                viewModel.updateLiveModeSettings { it.copy(silenceMs = silence.roundToInt()) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Pause before replying" }
                        )
                        Text(
                            text = "How long you can stop talking before Live Mode answers. Raise it if it cuts you off mid-thought.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (appMode == AppMode.OFFLINE || hasSherpa) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    haptics.selection()
                                    onOpenVoiceSettings()
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Voice & offline speech settings",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                val engineLabel = when {
                                    appMode != AppMode.OFFLINE && hasSystemRec -> "System speech recognizer (+ AEC)"
                                    hasSherpa -> "Sherpa ONNX Whisper (offline + AEC)"
                                    else -> "Download Whisper STT for offline voice"
                                }
                                Text(
                                    text = "Speech to text: $engineLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (showModelPicker) {
            ModalBottomSheet(onDismissRequest = { showModelPicker = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Choose Live Mode model",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item(key = "chat_default") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.updateLiveModeSettings { it.copy(modelId = null) }
                                        showModelPicker = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Use the chat's model", style = MaterialTheme.typography.bodyLarge)
                                if (live.modelId.isNullOrBlank()) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        items(selectableModels, key = { it.id }) { m ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.updateLiveModeSettings { it.copy(modelId = m.id) }
                                        showModelPicker = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.modelName, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        text = if (m.providerType == ProviderType.API) "API model" else "Local GGUF",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (live.modelId == m.id) {
                                    Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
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
