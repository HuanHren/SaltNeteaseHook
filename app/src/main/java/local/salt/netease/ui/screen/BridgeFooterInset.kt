package local.salt.netease.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Reserve actual overlays for scroll end, but let content scroll under live glass. */
internal val LocalBridgeFooterInset = staticCompositionLocalOf { 0.dp }

@Composable
internal fun bridgeFooterInset(minimum: Dp): Dp =
    maxOf(minimum, LocalBridgeFooterInset.current)
