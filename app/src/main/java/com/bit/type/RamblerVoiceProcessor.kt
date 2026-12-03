package com.bit.type

import android.content.Context
import com.bit.api.ChatMessage
import com.bit.api.LlmProviderResolver
import com.bit.api.Participant
import com.bit.api.ProviderConfig
import com.bit.api.StreamEvent
import com.bit.data.AppMode
import com.bit.data.ProviderKeyStore
import com.bit.data.TypeSettings
import com.bit.data.TypeTone
import com.bit.di.AppContainer
import com.bit.models.enums.ProviderType
import com.bit.worker.ActiveModelSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * PixelBoard Rambler-inspired speech-to-clean-text processor & Whisper Flow rewriter.
 * Strips hesitations, stutters, and self-corrections deterministically in <1ms, and
 * optionally refines tone using BIT's active API model.
 */
object RamblerVoiceProcessor {

    private val fillerWordRegex = Regex(
        """(?i)\b(?:um+|uh+|er+|ah+|hmm+|eh+|you know|sort of|kind of|i mean)\b[,\s]*"""
    )
    private val repeatedStutterRegex = Regex("""(?i)\b([a-zA-Z]{1,12})\s+\1\b""")
    private val correctionMarkerRegex = Regex(
        """(?i)\b(?:scratch that|never\s*mind|wait no|sorry no|actually make that)\b[,:\s]*"""
    )
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val spaceBeforePunctRegex = Regex("""\s+([,.?!;:])""")
    private val questionStarterRegex = Regex(
        """(?i)^(?:who|what|when|where|why|how|is|are|can|could|would|should|will|do|does|did)\b"""
    )

    /**
     * Cleans raw speech transcripts following Rambler dictation rules:
     * 1. Resolves inline self-corrections (e.g. "meet at 3 wait no 4" -> "meet at 4")
     * 2. Removes filler words and consecutive stutter repetitions
     * 3. Normalizes whitespace, capitalization, and terminal punctuation
     */
    fun cleanDictation(rawText: String, settings: TypeSettings): String {
        var text = rawText.trim()
        if (text.isEmpty()) return ""

        // Resolve simple tail self-corrections ("X wait no Y" -> keep Y cleanly when clause restarts)
        val correctionMatch = correctionMarkerRegex.findAll(text).lastOrNull()
        if (correctionMatch != null) {
            val after = text.substring(correctionMatch.range.last + 1).trim()
            if (after.isNotBlank()) {
                val before = text.substring(0, correctionMatch.range.first).trim()
                val lastClauseBoundary = before.lastIndexOfAny(charArrayOf('.', '?', '!', ','))
                text = if (lastClauseBoundary >= 0) {
                    before.substring(0, lastClauseBoundary + 1) + " " + after
                } else {
                    after
                }
            }
        }

        if (settings.removeFillers) {
            text = fillerWordRegex.replace(text, " ")
            // Run twice to catch triple stutters ("I I I think")
            repeat(2) {
                text = repeatedStutterRegex.replace(text) { it.groupValues[1] }
            }
        }

        text = multiSpaceRegex.replace(text, " ").trim()
        if (text.isEmpty()) return ""

        if (settings.autoPunctuate) {
            text = spaceBeforePunctRegex.replace(text, "$1")
            text = text.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase() else ch.toString()
            }
            val lastChar = text.last()
            if (lastChar != '.' && lastChar != '!' && lastChar != '?') {
                text += if (questionStarterRegex.containsMatchIn(text)) "?" else "."
            }
        }

        return text.trim()
    }

    /**
     * Refines cleaned dictation with the chosen Whisper Flow tone.
     * Uses BIT's active API model when online & configured; falls back cleanly to deterministic Rambler polish.
     */
    suspend fun polishWithTone(
        context: Context,
        rawText: String,
        tone: TypeTone,
        settings: TypeSettings
    ): String = withContext(Dispatchers.IO) {
        val baseCleaned = cleanDictation(rawText, settings)
        if (baseCleaned.isBlank()) return@withContext ""
        if (tone == TypeTone.NATURAL) return@withContext baseCleaned

        if (LlmProviderResolver.currentAppMode == AppMode.OFFLINE ||
            ActiveModelSession.currentModelType.value != ProviderType.API
        ) {
            return@withContext deterministicToneFallback(baseCleaned, tone)
        }

        val modelId = ActiveModelSession.currentModelId.value.takeIf { it.isNotBlank() }
            ?: return@withContext deterministicToneFallback(baseCleaned, tone)
        val configRow = runCatching { AppContainer.getModelRepository().getConfigByModelId(modelId) }.getOrNull()
        val loadingJson = configRow?.modelLoadingParams?.takeIf { it.isNotBlank() }
            ?: return@withContext deterministicToneFallback(baseCleaned, tone)

        val rewritten = runCatching {
            val json = JSONObject(loadingJson)
            val endpoint = json.optString("endpoint").trim()
            if (endpoint.isBlank()) return@runCatching null
            val model = json.optString("model").takeIf { it.isNotBlank() } ?: modelId
            val authKey = ProviderKeyStore.getKey(context, modelId)
                ?: ProviderKeyStore.getKey(context, model)
                ?: json.optString("authHeader").takeIf { it.isNotBlank() }
                ?: ""
            val provider = LlmProviderResolver.resolveProvider(endpoint, model)
            val instruction = when (tone) {
                TypeTone.PROOFREAD -> "Fix grammar, spelling, and punctuation with minimal edits. Preserve meaning and voice."
                TypeTone.CONCISE -> "Rewrite cleanly in fewer words. Keep all facts."
                TypeTone.CASUAL -> "Rewrite in a warm, relaxed conversational tone."
                TypeTone.PROFESSIONAL -> "Rewrite in a crisp, polite, professional tone."
                TypeTone.EMOTIVE -> "Rewrite with warm, engaging clarity."
                TypeTone.NATURAL -> "Clean punctuation and remove filler words."
            }
            val cfg = ProviderConfig(
                apiKey = LlmProviderResolver.cleanApiKey(authKey),
                modelId = model,
                systemPrompt = "You are BIT Type (Rambler voice assistant). $instruction Return ONLY the rewritten text, no quotes or commentary.",
                baseUrl = LlmProviderResolver.cleanBaseUrl(endpoint),
                thinkingEnabled = false,
                temperature = 0.3f,
                maxTokens = 512
            )
            val out = StringBuilder()
            provider.generateResponse(
                listOf(ChatMessage(text = baseCleaned, participant = Participant.USER)),
                cfg
            ).collect { ev ->
                if (ev is StreamEvent.TextChunk) out.append(ev.text)
            }
            out.toString().trim().takeIf { it.isNotEmpty() }
        }.getOrNull()

        rewritten ?: deterministicToneFallback(baseCleaned, tone)
    }

    internal fun deterministicToneFallback(text: String, tone: TypeTone): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        return when (tone) {
            TypeTone.PROOFREAD, TypeTone.NATURAL -> clean
            TypeTone.CONCISE -> clean
                .replace(Regex("""(?i)\b(?:basically|literally|actually|really|very|just|quite|that is)\b\s*"""), "")
                .replace(multiSpaceRegex, " ")
                .trim()
            TypeTone.CASUAL -> clean.replace(Regex("""(?i)\bcannot\b"""), "can't")
                .replace(Regex("""(?i)\bdo not\b"""), "don't")
                .replace(Regex("""(?i)\bwill not\b"""), "won't")
            TypeTone.PROFESSIONAL -> clean.replace(Regex("""(?i)\bcan't\b"""), "cannot")
                .replace(Regex("""(?i)\bwon't\b"""), "will not")
                .replace(Regex("""(?i)\bgonna\b"""), "going to")
                .replace(Regex("""(?i)\bwanna\b"""), "want to")
            TypeTone.EMOTIVE -> clean
        }
    }
}
