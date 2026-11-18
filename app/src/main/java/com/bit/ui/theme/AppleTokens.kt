/*
 * Copyright (c) 2026 BIT Project. All rights reserved.
 * Licensed under the Apache License, Version 2.0.
 */

package com.bit.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Apple-style neutral monochrome design tokens for chat cards, tool presentation, and work receipts.
 * iOS "grouped" surface aesthetic: flat cards with 0.5dp hairlines, 16-20dp corners, 8dp tiles,
 * neutral monochrome palette (no blue/green tinted tiles; soft red #FF6B6B only on failure).
 */
object AppleTokens {

    object Dark {
        val background = Color(0xFF121212)
        val card = Color(0xFF1C1C1E)
        val raised = Color(0xFF2C2C2E)
        val tile = Color(0xFF2C2C2E)
        val glyph = Color(0xFFAEAEB2)
        val separator = Color(0xFF38383A)
        val textPrimary = Color(0xFFF2F2F7)
        val textSecondary = Color(0xFF98989F)
        val textTertiary = Color(0xFF48484A)

        // Status: success = neutral grey check; failure = soft red #FF6B6B (the ONLY color)
        val success = Color(0xFFAEAEB2)
        val failure = Color(0xFFFF6B6B)
    }

    object Light {
        val background = Color(0xFFF2F2F7)
        val card = Color(0xFFFFFFFF)
        val raised = Color(0xFFE5E5EA)
        val tile = Color(0xFFE5E5EA)
        val glyph = Color(0xFF636366)
        val separator = Color(0xFFC6C6C8)
        val textPrimary = Color(0xFF000000)
        val textSecondary = Color(0xFF636366)
        val textTertiary = Color(0xFFC7C7CC)

        val success = Color(0xFF636366)
        val failure = Color(0xFFFF6B6B)
    }

    val background: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.background else Light.background

    val card: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.card else Light.card

    val raised: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.raised else Light.raised

    val tile: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.tile else Light.tile

    val glyph: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.glyph else Light.glyph

    val separator: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.separator else Light.separator

    val textPrimary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.textPrimary else Light.textPrimary

    val textSecondary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.textSecondary else Light.textSecondary

    val textTertiary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.textTertiary else Light.textTertiary

    val success: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.success else Light.success

    val failure: Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) Dark.failure else Light.failure

    val hairline: Dp = 0.5.dp
    const val hairlineAlpha: Float = 0.35f

    // Shapes
    val cardShape = RoundedCornerShape(18.dp)
    val tileShape = RoundedCornerShape(8.dp)
    val summaryShape = RoundedCornerShape(16.dp)
    val pillShape = RoundedCornerShape(50)

    val tileSize: Dp = 29.dp
    val tileInset: Dp = 41.dp // 29dp tile + 12dp spacing

    // Neutral monochrome tile: all categories use neutral tile color
    @Composable
    @ReadOnlyComposable
    fun categoryTint(name: String): Color {
        return tile
    }

    // Motion
    object Motion {
        val smooth: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 220f)
        val snappy: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 520f)
        val spatial: SpringSpec<androidx.compose.ui.unit.IntSize> = spring(dampingRatio = 0.88f, stiffness = 520f)
        val fade: TweenSpec<Float> = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        val intFade: TweenSpec<Int> = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        const val staggerDelayMs: Int = 25
    }

    // Typography
    object Typography {
        val rowTitle = TextStyle(
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        )

        val rowDetail = TextStyle(
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-0.1).sp
        )

        val tabularCounter = TextStyle(
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        )

        val monoCode = TextStyle(
            fontSize = 12.5.sp,
            fontFamily = FontFamily.Monospace,
            lineHeight = 17.sp
        )
    }
}
