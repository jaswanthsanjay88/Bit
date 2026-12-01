package com.bit.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.bit.ui.theme.LocalAppearancePrefs
import java.io.File

/**
 * Renders the user's private BIT Canvas backdrop image (dimmed and blurred per [LocalAppearancePrefs])
 * behind Chat and Code screens, falling back cleanly to [MaterialTheme.colorScheme.surface].
 */
@Composable
fun CanvasBackdropLayer(modifier: Modifier = Modifier) {
    val prefs = LocalAppearancePrefs.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val path = prefs.canvasPath
    val hasFile = remember(path) {
        !path.isNullOrBlank() && File(path).exists()
    }

    Box(modifier = modifier.background(surfaceColor)) {
        if (hasFile && path != null) {
            val blurMod = if (prefs.canvasBlurDp > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(prefs.canvasBlurDp.dp)
            } else {
                Modifier
            }
            AsyncImage(
                model = File(path),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurMod)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surfaceColor.copy(alpha = prefs.canvasDim.coerceIn(0f, 0.85f)))
            )
        }
    }
}
