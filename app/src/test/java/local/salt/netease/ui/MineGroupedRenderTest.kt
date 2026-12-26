package local.salt.netease.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import local.salt.netease.ui.data.PreviewBridgeRepository
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.audio.ManagedCacheDirectory
import local.salt.netease.audio.ManagedCacheStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class MineGroupedRenderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun playbackStabilityAndAdvancedDiagnosticsAreSeparateAndPauseRequiresConsent() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        local.salt.netease.host.OutputProtectionPreferences.setRequested(context, false)
        compose.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        compose.onNodeWithText("我的").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("连接与诊断"))
        compose.onNodeWithText("连接与诊断").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("自适应预缓冲"))
        compose.onNodeWithText("自适应预缓冲").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("持续无输出时暂停（实验）"))
        compose.onNodeWithText("持续无输出时暂停（实验）").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("启用播放输出保护？").assertExists()
        compose.onNodeWithText("取消").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("启用播放输出保护？").assertDoesNotExist()
        org.junit.Assert.assertFalse(local.salt.netease.host.OutputProtectionPreferences.requested(context))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("播放文件诊断（限时）"))
        compose.onNodeWithText("播放文件诊断（限时）").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("原生侧栏入口（13.1.0）"))
        compose.onNodeWithText("原生侧栏入口（13.1.0）").assertIsDisplayed()
    }

    @Test fun cachePageDistinguishesSystemTotalFromEmptyAuthorizedAudio() {
        val fake = PreviewBridgeRepository()
        val snapshot = ManagedCacheStatus(ManagedCacheDirectory.Location.INTERNAL,
            ManagedCacheDirectory.Location.INTERNAL, "/cache/authorized_audio", "/cache/authorized_audio",
            null, 0L, 0L, false, null, 140L * 1024 * 1024)
        var coverClears = 0
        var audioClears = 0
        compose.setContent {
            BridgeApp(object : BridgeRepository by fake {
                override suspend fun managedCacheStatus() = snapshot
                override suspend fun coverCacheUsage() = 118L * 1024 * 1024
                override suspend fun clearCoverCache() { coverClears++ }
                override suspend fun clearCache(): Long { audioClears++; return 0L }
            }, darkTheme = false)
        }
        compose.onNodeWithText("我的").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("播放与缓存"))
        compose.onNodeWithText("播放与缓存").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("缓存管理"))
        compose.onNodeWithText("缓存管理").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Android 系统统计").assertIsDisplayed()
        compose.onNodeWithText("140.0 MiB").assertIsDisplayed()
        compose.onNodeWithText("授权音频缓存（可管理部分）").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("清理封面图片缓存"))
        compose.onNodeWithText("清理封面图片缓存").assertIsDisplayed()
        compose.onNodeWithText("清理封面图片缓存").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        // Check the confirmation semantics separately from the device window/touch geometry.
        compose.onNodeWithText("清理封面图片缓存？").assertExists()
        org.junit.Assert.assertEquals(0, coverClears)
        compose.onNodeWithText("确认清理封面").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        org.junit.Assert.assertEquals(1, coverClears)
        org.junit.Assert.assertEquals(0, audioClears)
    }

    @Test fun backgroundGuideCanBeOpenedAndDismissed() {
        compose.setContent { BridgeApp(PreviewBridgeRepository(), darkTheme = false) }
        compose.onNodeWithText("我的").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("播放与缓存"))
        compose.onNodeWithText("播放与缓存").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("后台播放设置"))
        compose.onNodeWithText("后台播放设置").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("打开本应用设置").assertExists()
        compose.onNodeWithText("关闭").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("打开本应用设置").assertDoesNotExist()
        // The playback entry remains available every time, not just on first launch.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("后台播放设置"))
        compose.onNodeWithText("后台播放设置").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("打开本应用设置").assertExists()
    }

    @Test fun dismissingFirstUseGuideDoesNotRemovePermanentMineEntry() {
        var dismissals = 0
        compose.setContent {
            BridgeApp(PreviewBridgeRepository(), darkTheme = false, offerBackgroundGuide = true,
                onBackgroundGuideDismissed = { dismissals++ })
        }
        compose.onNodeWithText("稍后设置").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        org.junit.Assert.assertEquals(1, dismissals)
        compose.onNodeWithText("我的").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("后台播放设置"))
        compose.onNodeWithText("后台播放设置").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("打开本应用设置").assertExists()
        compose.onNodeWithText("打开 Android 电池优化列表").assertExists()
        compose.onNodeWithText("关闭").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("打开本应用设置").assertDoesNotExist()
        org.junit.Assert.assertEquals(1, dismissals)
    }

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
