@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.Snapshot
import app.cash.paparazzi.SnapshotHandler
import app.cash.paparazzi.detectEnvironment
import java.awt.image.BufferedImage
import kotlin.math.pow
import local.salt.netease.playback.PlaybackState
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.PreviewBridgeRepository
import local.salt.netease.ui.model.HandoffUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Assert the actual rendered app pixels; a dark token over a white window must fail. */
class BridgeDarkSurfaceScreenshotTest {
    private data class FrameStats(
        val backgroundPixels: Int,
        val totalPixels: Int,
        val gutterBackgroundPixels: Int,
        val gutterPixels: Int,
        val foregroundPixels: Int,
        val measuredContrast: Double?,
    )

    private var expectedBackground = 0
    private var expectedForeground = 0
    private var captured: FrameStats? = null
    private val frameHandler = object : SnapshotHandler {
        override fun newFrameHandler(snapshot: Snapshot, frameCount: Int, fps: Int): SnapshotHandler.FrameHandler =
            object : SnapshotHandler.FrameHandler {
                override fun handle(image: BufferedImage) {
                    captured = measurePixels(image, expectedBackground, expectedForeground)
                }
                override fun close() = Unit
            }
        override fun close() = Unit
    }

    @get:Rule
    val paparazzi = Paparazzi(
        environment = detectEnvironment().copy(compileSdkVersion = 35),
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "Theme.SaltNeteaseBridge",
        snapshotHandler = frameHandler,
    )

    @Test
    fun storedDarkSettingPaintsRealDarkPageEvenOverLightActivityWindow() {
        val palette = bridgeDynamicColors().dark
        val stats = render(dark = true, background = palette.background.copy(alpha = 1f).toArgb(),
            foreground = palette.text.toArgb())
        assertSurface(stats)
        assertTrue("Dark title glyph color must occur in the actual rendered frame", stats.foregroundPixels > 10)
        assertTrue("Dark text must contrast with the rendered background: ${stats.measuredContrast}",
            (stats.measuredContrast ?: 0.0) >= 4.5)
    }

    @Test
    fun lightSecondaryGlyphsContrastAgainstActualOpaqueLightPage() {
        val palette = bridgeDynamicColors().light
        val stats = render(dark = false, background = palette.background.copy(alpha = 1f).toArgb(),
            foreground = palette.subText.toArgb())
        assertSurface(stats)
        assertTrue("Light secondary text/icon pixels must occur in the actual rendered frame", stats.foregroundPixels > 10)
        assertTrue("Light secondary text must contrast with the rendered background: ${stats.measuredContrast}",
            (stats.measuredContrast ?: 0.0) >= 4.5)
    }

    private fun assertSurface(stats: FrameStats) {
        // Cards, text, artwork placeholders and the player are allowed to differ.
        // The page around them and the outside gutters must be painted, not the XML window.
        assertTrue("Expected opaque theme surface dominates the rendered page: ${stats.backgroundPixels}/${stats.totalPixels}",
            stats.backgroundPixels.toDouble() / stats.totalPixels >= 0.40)
        assertTrue("Expected opaque theme surface reaches outside page gutters: ${stats.gutterBackgroundPixels}/${stats.gutterPixels}",
            stats.gutterBackgroundPixels.toDouble() / stats.gutterPixels >= 0.60)
    }

    private fun render(dark: Boolean, background: Int, foreground: Int): FrameStats {
        val preview = PreviewBridgeRepository()
        preview.handoff.value = HandoffUiState(stage = PlaybackState.PLAYING, title = "合成测试曲目",
            artists = "测试作者", durationMs = 180_000, positionMs = 42_000, playing = true)
        val repository = object : BridgeRepository by preview {
            override fun uiSettings() = preview.uiSettings().copy(darkTheme = dark)
        }
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        expectedBackground = background
        expectedForeground = foreground
        captured = null
        try {
            paparazzi.snapshot(name = if (dark) "assert-dark-root" else "assert-light-root") {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    // Deliberately use a light system/window theme, including for the dark override.
                    BridgeApp(repository, darkTheme = false)
                }
            }
            return checkNotNull(captured) { "Paparazzi did not render a frame" }
        } finally {
            owner.viewModelStore.clear()
        }
    }

    private fun measurePixels(image: BufferedImage, background: Int, foreground: Int): FrameStats {
        var backgroundPixels = 0
        var gutterBackgroundPixels = 0
        var gutterPixels = 0
        var foregroundPixels = 0
        var sampledBackground: Int? = null
        var sampledForeground: Int? = null
        val edgeWidth = (image.width / 50).coerceAtLeast(1)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val color = image.getRGB(x, y)
            val isBackground = color == background
            if (isBackground) {
                backgroundPixels++
                sampledBackground = color
            }
            // Exclude the player and bottom navigation: a blank body with only
            // a readable player card is not evidence that the actual page rendered.
            if (y < image.height * 3 / 4 && color == foreground) {
                foregroundPixels++
                sampledForeground = color
            }
            if (x < edgeWidth || x >= image.width - edgeWidth) {
                gutterPixels++
                if (isBackground) gutterBackgroundPixels++
            }
        }
        val contrast = sampledBackground?.let { bg -> sampledForeground?.let { fg -> contrast(bg, fg) } }
        return FrameStats(backgroundPixels, image.width * image.height, gutterBackgroundPixels, gutterPixels,
            foregroundPixels, contrast)
    }

    private fun contrast(first: Int, second: Int): Double {
        fun luminance(color: Int): Double {
            fun linear(shift: Int): Double {
                val c = ((color ushr shift) and 0xff) / 255.0
                return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
            }
            return .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
        }
        val a = luminance(first)
        val b = luminance(second)
        return (maxOf(a, b) + .05) / (minOf(a, b) + .05)
    }
}
