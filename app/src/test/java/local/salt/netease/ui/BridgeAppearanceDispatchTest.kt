package local.salt.netease.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.PreviewBridgeRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class BridgeAppearanceDispatchTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedDarkOverrideReportsDarkEvenWithLightSystemSetting() = assertEffectiveAppearance(true, false)

    @Test fun savedLightOverrideReportsLightEvenWithDarkSystemSetting() = assertEffectiveAppearance(false, true)

    private fun assertEffectiveAppearance(savedDark: Boolean, systemDark: Boolean) {
        val preview = PreviewBridgeRepository()
        val repository = object : BridgeRepository by preview {
            override fun uiSettings() = preview.uiSettings().copy(darkTheme = savedDark)
        }
        val reports = mutableListOf<Boolean>()
        compose.setContent {
            BridgeApp(repository, darkTheme = systemDark, onEffectiveDarkChanged = { reports += it })
        }
        compose.runOnIdle { assertEquals(listOf(savedDark), reports) }
    }
}
