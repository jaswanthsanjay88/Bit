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
        val background = Color(0xFF120F0E)
        val card = Color(0xFF181715)
        val raised = Color(0xFF211E1A)
        val tile = Color(0xFF211E1A)
        val glyph = Color(0xFFB8AE9D)
        val separator = Color(0xFF2A2520)
        val textPrimary = Color(0xFFEDE9E2)
        val textSecondary = Color(0xFF8F8B81)
        val textTertiary = Color(0xFF5E5A52)

        // Status: success = moss green; failure = soft red; warning = amber
        val success = Color(0xFF9BCF6B)
        val failure = Color(0xFFF87171)
        val warning = Color(0xFFE4A65A)
    }

    object Light {
        val background = Color(0xFFF7F3EC)
        val card = Color(0xFFFFFDF8)
        val raised = Color(0xFFEDE6DA)
        val tile = Color(0xFFEDE6DA)
        val glyph = Color(0xFF6B6459)
        val separator = Color(0xFFD8CFC0)
        val textPrimary = Color(0xFF1D1A15)
        val textSecondary = Color(0xFF6B6459)
        val textTertiary = Color(0xFFA69B8B)

        val success = Color(0xFF4D7A2E)
        val failure = Color(0xFFDC2626)
        val warning = Color(0xFFA8641B)
    }

    val background: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.background else Light.background

    val card: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.card else Light.card

    val raised: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.raised else Light.raised

    val tile: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.tile else Light.tile

    val glyph: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.glyph else Light.glyph

    val separator: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.separator else Light.separator

    val textPrimary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.textPrimary else Light.textPrimary

    val textSecondary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.textSecondary else Light.textSecondary

    val textTertiary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.textTertiary else Light.textTertiary

    val success: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.success else Light.success

    val failure: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.failure else Light.failure

    val warning: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Dark.warning else Light.warning

    val hairline: Dp = 1.dp
    const val hairlineAlpha: Float = 0.45f

    // iOS Sheet, Segmented Control & Inset Grouped Card Tokens
    val sheetSurface: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) {
            Color(0xFF1C1C1E).copy(alpha = 0.98f)
        } else {
            Color(0xFFF2F2F7).copy(alpha = 0.98f)
        }

    val sheetTopHighlight: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.60f)

    val sheetScrim: Color = Color.Black.copy(alpha = 0.42f)

    val grabber: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color.White.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.22f)

    val segmentedTrack: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)

    val segmentedThumb: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF636366) else Color.White

    val groupedCard: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF2C2C2E) else Color.White

    val sheetRaised: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF636366) else Color.White

    val sheetSeparator: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF3A3A3C) else Color(0xFFD1D1D6)

    val sheetSecondary: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF98989F) else Color(0xFF6C6C70)

    val sheetSwitchOn: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color(0xFF30D158) else Color(0xFF34C759)

    val rowPress: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    val neutralTagFill: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    val hairlineDivider: Color
        @Composable
        @ReadOnlyComposable
        get() = if (LocalDarkMode.current) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)

    // Shapes: 12dp radius tokens
    val cardShape = RoundedCornerShape(12.dp)
    val tileShape = RoundedCornerShape(8.dp)
    val summaryShape = RoundedCornerShape(12.dp)
    val pillShape = RoundedCornerShape(12.dp)

    val tileSize: Dp = 29.dp
    val tileInset: Dp = 41.dp // 29dp tile + 12dp spacing

    // Neutral monochrome tile: all categories use neutral tile color
    @Composable
    @ReadOnlyComposable
    fun categoryTint(name: String): Color {
        return tile
    }

    // Motion: 150–220ms, one easing curve (FastOutSlowInEasing)
    object Motion {
        val smooth: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 400f)
        val snappy: SpringSpec<Float> = spring(dampingRatio = 0.88f, stiffness = 520f)
        val scaleDone: SpringSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 600f) // 150ms scale spring
        val spatial: SpringSpec<androidx.compose.ui.unit.IntSize> = spring(dampingRatio = 0.88f, stiffness = 520f)
        val fade: TweenSpec<Float> = tween(durationMillis = 180, easing = FastOutSlowInEasing)
        val intFade: TweenSpec<Int> = tween(durationMillis = 180, easing = FastOutSlowInEasing)
        const val staggerDelayMs: Int = 40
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
