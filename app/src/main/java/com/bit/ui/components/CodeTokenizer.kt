package com.bit.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString

enum class TokenizerType {
    KEYWORD_CONTROL,
    KEYWORD,
    TYPE_NAME,
    FUNCTION_NAME,
    HTML_TAG,
    ATTRIBUTE_NAME,
    STRING,
    NUMBER,
    COMMENT,
    ANNOTATION,
    OPERATOR,
    PLAIN,
}

data class CodeTokenSpan(
    val start: Int,
    val end: Int,
    val type: TokenizerType,
)

object CodeTokenColors {
    private val DarkControlKeyword = Color(0xFFFF7B72)
    private val DarkKeyword = Color(0xFF79C0FF)
    private val DarkType = Color(0xFFFFA657)
    private val DarkFunction = Color(0xFFD2A8FF)
    private val DarkTag = Color(0xFF7EE787)
    private val DarkAttribute = Color(0xFF79C0FF)
    private val DarkString = Color(0xFFA5D6FF)
    private val DarkNumber = Color(0xFF7EE787)
    private val DarkComment = Color(0xFF8B949E)
    private val DarkAnnotation = Color(0xFFFF9E64)
    private val DarkOperator = Color(0xFFFF7B72)

    private val LightControlKeyword = Color(0xFFCF222E)
    private val LightKeyword = Color(0xFF0550AE)
    private val LightType = Color(0xFF953800)
    private val LightFunction = Color(0xFF8250DF)
    private val LightTag = Color(0xFF116329)
    private val LightAttribute = Color(0xFF0550AE)
    private val LightString = Color(0xFF0A3069)
    private val LightNumber = Color(0xFF1A7F37)
    private val LightComment = Color(0xFF6E7781)
    private val LightAnnotation = Color(0xFFB35900)
    private val LightOperator = Color(0xFFCF222E)

    fun of(type: TokenizerType, dark: Boolean, plain: Color): Color = when (type) {
        TokenizerType.KEYWORD_CONTROL -> if (dark) DarkControlKeyword else LightControlKeyword
        TokenizerType.KEYWORD -> if (dark) DarkKeyword else LightKeyword
        TokenizerType.TYPE_NAME -> if (dark) DarkType else LightType
        TokenizerType.FUNCTION_NAME -> if (dark) DarkFunction else LightFunction
        TokenizerType.HTML_TAG -> if (dark) DarkTag else LightTag
        TokenizerType.ATTRIBUTE_NAME -> if (dark) DarkAttribute else LightAttribute
        TokenizerType.STRING -> if (dark) DarkString else LightString
        TokenizerType.NUMBER -> if (dark) DarkNumber else LightNumber
        TokenizerType.COMMENT -> if (dark) DarkComment else LightComment
        TokenizerType.ANNOTATION -> if (dark) DarkAnnotation else LightAnnotation
        TokenizerType.OPERATOR -> if (dark) DarkOperator else LightOperator
        TokenizerType.PLAIN -> plain
    }

    fun isDarkSurface(surface: Color): Boolean =
        surface.red * 0.299f + surface.green * 0.587f + surface.blue * 0.114f < 0.5f
}

internal class CodeLineCache {
    val lines = object : LinkedHashMap<String, AnnotatedString>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?) = size > 800
    }
}

object CodeTokenizer {

    enum class SyntaxMode {
        KOTLIN_JAVA,
        PYTHON,
        JS_TS,
        HTML_XML,
        JSON,
        CSS,
        SHELL,
    }

    data class LangConfig(
        val mode: SyntaxMode,
        val keywords: Set<String> = emptySet(),
        val controlKeywords: Set<String> = emptySet(),
        val types: Set<String> = emptySet(),
        val lineComment: String = "//",
        val blockCommentStart: String? = null,
        val blockCommentEnd: String? = null,
    )

    private val KotlinLang = LangConfig(
        mode = SyntaxMode.KOTLIN_JAVA,
        controlKeywords = setOf(
            "package", "import", "return", "if", "else", "when", "for", "while", "do",
            "throw", "try", "catch", "finally", "continue", "break",
        ),
        keywords = setOf(
            "class", "interface", "object", "enum", "fun", "val", "var", "data", "sealed", "abstract",
            "open", "override", "private", "protected", "internal", "public", "in", "is", "as", "this",
            "super", "true", "false", "null", "companion", "constructor", "init", "const", "lateinit",
            "by", "suspend", "typealias", "annotation", "inline", "value", "operator", "infix", "yield",
            "final", "static", "extends", "implements", "native", "synchronized", "transient", "volatile",
        ),
        types = setOf(
            "String", "Int", "Long", "Float", "Double", "Boolean", "Char", "Byte", "Short", "Unit", "Any",
            "List", "Map", "Set", "Array", "Sequence", "Pair", "Triple", "Result", "Throwable", "Exception",
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/",
    )

    private val PythonLang = LangConfig(
        mode = SyntaxMode.PYTHON,
        controlKeywords = setOf(
            "import", "from", "as", "return", "if", "elif", "else", "for", "while", "try", "except",
            "finally", "with", "yield", "raise", "pass", "break", "continue",
        ),
        keywords = setOf(
            "def", "class", "in", "is", "not", "and", "or", "True", "False", "None",
            "lambda", "self", "async", "await", "global", "nonlocal", "del", "assert",
        ),
        types = setOf("str", "int", "float", "bool", "list", "dict", "set", "tuple", "bytes", "object", "type", "Optional", "Union", "Any"),
        lineComment = "#",
    )

    private val JsTsLang = LangConfig(
        mode = SyntaxMode.JS_TS,
        controlKeywords = setOf(
            "import", "export", "from", "default", "return", "if", "else", "for", "while", "do",
            "switch", "case", "break", "continue", "throw", "try", "catch", "finally",
        ),
        keywords = setOf(
            "function", "const", "let", "var", "class", "new", "this", "super", "true", "false",
            "null", "undefined", "async", "await", "typeof", "instanceof", "interface", "type",
            "extends", "implements", "public", "private", "protected", "readonly", "static", "as",
            "enum", "namespace", "declare", "abstract", "debugger", "in", "of", "void", "delete",
        ),
        types = setOf("string", "number", "boolean", "any", "void", "never", "unknown", "Promise", "Array", "Record", "Object", "Function", "Symbol", "BigInt"),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/",
    )

    private val HtmlXmlLang = LangConfig(
        mode = SyntaxMode.HTML_XML,
        lineComment = "<!--",
        blockCommentStart = "<!--",
        blockCommentEnd = "-->",
    )

    private val JsonLang = LangConfig(
        mode = SyntaxMode.JSON,
        keywords = setOf("true", "false", "null"),
        lineComment = "",
    )

    private val CssLang = LangConfig(
        mode = SyntaxMode.CSS,
        lineComment = "/*",
        blockCommentStart = "/*",
        blockCommentEnd = "*/",
    )

    private val ShellLang = LangConfig(
        mode = SyntaxMode.SHELL,
        controlKeywords = setOf("if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case", "esac", "return", "exit", "source"),
        keywords = setOf("in", "function", "echo", "export", "local", "alias", "unset", "set", "shift", "sudo", "cd", "mkdir", "rm", "cp", "mv"),
        lineComment = "#",
    )

    fun langForName(name: String): LangConfig? = when (name.trim().lowercase()) {
        "kt", "kts", "kotlin", "java", "scala", "gradle", "groovy" -> KotlinLang
        "py", "pyw", "python", "yml", "yaml" -> PythonLang
        "js", "mjs", "cjs", "jsx", "ts", "tsx", "typescript", "javascript" -> JsTsLang
        "html", "htm", "xml", "svg", "vue", "svelte" -> HtmlXmlLang
        "json", "json5", "jsonc" -> JsonLang
        "css", "scss", "sass", "less" -> CssLang
        "sh", "bash", "zsh", "shell", "console", "toml", "ini", "cfg", "env" -> ShellLang
        else -> null
    }

    fun tokenizeLine(lang: LangConfig, line: String): List<CodeTokenSpan> {
        if (line.isBlank()) return emptyList()
        return when (lang.mode) {
            SyntaxMode.HTML_XML -> tokenizeHtmlXml(lang, line)
            SyntaxMode.JSON -> tokenizeJson(lang, line)
            SyntaxMode.CSS -> tokenizeCss(lang, line)
            else -> tokenizeStandardCode(lang, line)
        }
    }

    private fun tokenizeHtmlXml(lang: LangConfig, line: String): List<CodeTokenSpan> {
        val tokens = mutableListOf<CodeTokenSpan>()
        var i = 0
        val n = line.length
        val commentStart = line.indexOf("<!--")
        if (commentStart >= 0) {
            val commentEnd = line.indexOf("-->", commentStart + 4)
            if (commentEnd >= 0) {
                if (commentStart > 0) tokens += tokenizeHtmlXml(lang, line.substring(0, commentStart))
                tokens += CodeTokenSpan(commentStart, commentEnd + 3, TokenizerType.COMMENT)
                if (commentEnd + 3 < n) {
                    val tailTokens = tokenizeHtmlXml(lang, line.substring(commentEnd + 3))
                    tailTokens.forEach { tokens += it.copy(start = it.start + commentEnd + 3, end = it.end + commentEnd + 3) }
                }
                return tokens
            } else {
                if (commentStart > 0) tokens += tokenizeHtmlXml(lang, line.substring(0, commentStart))
                tokens += CodeTokenSpan(commentStart, n, TokenizerType.COMMENT)
                return tokens
            }
        }

        while (i < n) {
            if (line[i] == '<') {
                val tagStart = i
                i++
                if (i < n && line[i] == '/') i++
                if (i < n && line[i] == '!') {
                    while (i < n && !line[i].isWhitespace() && line[i] != '>') i++
                    tokens += CodeTokenSpan(tagStart, i, TokenizerType.HTML_TAG)
                } else {
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_' || line[i] == ':')) i++
                    tokens += CodeTokenSpan(tagStart, i, TokenizerType.HTML_TAG)
                }
                while (i < n && line[i] != '>') {
                    val c = line[i]
                    when {
                        c == '"' || c == '\'' -> {
                            val strStart = i
                            i++
                            while (i < n && line[i] != c) {
                                if (line[i] == '\\' && i + 1 < n) i += 2 else i++
                            }
                            if (i < n) i++
                            tokens += CodeTokenSpan(strStart, i, TokenizerType.STRING)
                        }
                        c == '=' || c == '/' -> {
                            tokens += CodeTokenSpan(i, i + 1, TokenizerType.OPERATOR)
                            i++
                        }
                        c.isLetterOrDigit() || c == '-' || c == '_' || c == ':' || c == '@' || c == '#' -> {
                            val attrStart = i
                            while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_' || line[i] == ':' || line[i] == '.' || line[i] == '@' || line[i] == '#')) i++
                            tokens += CodeTokenSpan(attrStart, i, TokenizerType.ATTRIBUTE_NAME)
                        }
                        else -> i++
                    }
                }
                if (i < n && line[i] == '>') {
                    tokens += CodeTokenSpan(i, i + 1, TokenizerType.HTML_TAG)
                    i++
                }
            } else {
                val textStart = i
                while (i < n && line[i] != '<') i++
                tokens += CodeTokenSpan(textStart, i, TokenizerType.PLAIN)
            }
        }
        return tokens
    }

    private fun tokenizeJson(lang: LangConfig, line: String): List<CodeTokenSpan> {
        val tokens = mutableListOf<CodeTokenSpan>()
        var i = 0
        val n = line.length
        while (i < n) {
            val c = line[i]
            when {
                c == '"' || c == '\'' -> {
                    val start = i
                    i++
                    while (i < n && line[i] != c) {
                        if (line[i] == '\\' && i + 1 < n) i += 2 else i++
                    }
                    if (i < n) i++
                    var lookAhead = i
                    while (lookAhead < n && line[lookAhead].isWhitespace()) lookAhead++
                    val isKey = lookAhead < n && line[lookAhead] == ':'
                    tokens += CodeTokenSpan(start, i, if (isKey) TokenizerType.ATTRIBUTE_NAME else TokenizerType.STRING)
                }
                c == ':' || c == ',' || c == '{' || c == '}' || c == '[' || c == ']' -> {
                    tokens += CodeTokenSpan(i, i + 1, TokenizerType.OPERATOR)
                    i++
                }
                c.isDigit() || (c == '-' && i + 1 < n && line[i + 1].isDigit()) -> {
                    val start = i
                    i++
                    while (i < n && (line[i].isDigit() || line[i] == '.' || line[i] == 'e' || line[i] == 'E' || line[i] == '+' || line[i] == '-')) i++
                    tokens += CodeTokenSpan(start, i, TokenizerType.NUMBER)
                }
                c.isLetter() -> {
                    val start = i
                    while (i < n && line[i].isLetter()) i++
                    val word = line.substring(start, i)
                    tokens += CodeTokenSpan(start, i, if (word in lang.keywords) TokenizerType.KEYWORD else TokenizerType.PLAIN)
                }
                else -> i++
            }
        }
        return tokens
    }

    private fun tokenizeCss(lang: LangConfig, line: String): List<CodeTokenSpan> {
        val tokens = mutableListOf<CodeTokenSpan>()
        var i = 0
        val n = line.length
        while (i < n) {
            val c = line[i]
            when {
                c == '/' && i + 1 < n && line[i + 1] == '*' -> {
                    val start = i
                    val end = line.indexOf("*/", start + 2)
                    if (end >= 0) {
                        tokens += CodeTokenSpan(start, end + 2, TokenizerType.COMMENT)
                        i = end + 2
                    } else {
                        tokens += CodeTokenSpan(start, n, TokenizerType.COMMENT)
                        i = n
                    }
                }
                c == '"' || c == '\'' -> {
                    val start = i
                    i++
                    while (i < n && line[i] != c) {
                        if (line[i] == '\\' && i + 1 < n) i += 2 else i++
                    }
                    if (i < n) i++
                    tokens += CodeTokenSpan(start, i, TokenizerType.STRING)
                }
                c == '{' || c == '}' || c == ':' || c == ';' || c == ',' -> {
                    tokens += CodeTokenSpan(i, i + 1, TokenizerType.OPERATOR)
                    i++
                }
                c == '#' -> {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-')) i++
                    tokens += CodeTokenSpan(start, i, TokenizerType.NUMBER)
                }
                c.isDigit() -> {
                    val start = i
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '.' || line[i] == '%')) i++
                    tokens += CodeTokenSpan(start, i, TokenizerType.NUMBER)
                }
                c.isLetter() || c == '-' || c == '.' -> {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_')) i++
                    var look = i
                    while (look < n && line[look].isWhitespace()) look++
                    val isProp = look < n && line[look] == ':'
                    tokens += CodeTokenSpan(start, i, if (isProp) TokenizerType.ATTRIBUTE_NAME else TokenizerType.KEYWORD)
                }
                else -> i++
            }
        }
        return tokens
    }

    private fun tokenizeStandardCode(lang: LangConfig, line: String): List<CodeTokenSpan> {
        val tokens = mutableListOf<CodeTokenSpan>()
        if (lang.blockCommentStart != null && lang.blockCommentEnd != null) {
            val cs = line.indexOf(lang.blockCommentStart)
            if (cs >= 0) {
                val ce = line.indexOf(lang.blockCommentEnd, cs + lang.blockCommentStart.length)
                if (ce >= 0) {
                    tokenizeCodeChars(lang, line.substring(0, cs), tokens, 0)
                    tokens += CodeTokenSpan(cs, ce + lang.blockCommentEnd.length, TokenizerType.COMMENT)
                    tokenizeCodeChars(lang, line.substring(ce + lang.blockCommentEnd.length), tokens, ce + lang.blockCommentEnd.length)
                    return tokens
                }
                tokenizeCodeChars(lang, line.substring(0, cs), tokens, 0)
                tokens += CodeTokenSpan(cs, line.length, TokenizerType.COMMENT)
                return tokens
            }
        }
        val lcPos = if (lang.lineComment.isNotEmpty()) line.indexOf(lang.lineComment) else -1
        if (lcPos >= 0) {
            tokenizeCodeChars(lang, line.substring(0, lcPos), tokens, 0)
            tokens += CodeTokenSpan(lcPos, line.length, TokenizerType.COMMENT)
        } else {
            tokenizeCodeChars(lang, line, tokens, 0)
        }
        return tokens
    }

    private fun tokenizeCodeChars(
        lang: LangConfig,
        codePart: String,
        out: MutableList<CodeTokenSpan>,
        offset: Int,
    ) {
        var i = 0
        val n = codePart.length
        while (i < n) {
            val c = codePart[i]
            when {
                c == '"' || c == '\'' || c == '`' -> {
                    val start = i
                    i++
                    while (i < n && codePart[i] != c) {
                        if (codePart[i] == '\\' && i + 1 < n) i += 2 else i++
                    }
                    if (i < n) i++
                    out += CodeTokenSpan(offset + start, offset + i, TokenizerType.STRING)
                }
                c == '@' -> {
                    val start = i
                    i++
                    while (i < n && (codePart[i].isLetterOrDigit() || codePart[i] == '_' || codePart[i] == '.')) i++
                    out += CodeTokenSpan(offset + start, offset + i, TokenizerType.ANNOTATION)
                }
                c.isDigit() -> {
                    val start = i
                    while (i < n && (codePart[i].isLetterOrDigit() || codePart[i] == '.' || codePart[i] == '_')) i++
                    out += CodeTokenSpan(offset + start, offset + i, TokenizerType.NUMBER)
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    val start = i
                    while (i < n && (codePart[i].isLetterOrDigit() || codePart[i] == '_' || codePart[i] == '$')) i++
                    val word = codePart.substring(start, i)
                    var lookAhead = i
                    while (lookAhead < n && codePart[lookAhead].isWhitespace()) lookAhead++
                    val isInvocation = lookAhead < n && codePart[lookAhead] == '('
                    val type = when {
                        word in lang.controlKeywords -> TokenizerType.KEYWORD_CONTROL
                        word in lang.keywords -> TokenizerType.KEYWORD
                        word in lang.types -> TokenizerType.TYPE_NAME
                        isInvocation -> TokenizerType.FUNCTION_NAME
                        word.isNotEmpty() && word[0].isUpperCase() && !word.all { it.isUpperCase() || it == '_' } -> TokenizerType.TYPE_NAME
                        else -> TokenizerType.PLAIN
                    }
                    out += CodeTokenSpan(offset + start, offset + i, type)
                }
                c == '+' || c == '-' || c == '*' || c == '/' || c == '=' || c == '!' ||
                    c == '<' || c == '>' || c == '&' || c == '|' || c == '%' || c == '^' ||
                    c == '?' || c == ':' || c == '.' || c == ',' || c == ';' || c == '(' ||
                    c == ')' || c == '{' || c == '}' || c == '[' || c == ']' -> {
                    out += CodeTokenSpan(offset + i, offset + i + 1, TokenizerType.OPERATOR)
                    i++
                }
                else -> i++
            }
        }
    }
}
