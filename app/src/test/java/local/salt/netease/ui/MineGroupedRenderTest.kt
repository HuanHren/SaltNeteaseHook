package local.salt.netease.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import local.salt.netease.ui.data.PreviewBridgeRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class MineGroupedRenderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun accountAndListeningReportAreGroupedAndReturnToLoginHome() {
        compose.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        compose.onNodeWithText("我的").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("账号登录").assertIsDisplayed()
        compose.onNodeWithText("刷新登录状态及等级").assertDoesNotExist()
        compose.onNodeWithText("账号与会员").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("刷新登录状态及等级").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("账号登录").assertIsDisplayed()
        compose.onNodeWithText("听歌报告").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("今日").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("扫码登录").assertIsDisplayed()
    }
}
