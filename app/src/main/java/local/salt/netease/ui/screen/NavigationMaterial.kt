package local.salt.netease.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltTheme

internal val NavigationPillShape = RoundedCornerShape(percent = 50)

/** Screen-level selected rendering path, not a measured GPU performance result. */
enum class NavigationMaterialMode { Plain, Blur, Refraction }

internal fun navigationMaterialStatusLabel(
    enabled: Boolean,
    mode: NavigationMaterialMode?,
): String = when {
    !enabled -> "当前：已关闭，使用普通材质"
    mode == NavigationMaterialMode.Refraction -> "当前：实时折射与模糊（渲染效果以设备实际显示为准）"
    mode == NavigationMaterialMode.Blur -> "当前：仅模糊（当前系统不支持实时折射）"
    mode == NavigationMaterialMode.Plain -> "当前：普通材质（兼容版、宽屏或硬件加速不可用）"
    else -> "当前：渲染模式尚未报告"
}

/** A product without the optional renderer has no references to its API31+ classes. */
internal fun navigationMaterialMode(
    glassVariant: Boolean,
    sdk: Int,
    hardware: Boolean,
    enabled: Boolean,
    wide: Boolean,
): NavigationMaterialMode = when {
    !glassVariant || !hardware || !enabled || wide || sdk < 31 -> NavigationMaterialMode.Plain
    sdk >= 33 -> NavigationMaterialMode.Refraction
    else -> NavigationMaterialMode.Blur
}

internal data class NavigationMaterial(
    val source: Modifier = Modifier,
    val bar: Modifier,
    val selection: Modifier,
    val mode: NavigationMaterialMode,
    val inkSource: Modifier = Modifier,
    val opticalLens: ((Float) -> Modifier)? = null,
)

@Composable
internal fun plainNavigationMaterial(): NavigationMaterial = NavigationMaterial(
    bar = Modifier.background(SaltTheme.colors.background.copy(alpha = 1f), NavigationPillShape)
        .border(1.dp, SaltTheme.colors.stroke, NavigationPillShape),
    selection = Modifier.background(SaltTheme.colors.highlight.copy(alpha = .13f), NavigationPillShape),
    mode = NavigationMaterialMode.Plain,
)
