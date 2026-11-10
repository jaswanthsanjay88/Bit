package com.bit.ui.splash

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.bit.ui.bitbot.BitInk

/**
 * Sovereign BIT Opening Splash Screen:
 * Iconic center Bit wink on pure ink black `#0F0F12` with seamless handoff to Onboarding or Chat.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun BitSplashScreen(
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    targetDestination: String?,
    onFinish: (String) -> Unit = {}
) {
    var animationFinished by remember { mutableStateOf(false) }

    LaunchedEffect(targetDestination, animationFinished) {
        if (animationFinished && targetDestination != null) {
            onFinish(targetDestination)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BitInk),
        contentAlignment = Alignment.Center
    ) {
        BitSplash(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            onFinished = {
                animationFinished = true
            }
        )
    }
}
