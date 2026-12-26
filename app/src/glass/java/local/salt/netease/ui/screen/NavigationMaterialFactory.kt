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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import io.github.neoruaa.glasmio.glass.render.BackdropEffectScope
import io.github.neoruaa.glasmio.glass.render.effects.runtimeShaderEffect
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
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
    val ink = rememberLayerBackdrop()
    val surface = SaltTheme.colors.background
    val accent = SaltTheme.colors.highlight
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
        inkSource = if (mode == NavigationMaterialMode.Refraction) Modifier.layerBackdrop(ink) else Modifier,
        opticalLens = if (mode == NavigationMaterialMode.Refraction) { pressure ->
            Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { NavigationPillShape },
                effects = {
                    // Separate high-contrast list text from the selected label. Leave
                    // the independent ink pass sharp, even while the lens moves.
                    blur((4f - 3f * pressure).dp.toPx())
                    refractNavigation(pressure)
                },
                onDrawSurface = {
                    val centerAlpha = .84f + pressure * .09f
                    drawRect(Brush.radialGradient(
                        0f to surface.copy(alpha = centerAlpha),
                        .72f to surface.copy(alpha = centerAlpha - .04f),
                        1f to surface.copy(alpha = .52f),
                        radius = size.minDimension * .6f,
                    ))
                    drawRect(selectionTint.copy(alpha = .11f * (1f - pressure)))
                },
            ).drawPlainBackdrop(
                backdrop = ink,
                shape = { NavigationPillShape },
                effects = { refractNavigation(pressure, accent) },
            )
        } else null,
    )
}

// Optical geometry adapted from DeltaHarmonica NavigationLens.kt (MIT, see notices).
// Glasmio records at full resolution with capture padding rather than Miuix's
// backdropTextureOrigin/downscaleFactor. Shader coordinates are texture pixels.
private const val NavigationOptics = """
uniform shader source;
uniform float2 extent;
uniform float capturePadding;
uniform float4 optics;
uniform float4 ink;

half4 sampleAt(float2 p) {
    half4 c = source.eval(p);
    if (ink.a > 0.0) return half4(ink.rgb * c.a, c.a);
    return c;
}

half4 main(float2 coordinate) {
    float2 halfExtent = extent * 0.5;
    float2 v = coordinate - capturePadding - halfExtent;
    float2 p = coordinate + v * (1.0 / optics.w - 1.0);
    float radius = min(halfExtent.x, halfExtent.y);
    float2 axis = halfExtent - radius;
    float2 n = v - clamp(v, -axis, axis);
    float inside = radius - length(n);
    if (inside >= optics.x || optics.x < 0.01) return sampleAt(p);
    float t = clamp(1.0 - inside / optics.x, 0.0, 1.0);
    float bend = (sqrt(max(0.0, 1.0 - t*t)) - 1.0) * optics.y;
    float2 normal = n / max(0.001, length(n));
    if (optics.z > 0.0) {
        float2 combined = normal + v / max(0.001, length(v));
        normal = combined / max(0.001, length(combined));
    }
    float2 shift = normal * bend;
    p += shift;
    if (optics.z <= 0.0) return sampleAt(p);
    float2 stepVec = shift * (optics.z / 3.0) * (v.x * v.y) / max(0.001, halfExtent.x * halfExtent.y);
    half4 a = sampleAt(p + 3.0 * stepVec);
    half4 b = sampleAt(p + 2.0 * stepVec);
    half4 c = sampleAt(p + stepVec);
    half4 d = sampleAt(p);
    half4 e = sampleAt(p - stepVec);
    half4 f = sampleAt(p - 2.0 * stepVec);
    half4 g = sampleAt(p - 3.0 * stepVec);
    float alpha = (a.a+b.a+c.a+d.a+e.a+f.a+g.a)/7.0;
    float3 rgb = float3((2.0*(a.r+b.r+c.r)+g.r)/7.0,
                        (b.g+2.0*(c.g+d.g+e.g))/7.0, (e.b+f.b+g.b)/3.0);
    return half4(min(rgb, float3(alpha)), alpha);
}
"""

private fun BackdropEffectScope.refractNavigation(pressure: Float, tint: Color = Color.Transparent) {
    val p = pressure.coerceIn(0f, 1f)
    padding = 40.dp.toPx()
    val zoom = 1f + 16.dp.toPx() * p / size.height.coerceAtLeast(1f)
    runtimeShaderEffect("salt-nav-optics", NavigationOptics, "source") {
        setFloatUniform("extent", size.width, size.height)
        setFloatUniform("capturePadding", padding)
        setFloatUniform("optics", 10.dp.toPx() * p, 14.dp.toPx() * p, .5f * p, zoom)
        setFloatUniform("ink", tint.red, tint.green, tint.blue, tint.alpha)
    }
}
