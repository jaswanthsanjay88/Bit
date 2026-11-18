package com.bit.ui.files

import androidx.compose.ui.graphics.Color

/**
 * TokenType classification for the lightweight syntax tokenizer.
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

/**
 * The GitHub-flavoured token palette, shared by the file editor and code preview blocks.
 */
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

    /** [plain] is what unhighlighted text uses, normally the theme's onSurface. */
    fun of(type: TokenType, dark: Boolean, plain: Color): Color = when (type) {
        TokenType.KEYWORD_CONTROL -> if (dark) DarkControlKeyword else LightControlKeyword
        TokenType.KEYWORD -> if (dark) DarkKeyword else LightKeyword
        TokenType.TYPE_NAME -> if (dark) DarkType else LightType
        TokenType.FUNCTION_NAME -> if (dark) DarkFunction else LightFunction
        TokenType.HTML_TAG -> if (dark) DarkTag else LightTag
        TokenType.ATTRIBUTE_NAME -> if (dark) DarkAttribute else LightAttribute
        TokenType.STRING -> if (dark) DarkString else LightString
        TokenType.NUMBER -> if (dark) DarkNumber else LightNumber
        TokenType.COMMENT -> if (dark) DarkComment else LightComment
        TokenType.ANNOTATION -> if (dark) DarkAnnotation else LightAnnotation
        TokenType.OPERATOR -> if (dark) DarkOperator else LightOperator
        TokenType.PLAIN -> plain
    }

    /**
     * Whether [scheme surface] is a dark surface, using the standard perceptual luminance test.
     */
    fun isDarkSurface(surface: Color): Boolean =
        surface.red * 0.299f + surface.green * 0.587f + surface.blue * 0.114f < 0.5f
}
