package local.salt.netease.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.screen.BridgeScaffold
import local.salt.netease.ui.screen.BackgroundPlaybackGuide
import local.salt.netease.ui.MineViewModel
import local.salt.netease.ui.model.Destination

@Composable
fun BridgeApp(
    repository: BridgeRepository,
    darkTheme: Boolean = isSystemInDarkTheme(),
    initialDestination: Destination = Destination.Discover,
    initialDetail: String? = null,
    initialId: Long = -1L,
    initialQuery: String = "",
    initialSheet: String? = null,
    offerBackgroundGuide: Boolean = false,
    onBackgroundGuideDismissed: () -> Unit = {},
    onEffectiveDarkChanged: (Boolean) -> Unit = {},
) {
    val mine = viewModel { MineViewModel(repository) }
    val mineState by mine.state.collectAsState()
    val effectiveDark = mineState.darkTheme ?: darkTheme
    // Only the real Activity supplies a window callback. Preview/test surfaces are inert.
    val reportAppearance by rememberUpdatedState(onEffectiveDarkChanged)
    LaunchedEffect(effectiveDark) { reportAppearance(effectiveDark) }
    var guideVisible by rememberSaveable { mutableStateOf(offerBackgroundGuide) }
    BridgeTheme(darkTheme = effectiveDark) {
        BridgeScaffold(repository, mine, initialDestination, initialDetail, initialId,
            initialQuery, initialSheet)
        if (guideVisible) BackgroundPlaybackGuide(firstUse = true) {
            guideVisible = false
            onBackgroundGuideDismissed()
        }
    }
}
