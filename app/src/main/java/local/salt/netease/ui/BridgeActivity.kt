package local.salt.netease.ui

import android.graphics.Color
import android.os.Bundle
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import local.salt.netease.ui.data.NcmBridgeRepository
import local.salt.netease.ui.model.Destination
import local.salt.netease.diagnostics.PlaybackDiagnostics

/** Independent module Activity. SaltUI is never installed into Salt Player's view hierarchy. */
class BridgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlaybackDiagnostics.configureProcess("local.salt.netease")
        enableEdgeToEdge()
        val initialDestination = intent.getStringExtra("destination")
            ?.let { name -> runCatching { Destination.valueOf(name) }.getOrNull() }
            ?: Destination.Discover
        Log.i(
            "SaltNeteaseBridge",
            bridgeLaunchDiagnostic(initialDestination, intent.getStringExtra("detail"),
                intent.getStringExtra("query"), intent.getStringExtra("sheet")),
        )
        val guidePreferences = getSharedPreferences("background_playback_guide", MODE_PRIVATE)
        val offerGuide = BackgroundGuidePolicy.shouldOffer(Build.MANUFACTURER,
            guidePreferences.getBoolean("seen", false))
        // Record that the optional first-use guide was offered, even if Android
        // later kills the process while the user is in system settings. Dismissal
        // never disables the permanent entry in My / Playback & cache.
        if (offerGuide) guidePreferences.edit().putBoolean("seen", true).apply()
        setContent {
            BridgeApp(
                repository = NcmBridgeRepository.get(this),
                initialDestination = initialDestination,
                initialDetail = intent.getStringExtra("detail"),
                initialId = intent.getLongExtra("id", -1L),
                initialQuery = intent.getStringExtra("query").orEmpty(),
                initialSheet = intent.getStringExtra("sheet"),
                offerBackgroundGuide = offerGuide,
                onBackgroundGuideDismissed = {
                    guidePreferences.edit().putBoolean("seen", true).apply()
                },
                onEffectiveDarkChanged = ::updateSystemBarAppearance,
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun updateSystemBarAppearance(dark: Boolean) {
        if (isFinishing || isDestroyed) return
        // Do not call enableEdgeToEdge() again: AndroidX may add another
        // ProtectionLayout on Android 15+. Preserve the original inset setup.
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        if (Build.VERSION.SDK_INT >= 26) controller.isAppearanceLightNavigationBars = !dark
        // AndroidX 1.12.2 uses these default scrims on API 26-28. Select the
        // matching scrim for the saved app theme too; API 24/25 only support
        // light navigation icons and keep AndroidX's original dark scrim.
        if (Build.VERSION.SDK_INT in 26..28) {
            window.navigationBarColor = if (dark) Color.argb(128, 27, 27, 27)
            else Color.argb(230, 255, 255, 255)
        }
    }
}
