package local.salt.netease.ui.screen

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import local.salt.netease.ui.BridgeTheme
import local.salt.netease.ui.model.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class LiquidBottomBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sameFrameCancelledDragReturnsOpticalLensToSelectedTab() {
        val selected = Destination.Search
        composeRule.setContent {
            BridgeTheme(darkTheme = true) {
                LiquidBottomBar(selected, { error("Cancelled gesture must not commit") },
                    plainNavigationMaterial().copy(
                        mode = NavigationMaterialMode.Refraction, opticalLens = { Modifier },
                    ), reduceMotion = false)
            }
        }
        val lens = composeRule.onNodeWithTag("navigation-optical-lens", useUnmergedTree = true)
        val start = lens.getUnclippedBoundsInRoot()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("liquid-nav", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(100.dp.toPx(), 0f))
            cancel()
        }
        composeRule.mainClock.advanceTimeBy(1200)
        val end = lens.getUnclippedBoundsInRoot()
        assertTrue("After cancelling, expected $start, got $end",
            kotlin.math.abs((start.left - end.left).value) <= 1f)
    }

    @Test
    fun fastTapProducesOneOpticalPulseWithoutDelayingSelection() {
        var selected by mutableStateOf(Destination.Discover)
        var count = 0
        composeRule.setContent {
            BridgeTheme(darkTheme = false) {
                LiquidBottomBar(selected, { selected = it; count++ },
                    plainNavigationMaterial().copy(
                        mode = NavigationMaterialMode.Refraction, opticalLens = { Modifier },
                    ), reduceMotion = false)
            }
        }
        val lens = composeRule.onNodeWithTag("navigation-optical-lens", useUnmergedTree = true)
        val start = lens.getUnclippedBoundsInRoot()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("nav-tab-Mine", useUnmergedTree = true).performTouchInput {
            down(center)
            up()
        }
        assertEquals(Destination.Mine, selected)
        composeRule.mainClock.advanceTimeBy(96)
        val raised = lens.getUnclippedBoundsInRoot()
        assertTrue("A fast tap should still magnify the row", raised.top < start.top - 1.dp)
        composeRule.mainClock.advanceTimeBy(1200)
        val end = lens.getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs((start.top - end.top).value) <= 1f)
        assertEquals(1, count)
    }

    @Test
    fun opticalLensLiftsPastBarOnPressThenRestoresOnCancel() {
        var selected by mutableStateOf(Destination.Discover)
        var selections = 0
        composeRule.setContent {
            BridgeTheme(darkTheme = false) {
                // Render geometry through the same optical path without asking
                // Robolectric to execute an Android RuntimeShader.
                LiquidBottomBar(
                    selected = selected,
                    onSelect = { selected = it; selections++ },
                    material = plainNavigationMaterial().copy(
                        mode = NavigationMaterialMode.Refraction, opticalLens = { Modifier },
                    ),
                    reduceMotion = false,
                )
            }
        }
        val lens = composeRule.onNodeWithTag("navigation-optical-lens", useUnmergedTree = true)
        val bar = composeRule.onNodeWithTag("liquid-nav", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val rest = lens.getUnclippedBoundsInRoot()
        composeRule.onNodeWithTag("nav-tab-Search", useUnmergedTree = true).performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(500)
        val lifted = lens.getUnclippedBoundsInRoot()
        assertTrue("Press lifts outside base capsule", lifted.top < bar.top && lifted.bottom > bar.bottom)
        assertTrue((lifted.right - lifted.left) > (rest.right - rest.left))
        composeRule.runOnIdle { assertEquals(0, selections) }
        composeRule.onNodeWithTag("nav-tab-Search", useUnmergedTree = true).performTouchInput { cancel() }
        composeRule.mainClock.advanceTimeBy(1000)
        val restored = lens.getUnclippedBoundsInRoot()
        assertTrue(kotlin.math.abs(((restored.right - restored.left) - (rest.right - rest.left)).value) <= 1f)
        composeRule.runOnIdle { assertEquals(Destination.Discover, selected); assertEquals(0, selections) }
    }

    @Test
    fun tapMineWithPointerSelectsMine() {
        var selected by mutableStateOf(Destination.Discover)
        composeRule.setContent {
            TestBottomBar(selected = selected, onSelect = { selected = it })
        }

        composeRule.onNodeWithText("我的").performTouchInput { click() }

        composeRule.runOnIdle {
            assertEquals(Destination.Mine, selected)
        }
    }

    @Test
    fun dragFromDiscoverToMineSelectsMine() {
        var selected by mutableStateOf(Destination.Discover)
        composeRule.setContent {
            TestBottomBar(selected = selected, onSelect = { selected = it })
        }

        composeRule.onNodeWithText("发现").performTouchInput {
            swipe(
                start = center,
                end = Offset(center.x + 240.dp.toPx(), center.y),
                durationMillis = 300,
            )
        }

        composeRule.runOnIdle {
            assertEquals(Destination.Mine, selected)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h720dp-xxhdpi")
    fun narrowHighDensityLargeTextDoesNotOverlapAndTabsStayCentered() {
        var selected by mutableStateOf(Destination.Discover)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                TestBottomBar(selected = selected, onSelect = { selected = it })
            }
        }

        val bar = composeRule.onNodeWithTag("liquid-nav", useUnmergedTree = true)
            .assertIsDisplayed().getUnclippedBoundsInRoot()
        Destination.entries.forEach { destination ->
            val tab = composeRule.onNodeWithTag("nav-tab-${destination.name}", useUnmergedTree = true)
                .assertIsDisplayed().getUnclippedBoundsInRoot()
            val icon = composeRule.onNodeWithTag("nav-icon-${destination.name}", useUnmergedTree = true)
                .assertIsDisplayed().getUnclippedBoundsInRoot()
            val label = composeRule.onNodeWithTag("nav-label-${destination.name}", useUnmergedTree = true)
                .assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Tab is inside bar", tab.left >= bar.left - 1.dp && tab.right <= bar.right + 1.dp)
            assertTrue("Icon row sits strictly above label row", icon.bottom + 1.dp <= label.top)
            assertTrue("Label is inside its cell", label.bottom <= tab.bottom + 1.dp)
            val iconCenter = (icon.left + icon.right) / 2
            val labelCenter = (label.left + label.right) / 2
            assertTrue("Icon and text share a horizontal center",
                kotlin.math.abs((iconCenter - labelCenter).value) <= 1f)
        }

        composeRule.onNodeWithTag("nav-tab-Mine", useUnmergedTree = true).performTouchInput { click() }
        composeRule.onNodeWithTag("nav-tab-Mine", useUnmergedTree = true).assertIsSelected()
        composeRule.runOnIdle { assertEquals(Destination.Mine, selected) }
    }

    @Test
    fun cancelledDragDoesNotChangeSelectedTab() {
        var selected by mutableStateOf(Destination.Search)
        var selections = 0
        composeRule.setContent {
            TestBottomBar(selected = selected, onSelect = { selected = it; selections++ })
        }
        composeRule.onNodeWithTag("liquid-nav", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(100.dp.toPx(), 0f))
            cancel()
        }
        composeRule.runOnIdle {
            assertEquals(Destination.Search, selected)
            assertEquals(0, selections)
        }
    }

    @Test
    fun pressUsesInsetPillInsteadOfInheritedRectangularIndicationThenSelectsOnRelease() {
        var selected by mutableStateOf(Destination.Discover)
        var selections = 0
        val defaultIndicationCreations = AtomicInteger()
        // Supply a deliberately rectangular default indication below the theme.
        // A selectable that implicitly inherits it will construct this drawing
        // node on attachment or the first interaction.
        val rectangle = object : IndicationNodeFactory {
            override fun create(interactionSource: InteractionSource): DelegatableNode {
                defaultIndicationCreations.incrementAndGet()
                return object : Modifier.Node(), DrawModifierNode {
                    override fun ContentDrawScope.draw() {
                        drawContent()
                        drawRect(Color.Magenta)
                    }
                }
            }
            override fun equals(other: Any?): Boolean = this === other
            override fun hashCode(): Int = System.identityHashCode(this)
        }
        composeRule.setContent {
            BridgeTheme(darkTheme = false) {
                CompositionLocalProvider(LocalIndication provides rectangle) {
                    LiquidBottomBar(
                        selected = selected,
                        onSelect = { selected = it; selections++ },
                        material = plainNavigationMaterial(),
                        reduceMotion = true,
                    )
                }
            }
        }

        val search = composeRule.onNodeWithTag("nav-tab-Search", useUnmergedTree = true)
        val feedback = composeRule.onNodeWithTag("nav-feedback-fill-Search", useUnmergedTree = true)
        feedback.assertDoesNotExist()
        search.performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(200)
        val bounds = search.getUnclippedBoundsInRoot()
        val pillBounds = feedback.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Feedback has a real inset on both axes",
            pillBounds.left > bounds.left && pillBounds.right < bounds.right &&
                pillBounds.top > bounds.top && pillBounds.bottom < bounds.bottom)
        composeRule.runOnIdle {
            assertEquals("No inherited rectangular indication may be constructed", 0,
                defaultIndicationCreations.get())
            assertEquals(Destination.Discover, selected)
            assertEquals(0, selections)
        }

        search.performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(200)
        feedback.assertDoesNotExist()
        search.assertIsSelected()
        composeRule.runOnIdle {
            assertEquals(0, defaultIndicationCreations.get())
            assertEquals(Destination.Search, selected)
            assertEquals(1, selections)
        }
    }

    @Test
    fun cancelledPressClearsFeedbackWithoutSelectingTheTab() {
        var selected by mutableStateOf(Destination.Discover)
        var selections = 0
        composeRule.setContent {
            TestBottomBar(selected = selected, onSelect = { selected = it; selections++ })
        }

        val search = composeRule.onNodeWithTag("nav-tab-Search", useUnmergedTree = true)
        val feedback = composeRule.onNodeWithTag("nav-feedback-fill-Search", useUnmergedTree = true)
        search.performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(200)
        feedback.assertIsDisplayed()
        search.performTouchInput { cancel() }
        composeRule.mainClock.advanceTimeBy(200)
        feedback.assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(Destination.Discover, selected)
            assertEquals(0, selections)
        }
    }

    @Composable
    private fun TestBottomBar(
        selected: Destination,
        onSelect: (Destination) -> Unit,
    ) {
        BridgeTheme(darkTheme = false) {
            LiquidBottomBar(
                selected = selected,
                onSelect = onSelect,
                material = plainNavigationMaterial(),
                reduceMotion = true,
            )
        }
    }
}
