package local.salt.netease.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import local.salt.netease.ui.data.PreviewBridgeRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric verifies navigation and semantics; Paparazzi owns actual screenshot evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class PreviewRenderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun discoverNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("发现").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("每日推荐").assertIsDisplayed()
    }

    @Test
    fun libraryNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("音乐库").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("音乐库").assertIsDisplayed()
        composeRule.onNodeWithText("我喜欢的音乐").assertIsDisplayed()
    }

    @Test
    fun playlistDetailNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("音乐库").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("今日私享").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("今日私享").assertIsDisplayed()
        composeRule.onNodeWithText("播放全部").assertIsDisplayed()
    }

    @Test
    fun searchNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("搜索").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("搜索").assertIsDisplayed()
    }

    @Test
    fun mineNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("我的").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("我的").assertIsDisplayed()
        composeRule.onNodeWithText("预览用户").assertIsDisplayed()
    }
}
