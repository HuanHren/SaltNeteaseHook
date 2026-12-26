package local.salt.netease.ui.screen

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationMaterialPolicyTest {
    @Test fun modernRendererUsesTrueRefractionOnlyWhereSupported() {
        assertEquals(NavigationMaterialMode.Plain, navigationMaterialMode(true, 30, true, true, false))
        assertEquals(NavigationMaterialMode.Blur, navigationMaterialMode(true, 31, true, true, false))
        assertEquals(NavigationMaterialMode.Blur, navigationMaterialMode(true, 32, true, true, false))
        assertEquals(NavigationMaterialMode.Refraction, navigationMaterialMode(true, 33, true, true, false))
        assertEquals(NavigationMaterialMode.Refraction, navigationMaterialMode(true, 35, true, true, false))
    }

    @Test fun compatibilityAndDisabledOrSoftwareRenderingUsePlainMaterial() {
        assertEquals(NavigationMaterialMode.Plain, navigationMaterialMode(false, 35, true, true, false))
        assertEquals(NavigationMaterialMode.Plain, navigationMaterialMode(true, 35, false, true, false))
        assertEquals(NavigationMaterialMode.Plain, navigationMaterialMode(true, 35, true, false, false))
        assertEquals(NavigationMaterialMode.Plain, navigationMaterialMode(true, 35, true, true, true))
    }

    @Test fun settingsDescribeTheSelectedPathInsteadOfAssumingRefraction() {
        assertEquals("当前：已关闭，使用普通材质",
            navigationMaterialStatusLabel(false, NavigationMaterialMode.Refraction))
        assertTrue(navigationMaterialStatusLabel(true, NavigationMaterialMode.Refraction).contains("实时折射与模糊"))
        assertTrue(navigationMaterialStatusLabel(true, NavigationMaterialMode.Blur).contains("仅模糊"))
        assertTrue(navigationMaterialStatusLabel(true, NavigationMaterialMode.Plain).contains("普通材质"))
        assertTrue(navigationMaterialStatusLabel(true, NavigationMaterialMode.Plain).contains("硬件加速不可用"))
        assertEquals("当前：渲染模式尚未报告", navigationMaterialStatusLabel(true, null))
    }

    @Test fun feedbackUsesRoundedPillOutlineNotARectangle() {
        // The same NavigationPillShape is used directly for both the press fill
        // and independently visible keyboard focus border.
        val outline = NavigationPillShape.createOutline(Size(80f, 56f), LayoutDirection.Ltr, Density(1f))
        assertTrue(outline is Outline.Rounded)
        val rounded = (outline as Outline.Rounded).roundRect
        assertEquals(28f, rounded.topLeftCornerRadius.x, .01f)
        assertEquals(28f, rounded.topRightCornerRadius.x, .01f)
        assertEquals(28f, rounded.bottomLeftCornerRadius.x, .01f)
        assertEquals(28f, rounded.bottomRightCornerRadius.x, .01f)
    }

    @Test fun movingLensExpandsBeyondBaseWithoutCrossingFooterClearance() {
        val geometry = navBarGeometry(328.dp, Density(3f, 1f))
        val rest = navigationLensBounds(geometry, 0f, 0f)
        val pressed = navigationLensBounds(geometry, 1f, 0f)
        val fast = navigationLensBounds(geometry, 1f, 8f)
        assertEquals(geometry.itemWidth, rest.width)
        assertTrue(pressed.width > rest.width)
        assertTrue(pressed.height > geometry.height)
        assertTrue(fast.width >= pressed.width)
        assertTrue(fast.height < pressed.height)
        assertTrue(fast.width <= geometry.itemWidth + 30.dp)
        assertTrue(fast.height <= geometry.height + 30.dp)
        val large = navBarGeometry(288.dp, Density(3f, 2f))
        val largeLens = navigationLensBounds(large, 1.15f, -8f)
        assertTrue(largeLens.height <= large.height + 30.dp)
        assertTrue(largeLens.width <= large.itemWidth + 30.dp)
        val raisedTopFromBottom = 16.dp + (large.height + largeLens.height) / 2
        assertTrue(large.playerBottomInset(optical = true) >= raisedTopFromBottom + 4.dp)
        assertEquals(large.height + 24.dp, large.playerBottomInset(optical = false))
    }

    @Test fun measuredCellsAdaptToFontSizeWithoutChangingRelativeWidth() {
        val normal = navBarGeometry(320.dp, Density(3f, 1f))
        val large = navBarGeometry(320.dp, Density(3f, 2f))
        assertEquals(80.dp, normal.itemWidth)
        assertEquals(normal.itemWidth, large.itemWidth)
        assertTrue(large.height > normal.height)
        assertTrue(large.labelHeight > normal.labelHeight)
        assertTrue(large.height >= large.labelHeight + 28.dp)
        assertEquals(420.dp, navBarGeometry(900.dp, Density(2f)).width)
    }
}
