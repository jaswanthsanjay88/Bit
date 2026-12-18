package com.bit.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bit.data.AiMemoryWriter
import com.bit.memory.v2.MemoryService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class ImportEntry(
    val id: String = UUID.randomUUID().toString(),
    val category: String,
    val dateText: String,
    val parsedDate: Long,
    val content: String,
    var isSelected: Boolean = true
)

enum class ImportStep {
    PROMPT, PASTE, PREVIEW, SUCCESS, ERROR
}

@HiltViewModel
class MemoryImportViewModel @Inject constructor(
    private val aiMemoryWriter: AiMemoryWriter,
    private val memoryService: MemoryService
) : ViewModel() {

    private val _currentStep = MutableStateFlow(ImportStep.PROMPT)
    val currentStep: StateFlow<ImportStep> = _currentStep.asStateFlow()

    private val _pastedText = MutableStateFlow("")
    val pastedText: StateFlow<String> = _pastedText.asStateFlow()

    private val _parsedEntries = MutableStateFlow<List<ImportEntry>>(emptyList())
    val parsedEntries: StateFlow<List<ImportEntry>> = _parsedEntries.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _importSummary = MutableStateFlow<String?>(null)
    val importSummary: StateFlow<String?> = _importSummary.asStateFlow()

    private val dateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    fun updatePastedText(text: String) {
        _pastedText.value = text
        if (_errorMessage.value != null) _errorMessage.value = null
    }

    fun setStep(step: ImportStep) {
        _currentStep.value = step
    }

    /**
     * Flexible importer supporting:
     * 1. Structured prompt output (`## Category` + `[YYYY-MM-DD] - entry`)
     * 2. Plain Markdown files (`# Heading` / `- bullet` / `* bullet`)
     * 3. JSON arrays/objects (ChatGPT / Claude memory JSON exports)
     */
    fun parsePastedText() {
        val raw = _pastedText.value.trim()
        val cleanText = raw
            .replace(Regex("^```[a-zA-Z]*\\s*\n"), "")
            .replace(Regex("\n```\\s*$"), "")
            .trim()

        if (cleanText.isEmpty()) {
            _errorMessage.value = "Nothing to import — paste exported text or pick a .md / .txt / .json file."
            _currentStep.value = ImportStep.ERROR
            return
        }

        val entries = mutableListOf<ImportEntry>()

        // 1. Try JSON export formats cleanly
        if (cleanText.startsWith("[") || cleanText.startsWith("{")) {
            val jsonParsed = tryParseJsonEntries(cleanText)
            if (jsonParsed.isNotEmpty()) {
                entries.addAll(jsonParsed)
            }
        }

        // 2. Parse Markdown / structured lines if JSON yielded nothing
        if (entries.isEmpty()) {
            var currentCategory = "reference"
            val headingRegex = Regex("^#{1,3}\\s+(.+)$")
            val datedEntryRegex = Regex("^\\[(\\d{4}-\\d{2}-\\d{2}|unknown)]\\s*-\\s*(.+)$")
            val bulletRegex = Regex("^[-*]\\s+(?:\\[stated]\\s*)?(.+)$", RegexOption.IGNORE_CASE)

            for (rawLine in cleanText.lines()) {
                val line = rawLine.trim()
                if (line.isBlank() || line == "---") continue

                val headingMatch = headingRegex.find(line)
                if (headingMatch != null) {
                    currentCategory = mapHeadingToClaudeType(headingMatch.groupValues[1].trim())
                    continue
                }

                val datedMatch = datedEntryRegex.find(line)
                if (datedMatch != null) {
                    val dateStr = datedMatch.groupValues[1]
                    val content = datedMatch.groupValues[2].trim()
                    if (content.isNotBlank()) {
                        entries.add(buildEntry(currentCategory, dateStr, content))
                    }
                    continue
                }

                val bulletMatch = bulletRegex.find(line)
                if (bulletMatch != null) {
                    val content = bulletMatch.groupValues[1].trim()
                    if (content.isNotBlank()) {
                        val inferredType = if (currentCategory == "reference") inferClaudeType(content) else currentCategory
                        entries.add(buildEntry(inferredType, "unknown", content))
                    }
                    continue
                }

                // Fallback plain line (ignore prompt boilerplate)
                if (line.length >= 6 && !line.startsWith("name:") && !line.startsWith("type:") && !line.startsWith("modified:")) {
                    entries.add(buildEntry(inferClaudeType(line), "unknown", line))
                }
            }
        }

        if (entries.isEmpty()) {
            _errorMessage.value = "Could not find recognizable memory entries in this text."
            _currentStep.value = ImportStep.ERROR
        } else {
            _parsedEntries.value = entries.distinctBy { it.content.lowercase(Locale.ROOT) }
            _currentStep.value = ImportStep.PREVIEW
        }
    }

    private fun tryParseJsonEntries(jsonText: String): List<ImportEntry> {
        val out = mutableListOf<ImportEntry>()
        runCatching {
            if (jsonText.startsWith("[")) {
                val arr = JSONArray(jsonText)
                for (i in 0 until arr.length()) {
                    extractJsonObject(arr.optJSONObject(i) ?: continue, out)
                }
            } else {
                val obj = JSONObject(jsonText)
                val listKey = listOf("memories", "items", "facts", "entries").firstOrNull { obj.has(it) }
                if (listKey != null) {
                    val arr = obj.optJSONArray(listKey)
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            extractJsonObject(arr.optJSONObject(i) ?: continue, out)
                        }
                    }
                } else {
                    extractJsonObject(obj, out)
                }
            }
        }
        return out
    }

    private fun extractJsonObject(obj: JSONObject, out: MutableList<ImportEntry>) {
        val text = listOf("content", "fact", "text", "memory", "value")
            .firstNotNullOfOrNull { k -> obj.optString(k, "").trim().takeIf { it.isNotBlank() } }
            ?: return
        val cat = mapHeadingToClaudeType(obj.optString("type", obj.optString("category", "")))
        val dateStr = obj.optString("date", obj.optString("modified", "unknown")).take(10).ifBlank { "unknown" }
        out.add(buildEntry(cat, dateStr, text))
    }

    private fun buildEntry(type: String, dateStr: String, content: String): ImportEntry {
        val parsedTs = if (dateStr != "unknown") {
            runCatching { dateFormatter.parse(dateStr)?.time }.getOrNull() ?: System.currentTimeMillis()
        } else {
            System.currentTimeMillis()
        }
        return ImportEntry(
            category = type,
            dateText = dateStr,
            parsedDate = parsedTs,
            content = content
        )
    }

    private fun mapHeadingToClaudeType(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.contains("instruction") || lower.contains("prefer") || lower.contains("feedback") || lower.contains("rule") -> "feedback"
            lower.contains("identity") || lower.contains("career") || lower.contains("profile") || lower.contains("user") -> "user"
            lower.contains("project") || lower.contains("work") -> "project"
            else -> "reference"
        }
    }

    private fun inferClaudeType(content: String): String {
        val lower = content.lowercase(Locale.ROOT)
        return when {
            lower.contains("prefer") || lower.contains("always ") || lower.contains("never ") || lower.contains("don't ") -> "feedback"
            lower.contains("my name") || lower.contains("i am ") || lower.contains("i work") || lower.contains("i live") -> "user"
            lower.contains("repo") || lower.contains("project") || lower.contains("deadline") || lower.contains("use ") -> "project"
            else -> "reference"
        }
    }

    fun toggleEntrySelection(entryId: String) {
        _parsedEntries.value = _parsedEntries.value.map {
            if (it.id == entryId) it.copy(isSelected = !it.isSelected) else it
        }
    }

    fun updateEntryCategory(entryId: String, newCategory: String) {
        _parsedEntries.value = _parsedEntries.value.map {
            if (it.id == entryId) it.copy(category = newCategory) else it
        }
    }

    fun importSelectedMemories() {
        val selected = _parsedEntries.value.filter { it.isSelected }
        if (selected.isEmpty()) {
            _currentStep.value = ImportStep.SUCCESS
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            var importedCount = 0
            var blockedCount = 0
            for (entry in selected) {
                val targetPath = when (entry.category) {
                    "user" -> "global/user_imported.md"
                    "feedback" -> "global/feedback_imported.md"
                    "project" -> "global/project_imported.md"
                    else -> "global/reference_imported.md"
                }
                val res = memoryService.appendLine(
                    relativePath = targetPath,
                    line = entry.content,
                    stated = true,
                    isUserManualEdit = true
                )
                if (res is com.bit.memory.v2.MemoryWriteOutcome.Success) {
                    importedCount++
                } else {
                    blockedCount++
                }
            }
            _importSummary.value = buildString {
                append("Imported $importedCount memory item(s) to Global memory.")
                if (blockedCount > 0) append(" Skipped $blockedCount blocked item(s).")
            }
            _currentStep.value = ImportStep.SUCCESS
        }
    }

    fun reset() {
        _currentStep.value = ImportStep.PROMPT
        _pastedText.value = ""
        _parsedEntries.value = emptyList()
        _errorMessage.value = null
        _importSummary.value = null
    }
}
