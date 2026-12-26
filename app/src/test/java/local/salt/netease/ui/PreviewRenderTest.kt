package local.salt.netease.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import local.salt.netease.ui.data.PreviewBridgeRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** Robolectric verifies navigation and semantics; Paparazzi owns actual screenshot evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class PreviewRenderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun initialSearchTermNeverAppearsInBridgeDiagnostics() {
        val privateQuery = "synthetic-private-query"
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), initialQuery = privateQuery) }
        composeRule.waitForIdle()
        assertFalse(ShadowLog.getLogsForTag("SaltNeteaseBridge").any { it.msg.contains(privateQuery) })
    }

    @Test
    @Config(sdk = [34], qualifiers = "w760dp-h280dp-land")
    fun shortLandscapeRailLetsUserReachLastDestination() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = true) }
        composeRule.onNodeWithTag("liquid-nav").assertDoesNotExist()
        composeRule.onNodeWithText("我的").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("账号登录").assertExists()
    }

    @Test
    fun discoverNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("发现").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("每日推荐").assertIsDisplayed()
    }

    @Test
    fun dailyActionsAreVisibleOnlyInsideDedicatedPage() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover-home").assertIsDisplayed()
        composeRule.onNodeWithText("刷新今日推荐").assertDoesNotExist()
        composeRule.onNodeWithText("日推反馈").assertDoesNotExist()
        composeRule.onNodeWithText("每日推荐").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("daily-detail").assertIsDisplayed()
        composeRule.onNodeWithText("刷新今日推荐").assertIsDisplayed()
        composeRule.onNodeWithText("播放全部").assertIsDisplayed()
        composeRule.onNodeWithText("历史日推").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("历史日推").assertIsDisplayed()
    }

    @Test
    fun dailySongTapHandsOffOneTrackAndPlayAllIsExplicit() {
        val repository = PreviewBridgeRepository()
        composeRule.setContent { BridgeApp(repository, darkTheme = false) }
        composeRule.onNodeWithText("每日推荐").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("晨光").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1L), repository.lastQueueSongIds)
        composeRule.onNodeWithText("播放全部").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(1L, 2L), repository.lastQueueSongIds)
    }

    @Test
    fun libraryNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("音乐库").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("音乐库").onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("我喜欢的音乐").onFirst().assertIsDisplayed()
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
        composeRule.onAllNodesWithText("搜索").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("热搜").assertIsDisplayed()
    }

    @Test
    fun officialLoginCanSwitchToDesktopAndCancelWithoutLosingAccount() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.onNodeWithText("我的").performClick()
        composeRule.onNodeWithText("账号登录").performClick()
        composeRule.onNodeWithText("电脑版").performClick()
        composeRule.onNodeWithText("手机版").assertIsDisplayed()
        composeRule.onNodeWithText("网易邮箱", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.onNodeWithText("预览用户").assertIsDisplayed()
        composeRule.onNodeWithText("扫码登录").assertIsDisplayed()
    }

    @Test
    fun mineNavigationAndSemanticsAreVisible() {
        composeRule.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("我的").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("我的").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("预览用户").assertIsDisplayed()
        composeRule.onNodeWithText("账号登录").assertIsDisplayed()
        composeRule.onNodeWithText("扫码登录").assertIsDisplayed()
    }
}
