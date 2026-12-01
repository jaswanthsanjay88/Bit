package com.bit.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Material Design 3 Canonical 4 dp Spacing Scale for BIT.
 * Use these tokens instead of ad-hoc raw dp values.
 */
object Spacing {
    @Deprecated("Prefer 4 dp scale (xs = 4.dp)", ReplaceWith("xs"))
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val smMd: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 24.dp
    val xl: Dp = 32.dp
    val xxl: Dp = 48.dp
    val screen: Dp = 20.dp
}
