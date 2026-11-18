package com.bit.agent.harness.coding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Reads string fields from incomplete or partial JSON without breaking or executing the tool arguments.
 */
object LiveCodePreview {
    val supportedTools = setOf(
        "write_file", "workspace_write_file",
        "edit_file", "workspace_edit_file", "edit_file_slice", "str_replace_editor",
        "apply_patch", "patch_file", "file_editor",
        "create_file", "create_folder", "delete_folder"
    )

    val tools: Set<String> get() = supportedTools

    /**
     * Rebuilds a bounded preview from saved call arguments and execution result.
     * Marks the draft as SAVED if execution succeeded, FAILED if error, or WRITING if still running.
     */
    suspend fun fromCall(
        id: String,
        tool: String,
        argumentsJson: String,
        resultText: String? = null,
        isError: Boolean = false,
        running: Boolean = false,
        workspaceName: String? = null
    ): LiveCodeDraft? {
        val raw = build(id, tool, argumentsJson, complete = true) ?: return null
        return raw.copy(
            workspaceName = workspaceName,
            stage = when {
                isError -> CodeDraftStage.FAILED
                resultText != null -> CodeDraftStage.SAVED
                running -> CodeDraftStage.WRITING
                else -> CodeDraftStage.READY
            },
            comparisonAvailable = !tool.contains("write") || resultText?.startsWith("Created") == true || resultText?.startsWith("Wrote") == true
        )
    }

    private const val MAX_ARGUMENTS = 1_000_000
    private const val MAX_DIFF_CHARS = 80_000
    private const val MAX_PREVIEW_LINES = 80

    internal data class Field(val key: String, val text: String, val complete: Boolean)

    internal fun fields(json: CharSequence): List<Field> {
        val out = mutableListOf<Field>()
        var i = 0
        var depth = 0

        fun string(): Pair<String, Boolean> {
            i++
            val text = java.lang.StringBuilder()
            while (i < json.length) {
                val c = json[i++]
                if (c == '"') return text.toString() to true
                if (c != '\\') { text.append(c); continue }
                if (i >= json.length) break
                when (val escaped = json[i++]) {
                    'n' -> text.append('\n')
                    'r' -> text.append('\r')
                    't' -> text.append('\t')
                    'b' -> text.append('\b')
                    'f' -> text.append('\u000C')
                    '"', '\\', '/' -> text.append(escaped)
                    'u' -> {
                        if (i + 4 > json.length) break
                        val hex = json.subSequence(i, i + 4).toString().toIntOrNull(16) ?: break
                        text.append(hex.toChar())
                        i += 4
                    }
                    else -> break
                }
            }
            return text.toString() to false
        }

        while (i < json.length) {
            if (json[i] != '"') {
                if (json[i] == '{') depth++ else if (json[i] == '}') depth--
                i++
                continue
            }
            val (key, closed) = string()
            if (!closed) break
            while (i < json.length && json[i].isWhitespace()) i++
            if (i >= json.length || json[i] != ':') continue
            i++
            while (i < json.length && json[i].isWhitespace()) i++
            if (i < json.length && json[i] == '"') {
                val (text, complete) = string()
                val normKey = key.lowercase().trim()
                val isTargetKey = (depth == 1 && normKey in setOf("path", "file", "content", "patch", "text", "replacement")) ||
                    (depth in 1..2 && normKey in setOf("old_string", "new_string", "target", "replacement"))
                if (isTargetKey) {
                    out += Field(normKey, text, complete)
                }
            }
        }
        return out
    }

    fun build(
        id: String,
        tool: String,
        arguments: CharSequence,
        complete: Boolean,
        baseline: String? = null,
        argumentChars: Int = arguments.length
    ): LiveCodeDraft? {
        val toolNorm = tool.lowercase().trim()
        if (supportedTools.none { toolNorm.contains(it) || it.contains(toolNorm) }) return null

        val limited = arguments.length > MAX_ARGUMENTS || argumentChars > MAX_ARGUMENTS
        val extractedFields = fields(arguments.take(MAX_ARGUMENTS))

        val pathField = extractedFields.firstOrNull { (it.key == "path" || it.key == "file") && it.complete }?.text
            ?: extractedFields.firstOrNull { it.key == "path" || it.key == "file" }?.text
            ?: "File arriving…"

        val files = if (toolNorm.contains("patch")) {
            patchFiles(extractedFields.firstOrNull { it.key == "patch" }?.text.orEmpty(), complete)
        } else {
            val old = extractedFields.filter { it.key in setOf("old_string", "target") }
                .joinToString("\n") { it.text }
            val newFields = extractedFields.filter {
                it.key in setOf("content", "new_string", "text", "replacement")
            }
            val new = newFields.joinToString("\n") { it.text }

            val isWrite = toolNorm.contains("write")
            val finished = (complete || (newFields.isNotEmpty() && newFields.all { it.complete })) && !limited
            val before = if (isWrite) baseline.orEmpty() else old

            val countedNew = if (finished) new else completedLines(new).joinToString("\n")
            val countedOld = if (finished || !isWrite) before else
                splitLines(before).take(completedLines(new).size).joinToString("\n")

            val (added, removed) = if (before.length + new.length <= MAX_DIFF_CHARS) {
                Diff.lineCounts(countedOld, countedNew)
            } else {
                splitLines(countedNew).size to splitLines(countedOld).size
            }

            val previewLines = if (finished && before.length + new.length <= MAX_DIFF_CHARS) {
                Diff.unifiedSync(before, new, pathField).lineSequence().filter {
                    it.isNotEmpty() && it[0] in "+- " && !it.startsWith("+++") && !it.startsWith("---")
                }.map { LiveCodeLine(it[0], it.drop(1).take(500)) }.toList().ifEmpty {
                    splitLines(new).map { LiveCodeLine(' ', it.take(500)) }
                }
            } else {
                (if (isWrite) emptyList() else splitLines(old).map { LiveCodeLine('-', it.take(500)) }) +
                    splitLines(new).map { LiveCodeLine('+', it.take(500)) }
            }

            listOf(LiveCodeFile(pathField, added, removed, previewLines.takeLast(MAX_PREVIEW_LINES)))
        }

        val estimatedTokens = ((argumentChars.toLong() + 3) / 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        return LiveCodeDraft(
            id = id,
            tool = tool,
            files = files,
            estimatedTokens = estimatedTokens,
            stage = if (complete) CodeDraftStage.READY else CodeDraftStage.GENERATING,
            limited = limited || extractedFields.any { it.text.length > MAX_DIFF_CHARS }
        )
    }

    private fun completedLines(text: String): List<String> = splitLines(text).let {
        if (text.endsWith('\n') || text.endsWith('\r')) it else it.dropLast(1)
    }

    private fun patchFiles(patch: String, complete: Boolean): List<LiveCodeFile> {
        val lines = if (complete) splitLines(patch) else completedLines(patch)
        val files = mutableListOf<LiveCodeFile>()
        var path = "File arriving…"
        var oldPath: String? = null
        var added = 0
        var removed = 0
        var hunk = false
        var oldRemaining = 0
        var newRemaining = 0
        val preview = mutableListOf<LiveCodeLine>()

        fun flush() {
            if (preview.isNotEmpty() || path != "File arriving…") {
                files += LiveCodeFile(path, added, removed, preview.takeLast(MAX_PREVIEW_LINES))
            }
            added = 0; removed = 0; preview.clear(); hunk = false
        }

        for (line in lines) {
            when {
                line.startsWith("--- ") && !hunk -> {
                    flush()
                    oldPath = line.drop(4).removePrefix("a/").substringBefore('\t')
                    path = "File arriving…"
                }
                line.startsWith("+++ ") && !hunk -> {
                    path = line.drop(4).removePrefix("b/").substringBefore('\t')
                    if (path == "/dev/null") path = oldPath ?: path
                }
                line.startsWith("@@") -> {
                    val header = Regex("@@ -[0-9]+(?:,([0-9]+))? \\+[0-9]+(?:,([0-9]+))? @@").find(line)
                    oldRemaining = header?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 1
                    newRemaining = header?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 1
                    hunk = true
                }
                hunk && line.startsWith('+') -> {
                    added++
                    newRemaining--
                    preview += LiveCodeLine('+', line.drop(1).take(500))
                }
                hunk && line.startsWith('-') -> {
                    removed++
                    oldRemaining--
                    preview += LiveCodeLine('-', line.drop(1).take(500))
                }
                hunk && line.startsWith(' ') -> {
                    oldRemaining--
                    newRemaining--
                    preview += LiveCodeLine(' ', line.drop(1).take(500))
                }
            }
            if (hunk && oldRemaining <= 0 && newRemaining <= 0) hunk = false
        }
        flush()
        return files.ifEmpty { listOf(LiveCodeFile(path, 0, 0, emptyList())) }
    }
}
