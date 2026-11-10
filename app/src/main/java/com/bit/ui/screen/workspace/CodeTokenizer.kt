/*
 * MIT License
 *
 * Copyright (c) 2026 Sanuu7
 * Ported from AndroidHarness for BIT
 */

package com.bit.ui.screen.workspace

/**
 * Shared lightweight tokenizer for sora-editor language adapter.
 * Produces per-line token spans matching standard modern IDE syntax themes (VS Code / GitHub).
 */
enum class TokenType {
    KEYWORD_CONTROL, // import, package, return, if, else, when, for, while, try, catch
    KEYWORD,         // fun, val, var, class, interface, const, let, def, function
    TYPE_NAME,       // Types, Classes, Interfaces (String, Int, User, Promise, etc)
    FUNCTION_NAME,   // Function declarations and invocations (myFunc(...))
    HTML_TAG,        // HTML/XML tags (<html, <div, <meta, </title>, <!DOCTYPE)
    ATTRIBUTE_NAME,  // HTML attributes, JSON keys, CSS properties (charset, name, href, "key":)
    STRING,          // String literals ("hello", 'world', `template`)
    NUMBER,          // Numbers (123, 0xFF, 3.14f, 100px)
    COMMENT,         // Line and block comments (//, #, /* */, <!-- -->)
    ANNOTATION,      // Annotations and decorators (@Composable, @Override, @decorator)
    OPERATOR,        // Operators and punctuation (+, -, *, /, =, ==, !=, ->, <, >, :)
    PLAIN,           // Regular text, variables, whitespace
}

data class Token(
    /** Column where the token starts (inclusive). */
    val start: Int,
    /** Column just past the token's last character. */
    val end: Int,
    val type: TokenType,
)

object CodeTokenizer {

    enum class SyntaxMode {
        KOTLIN_JAVA,
        PYTHON,
        JS_TS,
        CPP,
        HTML_XML,
        JSON,
        CSS,
        SHELL,
        GENERIC,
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
        lineComment = "//", blockCommentStart = "/*", blockCommentEnd = "*/",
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
        lineComment = "//", blockCommentStart = "/*", blockCommentEnd = "*/",
    )

    private val CppLang = LangConfig(
        mode = SyntaxMode.CPP,
        controlKeywords = setOf(
            "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue",
            "return", "goto", "try", "catch", "throw",
        ),
        keywords = setOf(
            "class", "struct", "union", "enum", "public", "private", "protected", "virtual", "override",
            "template", "typename", "constexpr", "const", "static", "inline", "extern", "explicit",
            "friend", "namespace", "using", "new", "delete", "this", "nullptr", "true", "false",
            "sizeof", "decltype", "auto", "typedef", "operator", "volatile", "mutable",
        ),
        types = setOf(
            "int", "long", "short", "char", "float", "double", "bool", "void", "size_t",
            "uint8_t", "uint16_t", "uint32_t", "uint64_t", "int8_t", "int16_t", "int32_t", "int64_t",
            "string", "vector", "map", "set", "pair", "unique_ptr", "shared_ptr", "weak_ptr",
        ),
        lineComment = "//", blockCommentStart = "/*", blockCommentEnd = "*/",
    )

    private val HtmlXmlLang = LangConfig(
        mode = SyntaxMode.HTML_XML,
        lineComment = "<!--", blockCommentStart = "<!--", blockCommentEnd = "-->",
    )

    private val JsonLang = LangConfig(
        mode = SyntaxMode.JSON,
        keywords = setOf("true", "false", "null"),
        lineComment = "",
    )

    private val CssLang = LangConfig(
        mode = SyntaxMode.CSS,
        lineComment = "/*", blockCommentStart = "/*", blockCommentEnd = "*/",
    )

    private val ShellLang = LangConfig(
        mode = SyntaxMode.SHELL,
        controlKeywords = setOf("if", "then", "else", "elif", "fi", "for", "while", "do", "done", "case", "esac", "return", "exit", "source"),
        keywords = setOf("in", "function", "echo", "export", "local", "alias", "unset", "set", "shift", "sudo", "cd", "mkdir", "rm", "cp", "mv"),
        lineComment = "#",
    )

    fun langFor(path: String): LangConfig {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".kt") || lower.endsWith(".kts") || lower.endsWith(".java") || lower.endsWith(".scala") || lower.endsWith(".gradle") || lower.endsWith(".groovy") -> KotlinLang
            lower.endsWith(".py") || lower.endsWith(".pyw") || lower.endsWith(".yml") || lower.endsWith(".yaml") -> PythonLang
            lower.endsWith(".js") || lower.endsWith(".ts") || lower.endsWith(".jsx") || lower.endsWith(".tsx") || lower.endsWith(".mjs") || lower.endsWith(".cjs") -> JsTsLang
            lower.endsWith(".c") || lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".cxx") || lower.endsWith(".h") || lower.endsWith(".hpp") -> CppLang
            lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xml") || lower.endsWith(".svg") || lower.endsWith(".vue") || lower.endsWith(".svelte") -> HtmlXmlLang
            lower.endsWith(".json") || lower.endsWith(".json5") || lower.endsWith(".jsonc") -> JsonLang
            lower.endsWith(".css") || lower.endsWith(".scss") || lower.endsWith(".sass") || lower.endsWith(".less") -> CssLang
            lower.endsWith(".sh") || lower.endsWith(".bash") || lower.endsWith(".zsh") || lower.endsWith(".toml") || lower.endsWith(".ini") || lower.endsWith(".cfg") || lower.endsWith(".env") -> ShellLang
            else -> KotlinLang
        }
    }

    fun tokenizeLine(lang: LangConfig, line: String): List<Token> {
        if (line.isBlank()) return emptyList()
        return when (lang.mode) {
            SyntaxMode.HTML_XML -> tokenizeHtmlXml(lang, line)
            SyntaxMode.JSON -> tokenizeJson(lang, line)
            SyntaxMode.CSS -> tokenizeCss(lang, line)
            else -> tokenizeStandardCode(lang, line)
        }
    }

    private fun tokenizeHtmlXml(lang: LangConfig, line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        val n = line.length

        val commentStart = line.indexOf("<!--")
        if (commentStart >= 0) {
            val commentEnd = line.indexOf("-->", commentStart + 4)
            if (commentEnd >= 0) {
                if (commentStart > 0) {
                    tokens += tokenizeHtmlXml(lang, line.substring(0, commentStart))
                }
                tokens += Token(commentStart, commentEnd + 3, TokenType.COMMENT)
                if (commentEnd + 3 < n) {
                    val tailTokens = tokenizeHtmlXml(lang, line.substring(commentEnd + 3))
                    tailTokens.forEach { tokens += it.copy(start = it.start + commentEnd + 3, end = it.end + commentEnd + 3) }
                }
                return tokens
            } else {
                if (commentStart > 0) {
                    tokens += tokenizeHtmlXml(lang, line.substring(0, commentStart))
                }
                tokens += Token(commentStart, n, TokenType.COMMENT)
                return tokens
            }
        }

        while (i < n) {
            if (line[i] == '<') {
                val tagStart = i
                i++
                val isClosing = i < n && line[i] == '/'
                if (isClosing) i++
                val isDocType = i < n && line[i] == '!'
                if (isDocType) {
                    while (i < n && !line[i].isWhitespace() && line[i] != '>') i++
                    tokens += Token(tagStart, i, TokenType.HTML_TAG)
                } else {
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_' || line[i] == ':')) i++
                    tokens += Token(tagStart, i, TokenType.HTML_TAG)
                }

                while (i < n && line[i] != '>') {
                    val c = line[i]
                    when {
                        c == '"' || c == '\'' -> {
                            val strStart = i
                            val quote = c
                            i++
                            while (i < n && line[i] != quote) {
                                if (line[i] == '\\' && i + 1 < n) i++
                                i++
                            }
                            if (i < n && line[i] == quote) i++
                            tokens += Token(strStart, i, TokenType.STRING)
                        }
                        c.isLetter() || c == '-' || c == '_' -> {
                            val attrStart = i
                            while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_' || line[i] == ':')) i++
                            tokens += Token(attrStart, i, TokenType.ATTRIBUTE_NAME)
                        }
                        c == '=' -> {
                            tokens += Token(i, i + 1, TokenType.OPERATOR)
                            i++
                        }
                        else -> i++
                    }
                }
                if (i < n && line[i] == '>') {
                    tokens += Token(i, i + 1, TokenType.HTML_TAG)
                    i++
                }
            } else {
                i++
            }
        }
        return tokens
    }

    private fun tokenizeJson(lang: LangConfig, line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        val n = line.length

        while (i < n) {
            val c = line[i]
            when {
                c.isWhitespace() -> i++
                c == '"' -> {
                    val strStart = i
                    i++
                    while (i < n && line[i] != '"') {
                        if (line[i] == '\\' && i + 1 < n) i++
                        i++
                    }
                    if (i < n && line[i] == '"') i++
                    var k = i
                    while (k < n && line[k].isWhitespace()) k++
                    val isKey = k < n && line[k] == ':'
                    tokens += Token(strStart, i, if (isKey) TokenType.ATTRIBUTE_NAME else TokenType.STRING)
                }
                c.isDigit() || (c == '-' && i + 1 < n && line[i + 1].isDigit()) -> {
                    val numStart = i
                    i++
                    while (i < n && (line[i].isDigit() || line[i] in ".eE+-")) i++
                    tokens += Token(numStart, i, TokenType.NUMBER)
                }
                c.isLetter() -> {
                    val wordStart = i
                    while (i < n && line[i].isLetter()) i++
                    val word = line.substring(wordStart, i)
                    if (word in lang.keywords) {
                        tokens += Token(wordStart, i, TokenType.KEYWORD)
                    }
                }
                c in "{}[],:" -> {
                    tokens += Token(i, i + 1, TokenType.OPERATOR)
                    i++
                }
                else -> i++
            }
        }
        return tokens
    }

    private fun tokenizeCss(lang: LangConfig, line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        val n = line.length

        while (i < n) {
            val c = line[i]
            when {
                c == '/' && i + 1 < n && line[i + 1] == '*' -> {
                    val end = line.indexOf("*/", i + 2)
                    val commentEnd = if (end >= 0) end + 2 else n
                    tokens += Token(i, commentEnd, TokenType.COMMENT)
                    i = commentEnd
                }
                c == '"' || c == '\'' -> {
                    val strStart = i
                    val quote = c
                    i++
                    while (i < n && line[i] != quote) {
                        if (line[i] == '\\' && i + 1 < n) i++
                        i++
                    }
                    if (i < n && line[i] == quote) i++
                    tokens += Token(strStart, i, TokenType.STRING)
                }
                c == '#' || c == '.' -> {
                    val selStart = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-' || line[i] == '_')) i++
                    tokens += Token(selStart, i, TokenType.FUNCTION_NAME)
                }
                c.isLetter() -> {
                    val wordStart = i
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '-')) i++
                    val word = line.substring(wordStart, i)
                    var k = i
                    while (k < n && line[k].isWhitespace()) k++
                    val isProp = k < n && line[k] == ':'
                    if (isProp) {
                        tokens += Token(wordStart, i, TokenType.ATTRIBUTE_NAME)
                    } else {
                        tokens += Token(wordStart, i, TokenType.KEYWORD)
                    }
                }
                c.isDigit() -> {
                    val numStart = i
                    while (i < n && (line[i].isDigit() || line[i] == '.' || line[i].isLetter() || line[i] == '%')) i++
                    tokens += Token(numStart, i, TokenType.NUMBER)
                }
                else -> i++
            }
        }
        return tokens
    }

    private fun tokenizeStandardCode(lang: LangConfig, line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        val n = line.length

        while (i < n) {
            val c = line[i]

            if (lang.lineComment.isNotEmpty() && line.startsWith(lang.lineComment, i)) {
                tokens += Token(i, n, TokenType.COMMENT)
                break
            }

            if (lang.blockCommentStart != null && line.startsWith(lang.blockCommentStart, i)) {
                val end = lang.blockCommentEnd?.let { line.indexOf(it, i + lang.blockCommentStart.length) } ?: -1
                val commentEnd = if (end >= 0) end + (lang.blockCommentEnd?.length ?: 0) else n
                tokens += Token(i, commentEnd, TokenType.COMMENT)
                i = commentEnd
                continue
            }

            when {
                c.isWhitespace() -> i++
                c == '"' || c == '\'' || c == '`' -> {
                    val strStart = i
                    val quote = c
                    i++
                    while (i < n && line[i] != quote) {
                        if (line[i] == '\\' && i + 1 < n) i++
                        i++
                    }
                    if (i < n && line[i] == quote) i++
                    tokens += Token(strStart, i, TokenType.STRING)
                }
                c == '@' -> {
                    val annStart = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_')) i++
                    tokens += Token(annStart, i, TokenType.ANNOTATION)
                }
                c.isDigit() -> {
                    val numStart = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '.' || line[i] == '_')) i++
                    tokens += Token(numStart, i, TokenType.NUMBER)
                }
                c.isLetter() || c == '_' -> {
                    val wordStart = i
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_')) i++
                    val word = line.substring(wordStart, i)

                    var k = i
                    while (k < n && line[k].isWhitespace()) k++
                    val isInvocation = k < n && line[k] == '('

                    when {
                        word in lang.controlKeywords -> tokens += Token(wordStart, i, TokenType.KEYWORD_CONTROL)
                        word in lang.keywords -> tokens += Token(wordStart, i, TokenType.KEYWORD)
                        word in lang.types -> tokens += Token(wordStart, i, TokenType.TYPE_NAME)
                        word[0].isUpperCase() -> tokens += Token(wordStart, i, TokenType.TYPE_NAME)
                        isInvocation -> tokens += Token(wordStart, i, TokenType.FUNCTION_NAME)
                    }
                }
                c in "+-*/=<>!&|^~?:%." -> {
                    val opStart = i
                    while (i < n && line[i] in "+-*/=<>!&|^~?:%.") i++
                    tokens += Token(opStart, i, TokenType.OPERATOR)
                }
                else -> i++
            }
        }
        return tokens
    }
}
