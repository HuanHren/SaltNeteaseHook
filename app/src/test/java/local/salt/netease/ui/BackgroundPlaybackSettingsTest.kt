package local.salt.netease.ui

import android.provider.Settings
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.PowerManager
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import local.salt.netease.ui.screen.AndroidBatteryExemption
import local.salt.netease.ui.screen.SettingsOpenResult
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

    @Test fun publicAndroidOptimizationListDoesNotRequestExemption() {
        val intent = BackgroundPlaybackSettings.androidBatteryIntent()
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, intent.action)
        assertNull(intent.data)
        assertNull(intent.component)
    }

    @Test fun standardExemptionIsReadHonestlyIncludingAbsentOrDeniedService() {
        assertEquals(AndroidBatteryExemption.EXEMPT, BackgroundPlaybackSettings.readExemption { true })
        assertEquals(AndroidBatteryExemption.NOT_EXEMPT, BackgroundPlaybackSettings.readExemption { false })
        assertEquals(AndroidBatteryExemption.UNKNOWN, BackgroundPlaybackSettings.readExemption { null })
        assertEquals(AndroidBatteryExemption.UNKNOWN, BackgroundPlaybackSettings.readExemption { throw SecurityException() })
    }

    @Test fun readsLiveAndroidStatusRatherThanRememberingButtonClicks() {
        val context = RuntimeEnvironment.getApplication()
        val service = requireNotNull(context.getSystemService(PowerManager::class.java))
        shadowOf(service).setIgnoringBatteryOptimizations(context.packageName, false)
        assertEquals(AndroidBatteryExemption.NOT_EXEMPT, BackgroundPlaybackSettings.exemption(context))
        shadowOf(service).setIgnoringBatteryOptimizations(context.packageName, true)
        assertEquals(AndroidBatteryExemption.EXEMPT, BackgroundPlaybackSettings.exemption(context))
    }

    @Test fun unavailableOrPrivateMiuiPageFallsBackToOwnAppDetails() {
        val primary = BackgroundPlaybackSettings.miuiPowerIntent()
        val fallback = BackgroundPlaybackSettings.appDetailsIntent("local.salt.netease")
        val attempts = mutableListOf<Intent>()
        val result = BackgroundPlaybackSettings.openWithFallback(primary, fallback) {
            attempts += it
            if (it === primary) throw SecurityException("Not exported on this device")
        }
        assertEquals(SettingsOpenResult.FALLBACK, result)
        assertEquals(listOf(primary, fallback), attempts)
    }

    @Test fun whenBothSettingsPagesUnavailableFailureIsReportedAndCallerCanRetry() {
        val primary = BackgroundPlaybackSettings.appDetailsIntent("local.salt.netease")
        val fallback = BackgroundPlaybackSettings.androidBatteryIntent()
        val attempts = mutableListOf<Intent>()
        val result = BackgroundPlaybackSettings.openWithFallback(primary, fallback) {
            attempts += it
            throw ActivityNotFoundException()
        }
        assertEquals(SettingsOpenResult.UNAVAILABLE, result)
        assertEquals(listOf(primary, fallback), attempts)
        assertEquals(SettingsOpenResult.OPENED,
            BackgroundPlaybackSettings.openWithFallback(primary, fallback) { attempts += it })
        assertEquals(listOf(primary, fallback, primary), attempts)
    }

    @Test fun miuiFallbackIsGeneralPowerPageNotPrivateDetail() {
        val intent = BackgroundPlaybackSettings.miuiPowerIntent()
        assertEquals("com.miui.securitycenter", intent.component?.packageName)
        assertEquals("com.miui.powercenter.PowerMainActivity", intent.component?.className)
        assertNull(intent.extras)
    }
}
