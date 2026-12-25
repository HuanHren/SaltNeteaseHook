@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltTheme
import local.salt.netease.ui.model.LibraryUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.screen.PlaylistDetailScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class PlaylistSingleTrackRenderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingRowHandsOffOnlySelectedSongAndPlayAllKeepsOrder() {
        val songs = listOf(
            SongUi("queue:a", 101L, "合成曲目 A", "测试", "测试", null, 1000L, true),
            SongUi("queue:b", 102L, "合成曲目 B", "测试", "测试", null, 1000L, true),
            SongUi("queue:c", 103L, "合成曲目 C", "测试", "测试", null, 1000L, true),
        )
        val detail = PlaylistDetailUi(PlaylistUi(10, "合成歌单", null, 3, "测试", false, false), songs, 3, 3, 0)
        val requests = mutableListOf<Pair<List<String>, Int>>()
        compose.setContent {
            SaltTheme(configs = SaltConfigs.default(isDarkTheme = false)) {
                PlaylistDetailScreen(state = LibraryUiState(detail = detail), onBack = {}, onLoadMore = {},
                    onPlayAll = { requests += songs.map { it.entryId } to 0 },
                    onPlayFrom = { batch, index -> requests += batch.map { it.entryId } to index },
                    onMore = { _, _ -> })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("合成曲目 B").performClick()
        compose.runOnIdle { assertEquals(listOf(listOf("queue:b") to 0), requests.toList()) }
        compose.onNodeWithText("播放全部").performClick()
        compose.runOnIdle { assertEquals(listOf(listOf("queue:b") to 0, songs.map { it.entryId } to 0), requests.toList()) }
    }
}
