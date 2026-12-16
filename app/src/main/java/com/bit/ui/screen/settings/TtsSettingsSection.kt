package com.bit.ui.screen.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bit.data.AppSettingsDataStore
import com.bit.service.ModelDownloadService
import com.bit.stt.CactusSttEngine
import com.bit.tts.TTSSettings
import com.bit.ui.components.AppleSegmentedPill
import com.bit.ui.theme.LocalBitHaptics
import com.bit.viewmodel.SettingsViewModel
import java.util.Locale
import kotlin.math.roundToInt

internal val SUPPORTED_LANGUAGES = listOf("en" to "EN")
internal val DEFAULT_VOICES = (0..9).map { it.toString() }

data class TtsModelInfo(
    val id: String,
    val name: String,
    val description: String,
    val size: String,
    val url: String
)

internal val availableTtsModels = listOf(
    TtsModelInfo(
        id = "vits-piper-en_US-amy-low",
        name = "Piper US Amy",
        description = "Low-latency English female voice",
        size = "35 MB",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-amy-low.tar.bz2"
    ),
    TtsModelInfo(
        id = "kokoro-en-v0_19",
        name = "Kokoro TTS (English)",
        description = "Natural multi-voice neural synthesis · 11 voices",
        size = "86 MB",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-en-v0_19.tar.bz2"
    )
)

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.ttsSettingsSection(
    installedTtsModelId: String?,
    installedTtsModelIds: List<String>,
    ttsDownloadStates: Map<String, ModelDownloadService.DownloadState>,
    ttsModelLoaded: Boolean,
    loadTTSOnStart: Boolean,
    ttsSettings: TTSSettings,
    voices: List<String>,
    viewModel: SettingsViewModel
) {
    item(key = "voice_tts_models") {
        val haptics = LocalBitHaptics.current
        SettingsSectionCard(
            header = "Text-to-speech",
            footer = "On-device neural voice synthesis runs locally with zero audio uploaded."
        ) {
            availableTtsModels.forEachIndexed { index, ttsModel ->
                val isDownloaded = installedTtsModelIds.contains(ttsModel.id)
                val isActive = installedTtsModelId == ttsModel.id
                val downloadState = ttsDownloadStates[ttsModel.id]
                val statusLabel = when {
                    isActive && ttsModelLoaded -> "Active"
                    isActive -> "Ready"
                    else -> "Installed"
                }

                AppleModelDownloadRow(
                    title = ttsModel.name,
                    subtitle = "${ttsModel.description} · ${ttsModel.size}",
                    icon = Icons.Rounded.RecordVoiceOver,
                    downloadState = downloadState,
                    onDownload = { viewModel.downloadTtsModel(ttsModel.id, ttsModel.name, ttsModel.url) },
                    statusLabel = statusLabel,
                    isInstalled = isDownloaded,
                    onActivate = if (isDownloaded && !isActive) {
                        {
                            haptics.selection()
                            viewModel.selectTtsModel(ttsModel.id)
                        }
                    } else null,
                    showDivider = index < availableTtsModels.lastIndex
                )
            }
        }
    }

    item(key = "voice_tts_playback") {
        val scheme = MaterialTheme.colorScheme
        SettingsSectionCard(
            header = "Playback",
            footer = "Speed applies to both Live Mode and read-aloud responses."
        ) {
            SwitchRow(
                title = "Load voice engine at startup",
                icon = Icons.Rounded.Bolt,
                tone = SettingsGroupTone.VOICE_CORAL,
                checked = loadTTSOnStart,
                showDivider = true,
                onCheckedChange = { viewModel.setLoadTTSOnStart(it) }
            )
            SwitchRow(
                title = "Auto-read replies",
                subtitle = "Speak assistant responses aloud when finished",
                icon = Icons.Rounded.GraphicEq,
                tone = SettingsGroupTone.VOICE_CORAL,
                checked = ttsSettings.autoSpeak,
                showDivider = true,
                onCheckedChange = { viewModel.updateAutoSpeak(it) }
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AppleDiscreteSliderRow(
                    title = "Playback speed",
                    value = ttsSettings.speed.coerceIn(0.5f, 2.0f),
                    valueRange = 0.5f..2.0f,
                    stepSize = 0.05f,
                    valueLabel = "${String.format(Locale.US, "%.2f", ttsSettings.speed)}x",
                    spokenUnit = "times normal speed",
                    onValueChange = { viewModel.updateSpeed((it * 20).roundToInt() / 20f) },
                    formatNumericInput = { String.format(Locale.US, "%.2f", it) },
                    parseNumericInput = { it.toFloatOrNull() }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "0.5x",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                    Text(
                        text = "1.0x",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                    Text(
                        text = "2.0x",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }

    if (voices.isNotEmpty()) {
        item(key = "voice_tts_speakers") {
            val scheme = MaterialTheme.colorScheme
            val haptics = LocalBitHaptics.current
            val voiceInfos = voices.map { getVoiceInfo(installedTtsModelId, it) }
            val femaleVoices = voiceInfos.filter { it.gender == "Female" }
            val maleVoices = voiceInfos.filter { it.gender == "Male" }

            SettingsSectionCard(
                header = "Speaker voice",
                footer = if (!ttsModelLoaded) {
                    "Your selection is saved and takes effect as soon as the voice engine loads."
                } else null
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (femaleVoices.isNotEmpty()) {
                        VoiceGroupRow(
                            label = "Female",
                            voices = femaleVoices,
                            selectedId = ttsSettings.voice,
                            onSelect = { id ->
                                haptics.selection()
                                viewModel.updateVoice(id)
                            }
                        )
                    }
                    if (femaleVoices.isNotEmpty() && maleVoices.isNotEmpty()) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.30f)
                        )
                    }
                    if (maleVoices.isNotEmpty()) {
                        VoiceGroupRow(
                            label = "Male",
                            voices = maleVoices,
                            selectedId = ttsSettings.voice,
                            onSelect = { id ->
                                haptics.selection()
                                viewModel.updateVoice(id)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceGroupRow(
    label: String,
    voices: List<VoiceInfo>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
            fontWeight = FontWeight.Medium
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            voices.forEach { voiceInfo ->
                AppleVoicePill(
                    voiceInfo = voiceInfo,
                    isSelected = voiceInfo.id == selectedId,
                    onClick = { onSelect(voiceInfo.id) }
                )
            }
        }
    }
}

@Composable
private fun AppleVoicePill(
    voiceInfo: VoiceInfo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(100)
    Surface(
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (isSelected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        border = if (isSelected) {
            BorderStroke(0.5.dp, scheme.primary.copy(alpha = 0.45f))
        } else {
            BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.28f))
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = "${voiceInfo.name} · ${voiceInfo.region}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.sttSettingsSection(
    hasSttModel: Boolean,
    sttThreads: Int,
    sttLanguage: String,
    sttEngineMode: AppSettingsDataStore.SttEngineMode,
    sttKeywords: String,
    sttDownloadStates: Map<String, ModelDownloadService.DownloadState>,
    viewModel: SettingsViewModel
) {
    item(key = "voice_stt_section") {
        val scheme = MaterialTheme.colorScheme
        val haptics = LocalBitHaptics.current
        val downloadState = sttDownloadStates[CactusSttEngine.MODEL_ID]

        SettingsSectionCard(
            header = "Speech-to-text",
            footer = "Choose between the downloaded Cactus Whistle on-device model (clear offline transcription) or your device's default speech service."
        ) {
            // 1. Speech input engine selector (Cactus Whistle vs System default)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsTile(
                        icon = Icons.Rounded.Mic,
                        tone = SettingsGroupTone.VOICE_CORAL
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Microphone engine",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurface
                        )
                        Text(
                            text = sttEngineMode.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                        )
                    }
                }
                AppleSegmentedPill(
                    options = listOf(
                        AppSettingsDataStore.SttEngineMode.CACTUS_WHISTLE to "Cactus Whistle",
                        AppSettingsDataStore.SttEngineMode.SYSTEM_DEFAULT to "Default STT"
                    ),
                    selected = sttEngineMode,
                    onSelect = { mode ->
                        haptics.selection()
                        viewModel.setSttEngineMode(mode)
                    }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )

            // 2. Cactus Whistle model download / ready / delete
            AppleModelDownloadRow(
                title = CactusSttEngine.MODEL_DISPLAY_NAME,
                subtitle = "On-device multilingual speech model · ~16.9 MB · 7 languages",
                icon = Icons.Rounded.Bolt,
                downloadState = downloadState,
                onDownload = { viewModel.downloadSttModel() },
                statusLabel = "Ready",
                isInstalled = hasSttModel,
                onDelete = if (hasSttModel) {
                    { viewModel.deleteSttModel() }
                } else null,
                showDivider = true
            )

            // 3. Whistle recognition language selector (Auto + 7 languages)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsTile(
                        icon = Icons.Rounded.Translate,
                        tone = SettingsGroupTone.VOICE_CORAL
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Whistle language",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "Auto-detect or lock to one of Whistle's 7 languages",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val normalizedLang = CactusSttEngine.normalizeLanguage(sttLanguage)
                    CactusSttEngine.SUPPORTED_LANGUAGES.forEach { (code, label) ->
                        val selected = normalizedLang == code
                        val pillShape = RoundedCornerShape(100)
                        Surface(
                            modifier = Modifier
                                .clip(pillShape)
                                .clickable {
                                    haptics.selection()
                                    viewModel.setSttLanguage(code)
                                },
                            shape = pillShape,
                            color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
                            border = BorderStroke(
                                0.5.dp,
                                if (selected) scheme.primary.copy(alpha = 0.45f)
                                else scheme.outlineVariant.copy(alpha = 0.28f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = scheme.onPrimaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) scheme.onPrimaryContainer else scheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )

            // 4. CPU Threads selector (1..4)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SettingsTile(
                    icon = Icons.Rounded.GraphicEq,
                    tone = SettingsGroupTone.SYSTEM
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CPU threads",
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface
                    )
                    Text(
                        text = "More cores transcribe faster",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.78f)
                    )
                }
                AppleSegmentedPill(
                    options = listOf(1 to "1", 2 to "2", 3 to "3", 4 to "4"),
                    selected = sttThreads.coerceIn(1, 4),
                    onSelect = { viewModel.setSttThreads(it) }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = scheme.outlineVariant.copy(alpha = 0.30f)
            )

            // 5. Keyword biasing for Whistle
            var keywordsDraft by remember(sttKeywords) { mutableStateOf(sttKeywords) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Keyword biasing",
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurface
                )
                OutlinedTextField(
                    value = keywordsDraft,
                    onValueChange = { next ->
                        keywordsDraft = next.take(240)
                        viewModel.setSttKeywords(next)
                    },
                    placeholder = { Text("Optional names or technical terms, comma-separated") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// ── Voice Helpers ──

data class VoiceInfo(
    val id: String,
    val name: String,
    val gender: String,
    val region: String
)

private fun getVoiceInfo(modelId: String?, voiceId: String): VoiceInfo {
    return when (modelId?.lowercase()) {
        "kokoro-en-v0_19", "kokoro", "kokoro-tts" -> {
            when (voiceId) {
                "0" -> VoiceInfo(voiceId, "Heart", "Female", "US")
                "1" -> VoiceInfo(voiceId, "Bella", "Female", "US")
                "2" -> VoiceInfo(voiceId, "Nicole", "Female", "US")
                "3" -> VoiceInfo(voiceId, "Aoede", "Female", "US")
                "4" -> VoiceInfo(voiceId, "Kore", "Female", "US")
                "5" -> VoiceInfo(voiceId, "Sarah", "Female", "US")
                "6" -> VoiceInfo(voiceId, "Nova", "Female", "US")
                "7" -> VoiceInfo(voiceId, "Sky", "Female", "US")
                "8" -> VoiceInfo(voiceId, "Adam", "Male", "US")
                "9" -> VoiceInfo(voiceId, "Michael", "Male", "US")
                "10" -> VoiceInfo(voiceId, "George", "Male", "UK")
                else -> {
                    val num = voiceId.toIntOrNull() ?: 0
                    if (num in 0..7) VoiceInfo(voiceId, "Female $voiceId", "Female", "US")
                    else VoiceInfo(voiceId, "Male $voiceId", "Male", "US")
                }
            }
        }
        "vits-ljs-tts" -> {
            if (voiceId == "0") VoiceInfo(voiceId, "LJSpeech", "Female", "US")
            else VoiceInfo(voiceId, "Speaker $voiceId", "Female", "US")
        }
        "vits-piper-en_us-amy-low", "vits-piper-en_US-amy-low" -> {
            if (voiceId == "0") VoiceInfo(voiceId, "Amy", "Female", "US")
            else VoiceInfo(voiceId, "Speaker $voiceId", "Female", "US")
        }
        else -> {
            val num = voiceId.toIntOrNull()
            if (num != null) {
                if (num % 2 == 0) VoiceInfo(voiceId, "Voice $voiceId", "Female", "US")
                else VoiceInfo(voiceId, "Voice $voiceId", "Male", "US")
            } else {
                VoiceInfo(voiceId, "Speaker $voiceId", "Female", "US")
            }
        }
    }
}
