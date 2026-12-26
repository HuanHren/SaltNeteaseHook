package local.salt.netease.ui.screen

import androidx.compose.runtime.Composable

/** Android 7+ compatibility artifact: no API31+ or Glasmio classes on its classpath. */
@Composable
internal fun rememberNavigationMaterial(enabled: Boolean, wide: Boolean): NavigationMaterial =
    plainNavigationMaterial()
