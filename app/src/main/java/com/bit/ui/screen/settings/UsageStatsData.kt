package com.bit.ui.screen.settings

import com.bit.api.free.FreeModelCatalog
import com.bit.data.VaultManager
import com.bit.models.enums.ProviderType
import com.bit.models.messages.Role
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

internal data class StatsWindow(val since: Long, val until: Long)

internal enum class StatsRange(val label: String, private val days: Long?) {
    DAY("Today", 1),
    WEEK("1 week", 7),
    MONTH("1 month", 30),
    LIFETIME("Lifetime", null);

    fun window(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): StatsWindow {
        val count = days ?: return StatsWindow(0, Long.MAX_VALUE)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return StatsWindow(
            today.minusDays(count - 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }
}

internal data class StatsBundle(
    val input: Long = 0,
    val output: Long = 0,
    val cached: Long = 0,
    val cacheWrite: Long = 0,
    val requests: Long = 0,
    val sessionCount: Int = 0,
    val peakHitRate: Double? = null
) {
    val freshInput: Long get() = (input - cached - cacheWrite).coerceAtLeast(0)
    val total: Long get() = input + output
}

internal data class CodeActivityTotals(
    val added: Long = 0,
    val removed: Long = 0,
    val edits: Long = 0
)

internal data class ModelUsageRow(
    val providerName: String,
    val model: String,
    val rawModelId: String = "",
    val isFreeOrLocal: Boolean = false,
    val inputTokens: Long,
    val outputTokens: Long,
    val cachedTokens: Long,
    val cacheWriteTokens: Long = 0,
    val requests: Long,
    val estimatedCostUsd: Double = 0.0
) {
    val totalTokens: Long get() = inputTokens + outputTokens
}

internal data class StatsSnapshot(
    val bundle: StatsBundle = StatsBundle(),
    val byModel: List<ModelUsageRow> = emptyList(),
    val code: CodeActivityTotals = CodeActivityTotals()
)

internal data class ResolvedModelIdentity(
    val displayName: String,
    val providerName: String,
    val isFreeOrLocal: Boolean
)

internal data class InstalledModelMeta(
    val name: String,
    val providerType: ProviderType
)

internal data class UsageMessageRecord(
    val chatId: String,
    val timestamp: Long,
    val modelId: String?,
    val tokensEvaluated: Long,
    val tokensPredicted: Long,
    val reasoningTokens: Long,
    val totalTokens: Long,
    val cachedTokens: Long,
    val codeDelta: CodeActivityTotals
)

internal fun extractEffectiveTokens(
    tokensEvaluated: Long,
    tokensPredicted: Long,
    reasoningTokens: Long,
    totalTokens: Long
): Pair<Long, Long> {
    val inTok = tokensEvaluated.coerceAtLeast(0L)
    val outTok = when {
        tokensPredicted > 0L -> tokensPredicted
        reasoningTokens > 0L -> reasoningTokens
        inTok == 0L && totalTokens > 0L -> totalTokens
        inTok > 0L && totalTokens > inTok -> totalTokens - inTok
        else -> 0L
    }.coerceAtLeast(0L)
    return inTok to outTok
}

internal fun resolveModelUsageIdentity(
    rawModelId: String?,
    installedModels: Map<String, InstalledModelMeta> = emptyMap()
): ResolvedModelIdentity {
    val cleanId = rawModelId?.trim().orEmpty()
    if (cleanId.isBlank()) {
        return ResolvedModelIdentity(
            displayName = "Default model",
            providerName = "On-device",
            isFreeOrLocal = true
        )
    }

    installedModels[cleanId]?.let { installed ->
        val isLocal = installed.providerType != ProviderType.API
        val provider = if (isLocal) "On-device" else inferProviderFromName(installed.name, cleanId)
        val isFree = isLocal || cleanId.startsWith("free-", ignoreCase = true) || cleanId.endsWith(":free", ignoreCase = true)
        return ResolvedModelIdentity(
            displayName = installed.name.ifBlank { cleanId },
            providerName = provider,
            isFreeOrLocal = isFree
        )
    }

    runCatching { FreeModelCatalog.find(cleanId) }.getOrNull()?.let { freeModel ->
        return ResolvedModelIdentity(
            displayName = freeModel.modelName,
            providerName = "BIT Free Cloud",
            isFreeOrLocal = true
        )
    }

    val isFreeTier = cleanId.startsWith("free-", ignoreCase = true) || cleanId.endsWith(":free", ignoreCase = true)
    val withoutPrefix = cleanId
        .removePrefix("free-")
        .removePrefix("api-")
        .removeSuffix(":free")

    val hasProviderDelimiter = ":" in cleanId && !cleanId.endsWith(":free")
    val rawProviderHint = if (hasProviderDelimiter) cleanId.substringBefore(":").removePrefix("free-") else ""
    val rawModelPart = if (hasProviderDelimiter) cleanId.substringAfter(":") else withoutPrefix

    val cleanModelName = rawModelPart
        .substringAfterLast("/")
        .ifBlank { rawModelPart }
        .ifBlank { cleanId }

    val providerName = when {
        isFreeTier -> "BIT Free Cloud"
        rawProviderHint.isNotBlank() -> formatProviderLabel(rawProviderHint)
        else -> inferProviderFromName(cleanModelName, cleanId)
    }

    val isLocalFile = cleanId.contains("gguf", ignoreCase = true) ||
        cleanId.contains("local", ignoreCase = true) ||
        cleanId.startsWith("file://", ignoreCase = true)

    return ResolvedModelIdentity(
        displayName = cleanModelName,
        providerName = if (isLocalFile && !isFreeTier) "On-device" else providerName,
        isFreeOrLocal = isFreeTier || isLocalFile
    )
}

private fun formatProviderLabel(raw: String): String = when (raw.lowercase().trim()) {
    "google", "gemini" -> "Google Gemini"
    "openai" -> "OpenAI"
    "anthropic", "claude" -> "Anthropic"
    "deepseek" -> "DeepSeek"
    "openrouter" -> "OpenRouter"
    "nvidia", "nim" -> "NVIDIA NIM"
    "ollama" -> "Ollama"
    "qwen" -> "Qwen"
    else -> raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

private fun inferProviderFromName(name: String, id: String): String {
    val hay = "$name $id".lowercase()
    return when {
        "gemini" in hay -> "Google Gemini"
        "claude" in hay -> "Anthropic"
        "gpt-" in hay || "openai" in hay || hay.startsWith("o1") || hay.startsWith("o3") || hay.startsWith("o4") -> "OpenAI"
        "deepseek" in hay -> "DeepSeek"
        "openrouter" in hay -> "OpenRouter"
        "nvidia" in hay || "nim" in hay -> "NVIDIA NIM"
        "ollama" in hay -> "Ollama"
        "gguf" in hay || "local" in hay || "q4_" in hay || "q8_" in hay -> "On-device"
        else -> "Cloud API"
    }
}

private val EXCLUDED_WRITE_TOOLS = setOf(
    "todo_write",
    "memory_write",
    "save_memory",
    "write_memory",
    "notes_write"
)

private val EDIT_FILE_TOOLS = setOf(
    "edit_file",
    "workspace_edit_file",
    "edit_file_slice",
    "str_replace",
    "replace_in_file"
)

private val WRITE_FILE_TOOLS = setOf(
    "write_file",
    "workspace_write_file",
    "create_file",
    "save_file"
)

private val PATCH_FILE_TOOLS = setOf(
    "patch_file",
    "apply_patch"
)

internal fun extractCodeLineDelta(toolName: String, rawArgs: String): CodeActivityTotals {
    val norm = toolName.lowercase().trim()
    if (norm in EXCLUDED_WRITE_TOOLS) return CodeActivityTotals()

    val isEdit = norm in EDIT_FILE_TOOLS
    val isWrite = norm in WRITE_FILE_TOOLS
    val isPatch = norm in PATCH_FILE_TOOLS
    if (!isEdit && !isWrite && !isPatch) return CodeActivityTotals()

    val json = runCatching { JSONObject(rawArgs) }.getOrNull()
    if (json == null) {
        return CodeActivityTotals(added = rawArgs.lines().size.toLong().coerceAtLeast(1L), removed = 0L, edits = 1L)
    }

    if (isWrite) {
        val content = json.optString("content").ifEmpty { json.optString("text") }
        val lines = if (content.isEmpty()) 0L else content.lines().size.toLong()
        return CodeActivityTotals(added = lines, removed = 0L, edits = 1L)
    }

    if (isPatch) {
        val patchText = json.optString("patch").ifEmpty { json.optString("diff") }
        var added = 0L
        var removed = 0L
        patchText.lines().forEach { line ->
            when {
                line.startsWith("+") && !line.startsWith("+++") -> added++
                line.startsWith("-") && !line.startsWith("---") -> removed++
            }
        }
        return CodeActivityTotals(added = added, removed = removed, edits = 1L)
    }

    // edit_file / str_replace / multi-edits
    val editsArray = json.optJSONArray("edits")
    if (editsArray != null && editsArray.length() > 0) {
        var added = 0L
        var removed = 0L
        for (i in 0 until editsArray.length()) {
            val item = editsArray.optJSONObject(i) ?: continue
            val oldText = firstNonEmpty(item, "old_str", "oldString", "old_text", "target")
            val newText = firstNonEmpty(item, "new_str", "newString", "new_text", "replacement")
            if (oldText.isNotEmpty()) removed += oldText.lines().size.toLong()
            if (newText.isNotEmpty()) added += newText.lines().size.toLong()
        }
        return CodeActivityTotals(added = added, removed = removed, edits = 1L)
    }

    val oldText = firstNonEmpty(json, "old_str", "oldString", "old_text", "target")
    val newText = firstNonEmpty(json, "new_str", "newString", "new_text", "replacement", "content")
    val removed = if (oldText.isEmpty()) 0L else oldText.lines().size.toLong()
    val added = if (newText.isEmpty()) 0L else newText.lines().size.toLong()
    return CodeActivityTotals(added = added, removed = removed, edits = 1L)
}

private fun firstNonEmpty(json: JSONObject, vararg keys: String): String {
    for (k in keys) {
        val v = json.optString(k)
        if (v.isNotEmpty()) return v
    }
    return ""
}

internal fun aggregateUsageRecords(
    records: List<UsageMessageRecord>,
    window: StatsWindow,
    installedModels: Map<String, InstalledModelMeta> = emptyMap()
): StatsSnapshot {
    var totalInput = 0L
    var totalOutput = 0L
    var totalCached = 0L
    var totalRequests = 0L
    var totalAdded = 0L
    var totalRemoved = 0L
    var totalEdits = 0L
    val sessionIds = mutableSetOf<String>()

    data class Accumulator(
        val identity: ResolvedModelIdentity,
        val rawModelId: String,
        var input: Long = 0L,
        var output: Long = 0L,
        var cached: Long = 0L,
        var requests: Long = 0L,
        var estimatedCostUsd: Double = 0.0
    )

    val byModelAcc = linkedMapOf<String, Accumulator>()

    for (rec in records) {
        if (rec.timestamp !in window.since..window.until) continue
        sessionIds.add(rec.chatId)
        totalRequests++

        val (inTok, outTok) = extractEffectiveTokens(
            tokensEvaluated = rec.tokensEvaluated,
            tokensPredicted = rec.tokensPredicted,
            reasoningTokens = rec.reasoningTokens,
            totalTokens = rec.totalTokens
        )
        val cTok = rec.cachedTokens.coerceAtLeast(0L)

        totalInput += inTok
        totalOutput += outTok
        totalCached += cTok

        totalAdded += rec.codeDelta.added
        totalRemoved += rec.codeDelta.removed
        totalEdits += rec.codeDelta.edits

        val identity = resolveModelUsageIdentity(rec.modelId, installedModels)
        val groupKey = "${identity.providerName}||${identity.displayName}"
        val acc = byModelAcc.getOrPut(groupKey) {
            Accumulator(identity = identity, rawModelId = rec.modelId.orEmpty())
        }
        acc.input += inTok
        acc.output += outTok
        acc.cached += cTok
        acc.requests += 1L
        val priceKey = rec.modelId?.takeIf { it.isNotBlank() } ?: identity.displayName
        acc.estimatedCostUsd += com.bit.api.ModelPrices.estimateAt(
            model = priceKey,
            totalInputTokens = inTok,
            outputTokens = outTok,
            cachedTokens = cTok,
            atMillis = rec.timestamp,
            isLocal = identity.isFreeOrLocal
        )
    }

    val modelRows = byModelAcc.values.map { acc ->
        ModelUsageRow(
            providerName = acc.identity.providerName,
            model = acc.identity.displayName,
            rawModelId = acc.rawModelId,
            isFreeOrLocal = acc.identity.isFreeOrLocal,
            inputTokens = acc.input,
            outputTokens = acc.output,
            cachedTokens = acc.cached,
            requests = acc.requests,
            estimatedCostUsd = acc.estimatedCostUsd
        )
    }.sortedByDescending { it.totalTokens }

    return StatsSnapshot(
        bundle = StatsBundle(
            input = totalInput,
            output = totalOutput,
            cached = totalCached,
            requests = totalRequests,
            sessionCount = sessionIds.size
        ),
        byModel = modelRows,
        code = CodeActivityTotals(added = totalAdded, removed = totalRemoved, edits = totalEdits)
    )
}

object ModelPrices {
    fun costFor(model: String, isFreeOrLocal: Boolean = false): com.bit.api.ModelPrices.Cost =
        com.bit.api.ModelPrices.costFor(model, isLocal = isFreeOrLocal)

    fun estimatePrice(
        model: String,
        inputTokens: Long,
        outputTokens: Long,
        cachedTokens: Long,
        isFreeOrLocal: Boolean = false
    ): Double = com.bit.api.ModelPrices.estimate(
        model = model,
        totalInputTokens = inputTokens,
        outputTokens = outputTokens,
        cachedTokens = cachedTokens,
        isLocal = isFreeOrLocal
    )
}

internal suspend fun loadUsageRecordsAndModels(): Pair<List<UsageMessageRecord>, Map<String, InstalledModelMeta>> {
    val chatRepo = VaultManager.chatRepo ?: return emptyList<UsageMessageRecord>() to emptyMap()
    val installedModelsMap = runCatching {
        VaultManager.modelRepo?.getAllOnce().orEmpty().associate { model ->
            model.id to InstalledModelMeta(name = model.modelName, providerType = model.providerType)
        }
    }.getOrDefault(emptyMap())

    val allChats = runCatching { chatRepo.getAllChats() }.getOrDefault(emptyList())
    val records = ArrayList<UsageMessageRecord>(allChats.size * 4)

    for (chat in allChats) {
        val msgs = runCatching { chatRepo.getMessagesForChat(chat.chatId) }.getOrDefault(emptyList())
        for (m in msgs) {
            if (m.role != Role.Assistant) continue
            val dm = m.decodingMetrics
            var added = 0L
            var removed = 0L
            var edits = 0L
            m.toolChainSteps?.forEach { step ->
                val delta = extractCodeLineDelta(step.toolName, step.args)
                added += delta.added
                removed += delta.removed
                edits += delta.edits
            }
            records.add(
                UsageMessageRecord(
                    chatId = chat.chatId,
                    timestamp = m.timestamp,
                    modelId = m.modelId,
                    tokensEvaluated = (dm?.tokensEvaluated ?: 0).toLong(),
                    tokensPredicted = (dm?.tokensPredicted ?: 0).toLong(),
                    reasoningTokens = (dm?.reasoningTokens ?: 0).toLong(),
                    totalTokens = (dm?.totalTokens ?: 0).toLong(),
                    cachedTokens = (dm?.cachedTokens ?: 0).toLong(),
                    codeDelta = CodeActivityTotals(added = added, removed = removed, edits = edits)
                )
            )
        }
    }

    return records to installedModelsMap
}

internal suspend fun loadLifetimeUsageCostTrailing(): String? {
    val (records, installedModels) = loadUsageRecordsAndModels()
    if (records.isEmpty()) return null
    val snapshot = aggregateUsageRecords(
        records = records,
        window = StatsRange.LIFETIME.window(),
        installedModels = installedModels
    )
    val totalCost = snapshot.byModel.sumOf { it.estimatedCostUsd }
    return String.format(Locale.US, "$%.2f", totalCost)
}

fun formatTokenCount(tokens: Long): String = when {
    tokens < 0 -> "0"
    tokens >= 1_000_000_000 -> "%.1fB".format(tokens / 1_000_000_000.0).replace(".0B", "B")
    tokens >= 1_000_000 -> "%.1fM".format(tokens / 1_000_000.0).replace(".0M", "M")
    tokens >= 1_000 -> "%.1fK".format(tokens / 1_000.0).replace(".0K", "K")
    else -> tokens.toString()
}
