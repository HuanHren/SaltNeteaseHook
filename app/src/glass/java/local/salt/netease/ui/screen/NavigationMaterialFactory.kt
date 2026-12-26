package local.salt.netease.ui.screen

import android.os.Build
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltTheme
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.render.effects.blur
import io.github.neoruaa.glasmio.glass.render.effects.lens

/**
 * Official Apache-licensed Glasmio low-level renderer, using the app's own
 * navigation glyphs. Neither this source set nor the dependency includes
 * the Apple-owned icon/asset module.
 */
@Composable
internal fun rememberNavigationMaterial(enabled: Boolean, wide: Boolean): NavigationMaterial {
    val view = LocalView.current
    var hardware by remember(view) { mutableStateOf(view.isHardwareAccelerated) }
    // setContent may compose before attachment. Re-evaluate once attachment/layout
    // actually establishes the renderer rather than pinning a temporary false.
    DisposableEffect(view) {
        val attach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { hardware = v.isHardwareAccelerated }
            override fun onViewDetachedFromWindow(v: View) { hardware = false }
        }
        val layout = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            hardware = v.isHardwareAccelerated
        }
        view.addOnAttachStateChangeListener(attach)
        view.addOnLayoutChangeListener(layout)
        hardware = view.isHardwareAccelerated
        onDispose {
            view.removeOnAttachStateChangeListener(attach)
            view.removeOnLayoutChangeListener(layout)
        }
    }
    val mode = navigationMaterialMode(
        glassVariant = true,
        sdk = Build.VERSION.SDK_INT,
        hardware = hardware && !LocalInspectionMode.current,
        enabled = enabled,
        wide = wide,
    )
    if (mode == NavigationMaterialMode.Plain) return plainNavigationMaterial()

    val backdrop = rememberLayerBackdrop()
    val surfaceTint = SaltTheme.colors.background.copy(alpha = .46f)
    val selectionTint = SaltTheme.colors.highlight.copy(alpha = .14f)
    return NavigationMaterial(
        source = Modifier.layerBackdrop(backdrop),
        bar = Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { NavigationPillShape },
            effects = {
                blur(10.dp.toPx())
                if (mode == NavigationMaterialMode.Refraction) {
                    lens(refractionHeight = 12.dp.toPx(), refractionAmount = 9.dp.toPx())
                }
            },
            onDrawSurface = { drawRect(surfaceTint) },
        ),
        selection = Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { NavigationPillShape },
            effects = {
                blur(8.dp.toPx())
                if (mode == NavigationMaterialMode.Refraction) {
                    lens(refractionHeight = 13.dp.toPx(), refractionAmount = 12.dp.toPx(),
                        depthEffect = true)
                }
            },
            onDrawSurface = { drawRect(surfaceTint); drawRect(selectionTint) },
        ),
        mode = mode,
    )
}
