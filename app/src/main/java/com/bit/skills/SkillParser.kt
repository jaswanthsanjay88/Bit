package com.bit.skills

data class ParsedSkill(
    val name: String,
    val description: String,
    val category: String,
    val body: String,
    val raw: String,
    val fields: Map<String, String> = emptyMap()
) {
    val catalogDescription: String
        get() = if (description.length <= MAX_CATALOG_DESCRIPTION) description
        else description.take(MAX_CATALOG_DESCRIPTION - 3).trimEnd() + "..."

    companion object {
        const val MAX_CATALOG_DESCRIPTION = 80
        const val MAX_NAME = 64
        const val MAX_USER_CHARS = 20_000
        val NAME_REGEX = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    }
}

class SkillParseException(message: String) : Exception(message)

/**
 * Ported from AndroidHarness: SkillParser.
 * Parses YAML frontmatter (--- name: ... description: ... ---) and markdown bodies
 * for Claude Agent Skills and AndroidHarness plugin bundles.
 */
object SkillParser {

    fun parse(raw: String): ParsedSkill {
        val text = raw.replace("\r\n", "\n").trimStart('\uFEFF')
        if (text.startsWith("---")) {
            val rest = text.removePrefix("---")
            val close = rest.indexOf("\n---")
            if (close >= 0) {
                val yaml = rest.substring(0, close).trim()
                val body = rest.substring(close + 4).trim()

                val fields = parseSimpleYaml(yaml)
                val rawName = fields["name"]?.trim().orEmpty()
                val cleanName = rawName.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-')
                val description = fields["description"]?.trim().orEmpty()
                val category = fields["category"]?.trim()?.ifBlank { null } ?: "general"

                if (cleanName.isNotBlank() && description.isNotBlank()) {
                    return ParsedSkill(
                        name = cleanName,
                        description = description,
                        category = category.ifBlank { "general" },
                        body = if (body.isNotBlank()) body else text,
                        raw = text.trimEnd() + "\n",
                        fields = fields
                    )
                }
            }
        }

        // Fallback: parse markdown heading and first paragraph
        val lines = text.lines()
        val firstHeading = lines.firstOrNull { it.trim().startsWith("# ") }
            ?.removePrefix("# ")?.trim() ?: "custom-skill"
        val cleanName = firstHeading.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(64)

        val firstPara = lines.dropWhile { it.isBlank() || it.startsWith("#") }
            .takeWhile { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Agent skill imported from external source." }

        return ParsedSkill(
            name = cleanName.ifBlank { "agent-skill" },
            description = firstPara.take(200),
            category = "general",
            body = text,
            raw = text.trimEnd() + "\n"
        )
    }

    /**
     * Tiny YAML mapping parser for top-level scalar fields skills use.
     * Handles key: value, quotes, block scalars (|, >).
     */
    fun parseSimpleYaml(yaml: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val lines = yaml.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i++]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("-") || line.first().isWhitespace()) continue
            val colon = trimmed.indexOf(':')
            if (colon <= 0) continue
            val key = trimmed.substring(0, colon).trim()
            var value = trimmed.substring(colon + 1).trim()
            val continuation = mutableListOf<String>()
            while (i < lines.size && (lines[i].isBlank() || lines[i].first().isWhitespace())) continuation += lines[i++]
            val block = Regex("^([|>])[+-]?\\d?$").find(value)
            if (block != null) {
                val body = continuation.dropLastWhile { it.isBlank() }
                val indent = body.filter { it.isNotBlank() }.minOfOrNull { it.length - it.trimStart().length } ?: 0
                val text = body.map { if (it.isBlank()) "" else it.drop(indent) }
                value = if (block.groupValues[1] == "|") text.joinToString("\n")
                else text.joinToString("\n").split("\n\n").joinToString("\n") { it.replace('\n', ' ') }
            } else if (continuation.any { it.isNotBlank() } && value.isNotEmpty() && value.first() !in "[{") {
                value = (listOf(value) + continuation.map { it.trim() }.filter { it.isNotEmpty() }).joinToString(" ")
            }
            if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
                value = value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\n", " ")
            } else if (value.startsWith("'") && value.endsWith("'") && value.length >= 2) {
                value = value.substring(1, value.length - 1).replace("''", "'")
            }
            if (key.isNotEmpty() && value.isNotEmpty() && key !in out) out[key] = value.trim()
        }
        return out
    }
}
