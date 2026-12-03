package com.bit.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bit.data.RUMBLE_MAX_SPACING_MS
import com.bit.data.RUMBLE_MIN_SPACING_MS
import com.bit.data.RumbleCue
import com.bit.data.RumbleCueConfig
import com.bit.data.RumbleEngine
import com.bit.data.RumblePattern
import com.bit.data.RumbleStyle
import com.bit.data.rumbleComboName
import com.bit.ui.components.BitSwitch
import com.bit.ui.motion.LocalBitMotionPolicy
import com.bit.ui.theme.AppearancePrefs
import com.bit.ui.theme.BitTheme
import com.bit.ui.theme.ColorMode
import com.bit.ui.theme.DesignStyle
import com.bit.ui.theme.RumbleFlow
import com.bit.ui.theme.deviceHasVibrator
import com.bit.ui.theme.deviceSupportsFlowHaptics
import com.bit.ui.theme.deviceSupportsSystemHaptics
import com.bit.ui.theme.rememberBitRumbleFlowPreview
import com.bit.ui.theme.rememberBitRumblePreview
import com.bit.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun RumblePattern.label(): String = when (this) {
    RumblePattern.OFF -> "Off"
    RumblePattern.SOFT_TICK -> "Soft tick"
    RumblePattern.TICK -> "Tick"
    RumblePattern.CLICK -> "Click"
    RumblePattern.DOUBLE_CLICK -> "Double click"
    RumblePattern.TRIPLE_TICK -> "Triple tick"
    RumblePattern.THUD -> "Thud"
    RumblePattern.SWELL -> "Swell"
    RumblePattern.RISE -> "Rise"
}

private fun RumbleCue.label(): String = when (this) {
    RumbleCue.THINK -> "Thinking"
    RumbleCue.TOOL_START -> "Tool starts"
    RumbleCue.TOOL_DONE -> "Tool finished"
    RumbleCue.TOOL_FAILED -> "Tool failed"
    RumbleCue.WRITE -> "Writing reply"
    RumbleCue.ANSWER_DONE -> "Answer finished"
    RumbleCue.APPROVAL -> "Needs you"
}

private fun RumbleCue.description(): String = when (this) {
    RumbleCue.THINK -> "Model begins or resumes reasoning."
    RumbleCue.TOOL_START -> "A tool call starts in agent runs."
    RumbleCue.TOOL_DONE -> "A tool call finishes."
    RumbleCue.TOOL_FAILED -> "A tool call returns an error."
    RumbleCue.WRITE -> "Assistant response starts streaming."
    RumbleCue.ANSWER_DONE -> "Conversation turn completes."
    RumbleCue.APPROVAL -> "An approval or question waits for you."
}

/**
 * Apple Settings inset-grouped Haptics & Rumble page ported from AndroidHarness Rumble.
 */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.hapticsSettingsSection(
    viewModel: SettingsViewModel,
    highlightedSettingId: String? = null
) {
    item(key = "haptics_rumble_root") {
        val style by viewModel.rumbleStyle.collectAsStateWithLifecycle()
        HapticsSettingsContent(
            style = style,
            highlightedSettingId = highlightedSettingId,
            onToggleEnabled = viewModel::setRumbleEnabled,
            onToggleInChat = viewModel::setRumbleInChat,
            onToggleInCode = viewModel::setRumbleInCode,
            onToggleFlow = viewModel::setRumbleFlow,
            onStrengthCommit = viewModel::setRumbleStrength,
            onSmoothnessCommit = viewModel::setRumbleSmoothness,
            onSelectEngine = viewModel::setRumbleEngine,
            onChangeCue = viewModel::setRumbleCue,
            onShuffleCombo = { viewModel.shuffleRumbleCombo() },
            onSpacingCommit = viewModel::setRumbleSpacing,
            onToggleBatterySaver = viewModel::setRumbleSkipOnBatterySaver,
            onReset = viewModel::resetRumble
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HapticsSettingsContent(
    style: RumbleStyle,
    highlightedSettingId: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleInChat: (Boolean) -> Unit,
    onToggleInCode: (Boolean) -> Unit,
    onToggleFlow: (Boolean) -> Unit,
    onStrengthCommit: (Int) -> Unit,
    onSmoothnessCommit: (Int) -> Unit,
    onSelectEngine: (RumbleEngine) -> Unit,
    onChangeCue: (RumbleCue, RumbleCueConfig) -> Unit,
    onShuffleCombo: suspend () -> Int,
    onSpacingCommit: (Int) -> Unit,
    onToggleBatterySaver: (Boolean) -> Unit,
    onReset: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalBitMotionPolicy.current.reduceMotion
    val preview = rememberBitRumblePreview()
    val flowPreview = rememberBitRumbleFlowPreview()
    val hasMotor = remember(context) { deviceHasVibrator(context) }
    val systemHaptics = remember(context) { deviceSupportsSystemHaptics(context) }
    val flowSystem = remember(context) { deviceSupportsFlowHaptics(context) }

    var strength by remember(style.strength) { mutableFloatStateOf(style.strength.toFloat()) }
    var smoothness by remember(style.smoothness) { mutableFloatStateOf(style.smoothness.toFloat()) }
    var spacing by remember(style.spacingMs) { mutableFloatStateOf(style.spacingMs.toFloat()) }
    var tryingFlow by remember { mutableStateOf(false) }

    val advancedKeys = remember {
        setOf("haptics_strength", "haptics_engine", "haptics_events", "haptics_spacing", "haptics_battery")
    }
    var advancedExpanded by rememberSaveable { mutableStateOf(highlightedSettingId in advancedKeys) }
    LaunchedEffect(highlightedSettingId) {
        if (highlightedSettingId in advancedKeys) advancedExpanded = true
    }

    fun draftStyle() = style.copy(
        enabled = true,
        strength = strength.roundToInt(),
        smoothness = smoothness.roundToInt()
    )

    fun feelCue(cue: RumbleCue) {
        preview(draftStyle().config(cue), draftStyle())
    }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // 1. Master Toggle
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AppleSectionHeader("Tactile feedback")
            AppleSettingsCard {
                AppleSettingsSwitchRow(
                    title = "Haptic feedback",
                    description = if (hasMotor) {
                        "Feel a crisp pulse when responses think, run tools, or finish."
                    } else {
                        "This device does not expose a vibration motor."
                    },
                    icon = Icons.Rounded.Vibration,
                    checked = style.enabled && hasMotor,
                    enabled = hasMotor,
                    showDivider = false,
                    onCheckedChange = onToggleEnabled
                )
            }
        }

        if (!hasMotor || !style.enabled) return

        // 2. Where it rumbles
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AppleSectionHeader("Where it rumbles")
            AppleSettingsCard {
                AppleSettingsSwitchRow(
                    title = "Chat responses",
                    description = "Subtle cues when answers stream and complete.",
                    checked = style.inChat,
                    onCheckedChange = onToggleInChat
                )
                AppleSettingsSwitchRow(
                    title = "Agent tools",
                    description = "Pulses when tools, edits, and checks run.",
                    checked = style.inCode,
                    showDivider = false,
                    onCheckedChange = onToggleInCode
                )
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        feelCue(RumbleCue.TOOL_START)
                        delay(320)
                        feelCue(RumbleCue.ANSWER_DONE)
                    }
                },
                shape = CircleShape,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.Rounded.Vibration, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Feel it")
            }
        }

        // 3. Rumble while writing
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AppleSectionHeader("Streaming flow")
            AppleSettingsCard {
                AppleSettingsSwitchRow(
                    title = "Rumble while writing",
                    description = "Gentle breathing pulse while a chat reply streams.",
                    checked = style.flow && style.inChat,
                    enabled = style.inChat,
                    showDivider = false,
                    onCheckedChange = onToggleFlow
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (flowSystem && style.engine != RumbleEngine.CUSTOM) {
                        "Using your phone's tuned primitives."
                    } else {
                        "Using BIT's smooth shaped waveform."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = !tryingFlow,
                    onClick = {
                        scope.launch {
                            tryingFlow = true
                            try {
                                val s = draftStyle()
                                repeat(2) { delay(flowPreview(RumbleFlow.WRITING, s)) }
                            } finally {
                                tryingFlow = false
                            }
                        }
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Feel flow")
                }
            }
        }

        // 4. Advanced disclosure row + expandable grouped cards
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppleSettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 60.dp)
                        .clickable(role = Role.Button) { advancedExpanded = !advancedExpanded }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Advanced tuning",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface
                        )
                        Text(
                            text = "Strength, feel, engine, per-event cues & spacing (${rumbleComboName(style.combo)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (advancedExpanded) "Collapse" else "Expand",
                        tint = scheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = advancedExpanded,
                enter = if (reduceMotion) fadeIn() else fadeIn() + expandVertically(),
                exit = if (reduceMotion) fadeOut() else fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Strength & Feel
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Strength and feel")
                        AppleSettingsCard {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Strength", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                                    Text("${strength.roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                                }
                                com.bit.ui.components.BitSlider(
                                    value = strength,
                                    onValueChange = { strength = it },
                                    valueRange = 5f..100f,
                                    onValueChangeFinished = {
                                        onStrengthCommit(strength.roundToInt())
                                        feelCue(RumbleCue.TOOL_START)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { contentDescription = "Haptic strength" }
                                )
                                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                                Text("Feel", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                                com.bit.ui.components.BitSlider(
                                    value = smoothness,
                                    onValueChange = { smoothness = it },
                                    valueRange = 0f..100f,
                                    onValueChangeFinished = {
                                        onSmoothnessCommit(smoothness.roundToInt())
                                        feelCue(RumbleCue.TOOL_START)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { contentDescription = "Haptic feel" }
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Crisp", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                    Text("Smooth", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    // Engine
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Haptic engine")
                        AppleSettingsCard {
                            Column(Modifier.selectableGroup()) {
                                RumbleEngine.entries.forEachIndexed { idx, engine ->
                                    val (title, desc) = when (engine) {
                                        RumbleEngine.AUTO -> "Automatic" to "Use Android tuned effects when supported, otherwise custom waveform."
                                        RumbleEngine.SYSTEM -> "Built-in effects" to "Android 11+ native haptic primitives."
                                        RumbleEngine.CUSTOM -> "Custom waveform" to "BIT amplitude-shaped waveforms on any vibrator."
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 56.dp)
                                            .selectable(
                                                selected = style.engine == engine,
                                                role = Role.RadioButton,
                                                onClick = { onSelectEngine(engine) }
                                            )
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        RadioButton(selected = style.engine == engine, onClick = null)
                                        Column(Modifier.weight(1f)) {
                                            Text(title, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                                            Text(desc, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                                        }
                                    }
                                    if (idx < RumbleEngine.entries.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 52.dp, end = 16.dp),
                                            color = scheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = if (systemHaptics) {
                                "This device supports Android's built-in haptic effects."
                            } else {
                                "Using BIT's custom waveform engine on this hardware."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }

                    // Per-moment Events
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Events (${rumbleComboName(style.combo)})",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        val nextCombo = onShuffleCombo()
                                        val shuffled = draftStyle().copy(combo = nextCombo, cues = emptyMap())
                                        preview(shuffled.config(RumbleCue.TOOL_START), shuffled)
                                        delay(320)
                                        preview(shuffled.config(RumbleCue.ANSWER_DONE), shuffled)
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shuffle")
                            }
                        }

                        AppleSettingsCard {
                            RumbleCue.entries.forEachIndexed { idx, cue ->
                                val cfg = style.config(cue)
                                CueEditorRow(
                                    cue = cue,
                                    config = cfg,
                                    onChange = { next -> onChangeCue(cue, next) },
                                    onFeel = { next -> preview(next, draftStyle()) }
                                )
                                if (idx < RumbleCue.entries.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = scheme.outlineVariant.copy(alpha = 0.45f)
                                    )
                                }
                            }
                        }
                    }

                    // Fine tuning & Reset
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppleSectionHeader("Fine tuning")
                        AppleSettingsCard {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Minimum spacing", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                                    Text("${spacing.roundToInt()} ms", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                                }
                                com.bit.ui.components.BitSlider(
                                    value = spacing,
                                    onValueChange = { spacing = it },
                                    valueRange = RUMBLE_MIN_SPACING_MS.toFloat()..RUMBLE_MAX_SPACING_MS.toFloat(),
                                    onValueChangeFinished = { onSpacingCommit(spacing.roundToInt()) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { contentDescription = "Minimum spacing" }
                                )
                                Text(
                                    text = "Pulses closer than this stay calm during rapid tool bursts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = scheme.outlineVariant.copy(alpha = 0.45f)
                            )
                            AppleSettingsSwitchRow(
                                title = "Pause in battery saver",
                                description = "Respect Android Battery Saver mode.",
                                checked = style.skipOnBatterySaver,
                                showDivider = false,
                                onCheckedChange = onToggleBatterySaver
                            )
                        }
                        TextButton(
                            onClick = onReset,
                            colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Reset haptics to default")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CueEditorRow(
    cue: RumbleCue,
    config: RumbleCueConfig,
    onChange: (RumbleCueConfig) -> Unit,
    onFeel: (RumbleCueConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var level by remember(config.level) { mutableFloatStateOf(config.level.toFloat()) }
    val title = cue.label()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = scheme.onSurface)
                Text(cue.description(), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            IconButton(
                onClick = { onFeel(config.copy(level = level.roundToInt())) },
                enabled = config.pattern != RumblePattern.OFF,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Rounded.Vibration, "Feel $title", tint = scheme.primary)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RumblePattern.entries.forEach { pattern ->
                FilterChip(
                    selected = config.pattern == pattern,
                    onClick = {
                        val next = config.copy(pattern = pattern, level = level.roundToInt())
                        onChange(next)
                        onFeel(next)
                    },
                    label = { Text(pattern.label()) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = scheme.primaryContainer,
                        selectedLabelColor = scheme.onPrimaryContainer
                    )
                )
            }
        }

        if (config.pattern != RumblePattern.OFF) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Intensity", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Text("${level.roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            com.bit.ui.components.BitSlider(
                value = level,
                onValueChange = { level = it },
                valueRange = 5f..100f,
                onValueChangeFinished = {
                    val next = config.copy(level = level.roundToInt())
                    onChange(next)
                    onFeel(next)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "$title intensity" }
            )
        }
    }
}

@Preview(name = "Haptics Dark Glass", widthDp = 360, showBackground = true)
@Composable
private fun PreviewHapticsDarkGlass() {
    BitTheme(
        darkTheme = true,
        dynamicColor = false,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.DARK, designStyle = DesignStyle.LIQUID_GLASS)
    ) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                HapticsSettingsContent(
                    style = RumbleStyle(),
                    highlightedSettingId = null,
                    onToggleEnabled = {}, onToggleInChat = {}, onToggleInCode = {}, onToggleFlow = {},
                    onStrengthCommit = {}, onSmoothnessCommit = {}, onSelectEngine = {},
                    onChangeCue = { _, _ -> }, onShuffleCombo = { 0 }, onSpacingCommit = {},
                    onToggleBatterySaver = {}, onReset = {}
                )
            }
        }
    }
}

@Preview(name = "Haptics Light 200%", widthDp = 360, fontScale = 2.0f, showBackground = true)
@Composable
private fun PreviewHapticsLightScaled() {
    BitTheme(
        darkTheme = false,
        dynamicColor = false,
        fontScaleOverride = 2.0f,
        appearanceOverride = AppearancePrefs(colorMode = ColorMode.LIGHT, designStyle = DesignStyle.MATERIAL, fontScale = 2.0f)
    ) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                HapticsSettingsContent(
                    style = RumbleStyle(),
                    highlightedSettingId = null,
                    onToggleEnabled = {}, onToggleInChat = {}, onToggleInCode = {}, onToggleFlow = {},
                    onStrengthCommit = {}, onSmoothnessCommit = {}, onSelectEngine = {},
                    onChangeCue = { _, _ -> }, onShuffleCombo = { 0 }, onSpacingCommit = {},
                    onToggleBatterySaver = {}, onReset = {}
                )
            }
        }
    }
}
