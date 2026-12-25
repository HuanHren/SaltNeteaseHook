package local.salt.netease.ui

import android.os.Bundle
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
            "initial destination=$initialDestination detail=${intent.getStringExtra("detail")} " +
                "query=${intent.getStringExtra("query")} sheet=${intent.getStringExtra("sheet")}",
        )
        val guidePreferences = getSharedPreferences("background_playback_guide", MODE_PRIVATE)
        val offerGuide = BackgroundGuidePolicy.shouldOffer(Build.MANUFACTURER,
            guidePreferences.getBoolean("seen", false))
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
            )
        }
    }
}
