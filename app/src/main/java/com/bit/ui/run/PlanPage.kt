package com.bit.ui.run

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bit.ui.components.MarkdownText
import com.bit.ui.icons.TnIcons
import com.bit.ui.theme.BitPresetThemes
import com.bit.ui.theme.BitTheme
import kotlinx.collections.immutable.persistentListOf

/**
 * Floating "Plan Ready" card sitting directly above the composer when a plan has been generated
 * in Plan mode. Clicking the card opens [PlanPageDialog]; clicking Build starts execution.
 */
@Composable
fun PlanReadyCard(
    plan: PlanUiState,
    onOpenPlan: () -> Unit,
    onBuildClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onOpenPlan,
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (com.bit.ui.theme.LocalAvatarPrefs.current.showWhileWorking) {
                com.bit.ui.bitbot.CustomizableBitAvatar(
                    expression = com.bit.ui.bitbot.BitExpression.WaitingForYou,
                    size = 24.dp
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (plan.version > 1) "Plan Ready · v${plan.version}" else "Plan Ready",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = plan.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onBuildClick,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Build",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

/**
 * Full-screen Plan inspection page opened from [PlanCreated] stream line or [PlanReadyCard].
 * Renders plan markdown with version selector (when revised) and bottom bar pinned above navigation inset:
 * text button `Revise` and filled `Build` button.
 */
@Composable
fun PlanPageDialog(
    plan: PlanUiState,
    onRevise: () -> Unit,
    onBuild: () -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var selectedVersion by remember(plan.id, plan.version) { mutableIntStateOf(plan.version) }
    var showVersionsMenu by remember { mutableStateOf(false) }

    val displayedTitle = remember(plan, selectedVersion) {
        if (selectedVersion == plan.version) plan.title
        else plan.previousVersions.firstOrNull { it.version == selectedVersion }?.title ?: plan.title
    }
    val displayedBody = remember(plan, selectedVersion) {
        if (selectedVersion == plan.version) plan.markdownBody
        else plan.previousVersions.firstOrNull { it.version == selectedVersion }?.markdownBody ?: plan.markdownBody
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = scheme.surface
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxSize()
                ) {
                    // Header: floating back button + plan title + optional version selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = onDismiss,
                            shape = CircleShape,
                            color = scheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, scheme.outlineVariant),
                            modifier = Modifier
                                .size(48.dp)
                                .semantics { contentDescription = "Back" }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = TnIcons.ChevronLeft,
                                    contentDescription = null,
                                    tint = scheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Text(
                            text = displayedTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        if (plan.previousVersions.isNotEmpty()) {
                            Box {
                                TextButton(
                                    onClick = { showVersionsMenu = true },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = "Versions (v$selectedVersion)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = scheme.primary
                                    )
                                }
                                DropdownMenu(
                                    expanded = showVersionsMenu,
                                    onDismissRequest = { showVersionsMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("v${plan.version} (Current)") },
                                        onClick = {
                                            selectedVersion = plan.version
                                            showVersionsMenu = false
                                        }
                                    )
                                    plan.previousVersions.sortedByDescending { it.version }.forEach { snap ->
                                        DropdownMenuItem(
                                            text = { Text("v${snap.version} · ${snap.title.take(28)}") },
                                            onClick = {
                                                selectedVersion = snap.version
                                                showVersionsMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Markdown body with fading scroll edge
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                val fadePx = 28.dp.toPx().coerceAtMost(size.height * 0.12f)
                                if (fadePx > 0f) {
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            1f to Color.Black,
                                            startY = 0f,
                                            endY = fadePx
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            }
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        MarkdownText(text = displayedBody)
                    }

                    // Bottom action bar pinned above navigation inset
                    HorizontalDivider(color = scheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onRevise,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = "Revise",
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface
                            )
                        }

                        Button(
                            onClick = onBuild,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = scheme.primary,
                                contentColor = scheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = "Build",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

private val SamplePlan = PlanUiState(
    id = "plan_sample",
    title = "Rebuild weather app with canvas storms and sound cues",
    markdownBody = """
        ## Overview
        Create an atmospheric weather canvas with interactive location switching and minimal telemetry.

        ## Steps
        1. **Weather data model**: Map forecast conditions into clean M3 UI states.
        2. **Storm canvas**: Draw rain streaks and lightning flashes on offscreen layer.
        3. **Verify**: Run unit tests and screenshot layout at 360dp and 840dp.
    """.trimIndent(),
    version = 2,
    isPlanReady = true,
    previousVersions = persistentListOf(
        PlanVersionSnapshot(
            version = 1,
            title = "Initial weather app outline",
            markdownBody = "## Overview\nSimple forecast list with icons."
        )
    )
)

@Preview(name = "PlanReady Light", showBackground = true, widthDp = 360)
@Composable
private fun PlanReadyLightPreview() {
    BitTheme(darkTheme = false, dynamicColor = false, colorSchemeOverride = findBitPresetTheme("bit_default").lightScheme) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            PlanReadyCard(
                plan = SamplePlan,
                onOpenPlan = {},
                onBuildClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "PlanReady Dark", showBackground = true, widthDp = 360)
@Composable
private fun PlanReadyDarkPreview() {
    BitTheme(darkTheme = true, dynamicColor = false, colorSchemeOverride = BitPresetThemes.first().darkScheme) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            PlanReadyCard(
                plan = SamplePlan,
                onOpenPlan = {},
                onBuildClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

private fun findBitPresetTheme(id: String) =
    BitPresetThemes.firstOrNull { it.id == id } ?: BitPresetThemes.first()
