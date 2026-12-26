package local.salt.netease.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltDynamicColors
import com.moriafly.salt.ui.SaltTheme

/** Keep SaltUI's complete palette except for the light secondary text/icon token. */
internal fun bridgeDynamicColors(base: SaltDynamicColors = SaltDynamicColors.default()): SaltDynamicColors =
    base.copy(light = base.light.copy(subText = Color(0xFF6F6F6F)))

/** Actual app and visual previews share the same light/dark theme boundary. */
@Composable
internal fun BridgeTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = remember { bridgeDynamicColors() }
    SaltTheme(
        configs = SaltConfigs.default(isDarkTheme = darkTheme),
        dynamicColors = colors,
    ) {
        // The Activity's XML window is light regardless of saved app appearance.
        // Paint the entire edge-to-edge Compose surface, including inset gutters.
        Box(Modifier.fillMaxSize().background(SaltTheme.colors.background.copy(alpha = 1f))) {
            content()
        }
    }
}
