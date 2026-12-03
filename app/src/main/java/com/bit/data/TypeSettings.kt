package com.bit.data

import kotlinx.serialization.Serializable

/**
 * Writing / refinement tone for BIT Type (PixelBoard Rambler & Whisper Flow port).
 */
@Serializable
enum class TypeTone(val label: String, val shortLabel: String) {
    NATURAL("Natural clean", "Natural"),
    PROOFREAD("Proofread", "Fix"),
    CONCISE("Concise", "Concise"),
    CASUAL("Casual", "Casual"),
    PROFESSIONAL("Professional", "Pro"),
    EMOTIVE("Emotive", "Warm")
}

/**
 * Preferences for Settings -> Miscellaneous -> Type (PixelBoard Rambler + Whisper Flow).
 */
@Serializable
data class TypeSettings(
    val enabled: Boolean = false,
    val removeFillers: Boolean = true,
    val autoPunctuate: Boolean = true,
    val floatingFlowEnabled: Boolean = true,
    val inlineRewriteChips: Boolean = true,
    val defaultTone: TypeTone = TypeTone.NATURAL
)
