package com.bit.data

import kotlinx.serialization.Serializable

/**
 * Rambler voice dictation & typed cleanup settings ported from
 * Akshayykadam/PixelBoard (`com.akshaykadam.pixelboard`).
 */
@Serializable
enum class PixelBoardRamblerMode(val label: String, val description: String) {
    OFF("Off", "Keep speech and typed drafts verbatim"),
    FAST_RULES("Fast local cleanup", "Instant offline filler removal, self-correction & punctuation"),
    SMART_LLM("Smart AI Rambler", "Local cleanup plus loaded model rewrite for natural prose")
}

@Serializable
enum class PixelBoardWritingTone(val label: String, val instruction: String) {
    NATURAL("Natural (Rambler)", "Clean speech fillers, stutters, and self-corrections while keeping natural conversational flow."),
    PROOFREAD("Proofread", "Fix grammar, spelling, and punctuation with minimal wording changes."),
    CONCISE("Concise", "Trim rambling phrasing into short, direct sentences."),
    CASUAL("Casual", "Keep text relaxed, friendly, and natural."),
    PROFESSIONAL("Professional", "Polish phrasing into clear, professional writing.")
}

@Serializable
data class PixelBoardSettings(
    val ramblerEnabled: Boolean = true,
    val cleanupMode: PixelBoardRamblerMode = PixelBoardRamblerMode.SMART_LLM,
    val removeFillers: Boolean = true,
    val fixSelfCorrections: Boolean = true,
    val autoPunctuate: Boolean = true,
    val showTypedPolishButton: Boolean = true,
    val writingTone: PixelBoardWritingTone = PixelBoardWritingTone.NATURAL
)
