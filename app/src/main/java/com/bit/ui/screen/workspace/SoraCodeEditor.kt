/*
 * MIT License
 *
 * Copyright (c) 2026 Sanuu7
 * Ported from AndroidHarness for BIT
 */

package com.bit.ui.screen.workspace

import android.graphics.Typeface
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.TextSizeChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * Compose wrapper for Sora CodeEditor with syntax highlighting, gutter line numbers,
 * undo/redo, pinch-to-zoom, and Material 3 theme integration.
 */
@Composable
fun SoraCodeEditor(
    path: String,
    initialText: String,
    modifier: Modifier = Modifier,
    editable: Boolean = true,
    wordwrap: Boolean = false,
    fontSize: Float = 14f,
    onTextChanged: ((String) -> Unit)? = null,
    onFontSizeChanged: ((Float) -> Unit)? = null,
    onEditorReady: ((CodeEditor) -> Unit)? = null,
) {
    val colorScheme = MaterialTheme.colorScheme

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            CodeEditor(ctx).apply {
                typefaceText = Typeface.MONOSPACE
                typefaceLineNumber = Typeface.MONOSPACE
                val density = ctx.resources.displayMetrics.scaledDensity
                setTextSize(fontSize)
                // Pinch to zoom bounds: 12sp to 20sp
                setScaleTextSizes(12f * density, 20f * density)
                isLineNumberEnabled = true
                isHighlightCurrentLine = true
                isEditable = editable
                setWordwrap(wordwrap)
                setEditorLanguage(BasicCodeLanguage(path))
                applyEditorTheme(this, colorScheme)

                setText(initialText)

                subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                    onTextChanged?.invoke(text.toString())
                }

                subscribeEvent(TextSizeChangeEvent::class.java) { event, _ ->
                    val newSp = (event.newTextSize / density).coerceIn(12f, 20f)
                    onFontSizeChanged?.invoke(newSp)
                }

                onEditorReady?.invoke(this)
            }
        },
        update = { editor ->
            applyEditorTheme(editor, colorScheme)
            if (editor.isWordwrap != wordwrap) {
                editor.setWordwrap(wordwrap)
            }
            if (editor.isEditable != editable) {
                editor.isEditable = editable
            }
            val density = editor.context.resources.displayMetrics.scaledDensity
            if (kotlin.math.abs(editor.textSizePx - (fontSize * density)) > 0.5f) {
                editor.setTextSize(fontSize)
            }
        },
        onRelease = { editor ->
            editor.release()
        }
    )
}

/**
 * Maps Material 3 theme palette onto Sora Editor color scheme slots.
 */
fun applyEditorTheme(ed: CodeEditor, scheme: ColorScheme) {
    val cs = ed.colorScheme
    val isDark = CodeTokenColors.isDarkSurface(scheme.surface)
    fun set(slot: Int, color: androidx.compose.ui.graphics.Color) = cs.setColor(slot, color.toArgb())
    fun token(type: TokenType) = CodeTokenColors.of(type, isDark, scheme.onSurface)

    set(EditorColorScheme.WHOLE_BACKGROUND, scheme.surface)
    set(EditorColorScheme.LINE_NUMBER_BACKGROUND, scheme.surfaceContainerLowest)
    set(EditorColorScheme.LINE_NUMBER, scheme.outline.copy(alpha = 0.55f))
    set(EditorColorScheme.LINE_NUMBER_CURRENT, scheme.primary)
    set(EditorColorScheme.TEXT_NORMAL, scheme.onSurface)
    set(EditorColorScheme.SELECTION_INSERT, scheme.primary.copy(alpha = 0.35f))
    set(EditorColorScheme.SELECTION_HANDLE, scheme.primary)
    set(EditorColorScheme.CURRENT_LINE, scheme.surfaceContainerHigh.copy(alpha = 0.45f))

    set(EditorColorScheme.HTML_TAG, token(TokenType.HTML_TAG))
    set(EditorColorScheme.IDENTIFIER_VAR, token(TokenType.ATTRIBUTE_NAME))
    set(EditorColorScheme.ATTRIBUTE_NAME, token(TokenType.KEYWORD_CONTROL))
    set(EditorColorScheme.KEYWORD, token(TokenType.KEYWORD))
    set(EditorColorScheme.IDENTIFIER_NAME, token(TokenType.TYPE_NAME))
    set(EditorColorScheme.FUNCTION_NAME, token(TokenType.FUNCTION_NAME))
    set(EditorColorScheme.LITERAL, token(TokenType.STRING))
    set(EditorColorScheme.ATTRIBUTE_VALUE, token(TokenType.NUMBER))
    set(EditorColorScheme.COMMENT, token(TokenType.COMMENT))
    set(EditorColorScheme.ANNOTATION, token(TokenType.ANNOTATION))
    set(EditorColorScheme.OPERATOR, token(TokenType.OPERATOR))
}
