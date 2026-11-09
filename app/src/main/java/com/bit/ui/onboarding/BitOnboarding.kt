package com.bit.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun BitOnboarding(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    OnboardingScreen(
        onFinished = onFinished,
        modifier = modifier
    )
}
