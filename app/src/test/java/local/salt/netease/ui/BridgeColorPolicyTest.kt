package local.salt.netease.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.moriafly.salt.ui.SaltColors
import com.moriafly.salt.ui.SaltDynamicColors
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Evaluate the actual Android SaltUI palette, not mock Android platform defaults.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BridgeColorPolicyTest {
    @Test fun defaultLightSecondaryMeetsSmallTextContrastOnExistingSurfaces() {
        val base = SaltDynamicColors.default()
        val colors = bridgeDynamicColors(base)
        val light = colors.light
        assertEquals(Color(0xFF6F6F6F), light.subText)
        // Keep the original background; evaluate the translucent secondary surface over it.
        val surfaces = listOf(light.background, light.subBackground.compositeOver(light.background),
            light.popup.compositeOver(light.background))
        assertTrue(contrast(base.light.subText, base.light.background) < 4.5f)
        surfaces.forEach { surface ->
            assertTrue("Secondary text on $surface must meet 4.5:1",
                contrast(light.subText, surface) >= 4.5f)
        }
    }

    @Test fun changeOnlyLightSecondaryAndKeepEntireDarkPalette() {
        val base = SaltDynamicColors.default()
        val adjusted = bridgeDynamicColors(base)
        assertEquals(otherColors(base.light), otherColors(adjusted.light))
        assertSame(base.dark, adjusted.dark)
        assertEquals(base.dark.subText, adjusted.dark.subText)
        assertNotEquals(base.light.subText, adjusted.light.subText)
    }

    @Test fun customBaseKeepsItsNonSecondaryTokensAndDarkPalette() {
        val defaults = SaltDynamicColors.default()
        val base = defaults.copy(light = defaults.light.copy(highlight = Color.Red, stroke = Color.Blue))
        val adjusted = bridgeDynamicColors(base)
        assertEquals(Color.Red, adjusted.light.highlight)
        assertEquals(Color.Blue, adjusted.light.stroke)
        assertEquals(otherColors(base.light), otherColors(adjusted.light))
        assertSame(base.dark, adjusted.dark)
    }

    private fun otherColors(colors: SaltColors) = listOf(
        colors.highlight, colors.text, colors.background, colors.subBackground, colors.popup,
        colors.stroke, colors.onHighlight, colors.success, colors.warning, colors.error,
    )

    private fun contrast(a: Color, b: Color): Float {
        val first = a.compositeOver(b).luminance()
        val second = b.luminance()
        return (maxOf(first, second) + .05f) / (minOf(first, second) + .05f)
    }
}
