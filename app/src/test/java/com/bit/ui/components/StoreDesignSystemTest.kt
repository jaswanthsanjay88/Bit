package com.bit.ui.components

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bit.models.data.ModelType
import com.bit.models.enums.ProviderType
import com.bit.service.ModelDownloadService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreDesignSystemTest {

    @Test
    fun `computeDockMetrics obeys 16dp phone side margin and 480dp wide clamp`() {
        val phone = computeDockMetrics(containerWidthDp = 390f, itemCount = 4)
        assertEquals(358f, phone.dockWidthDp, 0.01f)
        assertTrue(phone.baseLensWidthDp in 84f..112f)
        assertEquals(56f, phone.lensHeightDp, 0.01f)

        val tablet = computeDockMetrics(containerWidthDp = 840f, itemCount = 4)
        assertEquals(480f, tablet.dockWidthDp, 0.01f)
        assertTrue(tablet.baseLensWidthDp in 84f..112f)

        val medium = computeDockMetrics(containerWidthDp = 540f, itemCount = 4)
        assertEquals(432f, medium.dockWidthDp, 0.01f) // 80% of 540
    }

    @Test
    fun `formatAbbreviatedCount formats millions thousands and small numbers cleanly`() {
        assertEquals("3.6M", formatAbbreviatedCount(3_640_000L))
        assertEquals("1.7K", formatAbbreviatedCount(1_720L))
        assertEquals("842", formatAbbreviatedCount(842L))
        assertEquals("1M", formatAbbreviatedCount(1_000_000L))
        assertEquals("0", formatAbbreviatedCount(-5L))
    }

    @Test
    fun `formatCompactBytes formats MB GB KB accurately`() {
        assertEquals("0 B", formatCompactBytes(0L))
        assertEquals("640 MB", formatCompactBytes(640L * 1024L * 1024L))
        assertEquals("2.0 GB", formatCompactBytes(2L * 1024L * 1024L * 1024L))
    }

    @Test
    fun `ContinuousRoundedShape returns Generic outline on positive size and monotone squircle curve`() {
        val shape = ContinuousRoundedShape(24.dp, smoothing = 0.6f)
        val zeroOutline = shape.createOutline(
            size = Size.Zero,
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f)
        )
        assertTrue(zeroOutline is Outline.Rectangle)

        val outline = shape.createOutline(
            size = Size(200f, 100f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f)
        )
        assertTrue(outline is Outline.Generic)

        // Pure superellipse corner curve monotonicity across 0..radius
        val r = 24f
        val y0 = squircleY(0f, r)
        val yMid = squircleY(r * 0.5f, r)
        val yEnd = squircleY(r, r)
        assertEquals(r, y0, 0.01f)
        assertTrue(yMid in 0.01f..r)
        assertEquals(0f, yEnd, 0.01f)
        assertTrue(y0 > yMid && yMid > yEnd)
    }

    @Test
    fun `ModelIconRegistry maps known model families and types deterministically`() {
        val qwen = ModelIconRegistry.resolve("Qwen2.5-3B-Instruct-Q4_K_M", "qwen/qwen2.5")
        assertEquals(ModelFamily.QWEN, qwen.family)
        assertEquals("Q", qwen.monogram)

        val whisper = ModelIconRegistry.resolve("Whisper Small En", "stt-whisper")
        assertEquals(ModelFamily.WHISPER, whisper.family)
        assertEquals("W", whisper.monogram)

        val unknown = ModelIconRegistry.resolve("ZetaModel-v1", "custom/zeta")
        assertEquals(ModelFamily.GENERIC, unknown.family)
        assertEquals("Z", unknown.monogram)

        assertEquals("LLM", ModelIconRegistry.typeBadgeLabel(ModelType.GGUF))
        assertEquals("Speech", ModelIconRegistry.typeBadgeLabel(ModelType.TTS))
        assertEquals("Cloud", ModelIconRegistry.providerTypeBadgeLabel(ProviderType.API))
    }

    @Test
    fun `toGetButtonState maps installed and download states faithfully`() {
        assertEquals(
            GetButtonState.Installed,
            toGetButtonState(isInstalled = true, downloadState = null)
        )
        assertEquals(
            GetButtonState.Available,
            toGetButtonState(isInstalled = false, downloadState = null)
        )
        val dl = toGetButtonState(
            isInstalled = false,
            downloadState = ModelDownloadService.DownloadState.Downloading(
                modelId = "m1",
                progress = 0.42f,
                downloadedBytes = 420L,
                totalBytes = 1000L
            )
        )
        assertTrue(dl is GetButtonState.Downloading && dl.progress == 0.42f)

        val extracting = toGetButtonState(
            isInstalled = false,
            downloadState = ModelDownloadService.DownloadState.Verifying("m1")
        )
        assertEquals(GetButtonState.Processing, extracting)
    }

    @Test
    fun `ModelIconRegistry provides bundled brand drawables or vector marks for supported families`() {
        assertTrue(ModelIconRegistry.bundledDrawableRes(ModelFamily.QWEN) != 0)
        assertTrue(ModelIconRegistry.bundledDrawableRes(ModelFamily.DEEPSEEK) != 0)
        assertTrue(ModelIconRegistry.bundledDrawableRes(ModelFamily.GEMMA) != 0)
        assertTrue(ModelIconRegistry.bundledDrawableRes(ModelFamily.OPENAI) != 0)
        assertTrue(ModelIconRegistry.bundledVectorLogo(ModelFamily.LLAMA) != null)
        assertTrue(ModelIconRegistry.bundledVectorLogo(ModelFamily.MISTRAL) != null)
        assertTrue(ModelIconRegistry.bundledVectorLogo(ModelFamily.PHI) != null)
        assertTrue(ModelIconRegistry.bundledVectorLogo(ModelFamily.DIFFUSION) != null)
        assertTrue(ModelIconRegistry.bundledVectorLogo(ModelFamily.LIQUID) != null)
    }
}
