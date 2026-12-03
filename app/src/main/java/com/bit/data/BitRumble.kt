package com.bit.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/** One feel for a rumble moment. [OFF] silences the moment without touching the others. */
@Serializable
enum class RumblePattern {
    OFF, SOFT_TICK, TICK, CLICK, DOUBLE_CLICK, TRIPLE_TICK, THUD, SWELL, RISE
}

/** How a pattern is produced: phone's built-in effects, custom waveform, or automatic. */
@Serializable
enum class RumbleEngine { AUTO, SYSTEM, CUSTOM }

/** The moments of a conversation turn that BIT Rumble can mark. */
enum class RumbleCue { THINK, TOOL_START, TOOL_DONE, TOOL_FAILED, WRITE, ANSWER_DONE, APPROVAL }

/** User choice for one cue: [level] is a percentage of overall strength (0..100). */
@Serializable
data class RumbleCueConfig(val pattern: RumblePattern, val level: Int)

/** Runtime snapshot read by the haptic player and UI. */
data class RumbleStyle(
    val enabled: Boolean = true,
    val strength: Int = RUMBLE_DEFAULT_STRENGTH,
    val smoothness: Int = RUMBLE_DEFAULT_SMOOTHNESS,
    val engine: RumbleEngine = RumbleEngine.AUTO,
    val inChat: Boolean = true,
    val inCode: Boolean = true,
    val flow: Boolean = true,
    val spacingMs: Int = RUMBLE_DEFAULT_SPACING_MS,
    val skipOnBatterySaver: Boolean = true,
    val cues: Map<String, RumbleCueConfig> = emptyMap(),
    val combo: Int = RUMBLE_DEFAULT_COMBO
) {
    fun config(cue: RumbleCue): RumbleCueConfig = cues.configFor(cue, combo)
}

const val RUMBLE_DEFAULT_STRENGTH = 65
const val RUMBLE_DEFAULT_SMOOTHNESS = 35
const val RUMBLE_DEFAULT_SPACING_MS = 150
const val RUMBLE_MIN_SPACING_MS = 30
const val RUMBLE_MAX_SPACING_MS = 1_000
const val RUMBLE_COMBO_COUNT = 5
const val RUMBLE_DEFAULT_COMBO = 0

private val rumbleJson = Json { ignoreUnknownKeys = true }

private val RUMBLE_COMBOS: List<List<RumbleCueConfig>> = listOf(
    // Balanced
    listOf(
        cfg(RumblePattern.SOFT_TICK, 50), cfg(RumblePattern.CLICK, 85), cfg(RumblePattern.SOFT_TICK, 60),
        cfg(RumblePattern.DOUBLE_CLICK, 100), cfg(RumblePattern.RISE, 60), cfg(RumblePattern.THUD, 85),
        cfg(RumblePattern.TRIPLE_TICK, 100)
    ),
    // Crisp
    listOf(
        cfg(RumblePattern.TICK, 45), cfg(RumblePattern.TICK, 80), cfg(RumblePattern.CLICK, 60),
        cfg(RumblePattern.THUD, 100), cfg(RumblePattern.SOFT_TICK, 50), cfg(RumblePattern.DOUBLE_CLICK, 80),
        cfg(RumblePattern.TRIPLE_TICK, 100)
    ),
    // Soft
    listOf(
        cfg(RumblePattern.SOFT_TICK, 40), cfg(RumblePattern.TICK, 65), cfg(RumblePattern.SOFT_TICK, 45),
        cfg(RumblePattern.DOUBLE_CLICK, 90), cfg(RumblePattern.RISE, 50), cfg(RumblePattern.SWELL, 70),
        cfg(RumblePattern.TRIPLE_TICK, 85)
    ),
    // Bold
    listOf(
        cfg(RumblePattern.TICK, 55), cfg(RumblePattern.CLICK, 90), cfg(RumblePattern.TICK, 70),
        cfg(RumblePattern.TRIPLE_TICK, 100), cfg(RumblePattern.SWELL, 70), cfg(RumblePattern.THUD, 100),
        cfg(RumblePattern.DOUBLE_CLICK, 100)
    ),
    // Playful
    listOf(
        cfg(RumblePattern.SOFT_TICK, 55), cfg(RumblePattern.DOUBLE_CLICK, 70), cfg(RumblePattern.TICK, 60),
        cfg(RumblePattern.THUD, 95), cfg(RumblePattern.RISE, 65), cfg(RumblePattern.SWELL, 80),
        cfg(RumblePattern.TRIPLE_TICK, 95)
    )
)

private fun cfg(pattern: RumblePattern, level: Int) = RumbleCueConfig(pattern, level)

fun rumbleComboName(combo: Int): String = when (combo.coerceIn(0, RUMBLE_COMBO_COUNT - 1)) {
    0 -> "Balanced"
    1 -> "Crisp"
    2 -> "Soft"
    3 -> "Bold"
    else -> "Playful"
}

/** What [cue] does in [combo] before any per-cue override. */
fun rumbleComboConfig(combo: Int, cue: RumbleCue): RumbleCueConfig =
    RUMBLE_COMBOS[combo.coerceIn(0, RUMBLE_COMBOS.lastIndex)][cue.ordinal]

fun Map<String, RumbleCueConfig>.configFor(cue: RumbleCue, combo: Int = RUMBLE_DEFAULT_COMBO): RumbleCueConfig =
    this[cue.name] ?: rumbleComboConfig(combo, cue)

/** Stores only cues the user customized so updated defaults reach untouched moments. */
fun encodeRumbleCues(cues: Map<String, RumbleCueConfig>): String =
    rumbleJson.encodeToString(MapSerializer(serializer<String>(), serializer<RumbleCueConfig>()), cues)

fun decodeRumbleCues(raw: String?): Map<String, RumbleCueConfig> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        rumbleJson.decodeFromString(MapSerializer(serializer<String>(), serializer<RumbleCueConfig>()), raw)
    }.getOrDefault(emptyMap())
        .filterKeys { key -> RumbleCue.entries.any { it.name == key } }
        .mapValues { (_, config) -> config.copy(level = config.level.coerceIn(0, 100)) }
}
