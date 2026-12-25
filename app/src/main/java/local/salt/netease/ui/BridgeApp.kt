package local.salt.netease.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltTheme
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
) {
    val mine = viewModel { MineViewModel(repository) }
    val mineState by mine.state.collectAsState()
    val effectiveDark = mineState.darkTheme ?: darkTheme
    var guideVisible by rememberSaveable { mutableStateOf(offerBackgroundGuide) }
    SaltTheme(configs = SaltConfigs.default(isDarkTheme = effectiveDark)) {
        BridgeScaffold(repository, mine, initialDestination, initialDetail, initialId,
            initialQuery, initialSheet)
        if (guideVisible) BackgroundPlaybackGuide {
            guideVisible = false
            onBackgroundGuideDismissed()
        }
    }
}
