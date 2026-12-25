package local.salt.netease.ui

import android.provider.Settings
import local.salt.netease.ui.screen.BackgroundPlaybackSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundPlaybackSettingsTest {
    @Test fun publicSettingsTargetOnlyTheBridgePackage() {
        val intent = BackgroundPlaybackSettings.appDetailsIntent("local.salt.netease")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:local.salt.netease", intent.dataString)
        assertNull(intent.component)
    }

    @Test fun miuiFallbackIsGeneralPowerPageNotPrivateDetail() {
        val intent = BackgroundPlaybackSettings.miuiPowerIntent()
        assertEquals("com.miui.securitycenter", intent.component?.packageName)
        assertEquals("com.miui.powercenter.PowerMainActivity", intent.component?.className)
        assertNull(intent.extras)
    }
}
