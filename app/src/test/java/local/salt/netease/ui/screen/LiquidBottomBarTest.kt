package local.salt.netease.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.material.rememberGlassSource
import local.salt.netease.ui.model.Destination
import org.junit.Assert.assertEquals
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

    @OptIn(UnstableSaltUiApi::class)
    @Composable
    private fun TestBottomBar(
        selected: Destination,
        onSelect: (Destination) -> Unit,
    ) {
        SaltTheme(configs = SaltConfigs.default(isDarkTheme = false)) {
            LiquidBottomBar(
                selected = selected,
                onSelect = onSelect,
                glassSource = rememberGlassSource(),
                reduceMotion = true,
            )
        }
    }
}
