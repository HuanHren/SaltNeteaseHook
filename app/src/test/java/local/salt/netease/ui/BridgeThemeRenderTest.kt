package local.salt.netease.ui

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.moriafly.salt.ui.SaltDynamicColors
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BridgeThemeRenderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actualThemeSwitchUsesImprovedLightAndUnchangedDark() {
        val dark = mutableStateOf(false)
        val base = SaltDynamicColors.default()
        var observed = Color.Unspecified
        var primary = Color.Unspecified
        compose.setContent {
            BridgeTheme(darkTheme = dark.value) {
                val secondary = SaltTheme.colors.subText
                val text = SaltTheme.colors.text
                SideEffect { observed = secondary; primary = text }
                Text("主题验证", color = secondary)
            }
        }
        compose.runOnIdle {
            assertEquals(Color(0xFF6F6F6F), observed)
            assertEquals(base.light.text, primary)
            dark.value = true
        }
        compose.runOnIdle {
            assertEquals(base.dark.subText, observed)
            assertEquals(base.dark.text, primary)
            dark.value = false
        }
        compose.runOnIdle {
            assertEquals(Color(0xFF6F6F6F), observed)
            assertEquals(base.light.text, primary)
        }
    }
}
