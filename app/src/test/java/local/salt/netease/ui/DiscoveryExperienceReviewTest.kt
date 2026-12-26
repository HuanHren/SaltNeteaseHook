@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import local.salt.netease.ui.model.*
import local.salt.netease.ui.screen.DiscoverScreen
import local.salt.netease.ui.screen.DiscoverySectionScreen
import local.salt.netease.ui.screen.RadioDiscoverScreen
import local.salt.netease.ncmapi.model.RoamingMode
import local.salt.netease.ncmapi.model.RankingTrackPreview
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Synthetic content only: no actual artwork URLs, account activity or requests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class DiscoveryExperienceReviewTest {
    @get:Rule val compose = createComposeRule()
    private val tiles = (1L..12L).map { id ->
        PlaylistUi(id, "歌单测试$id", null, 12, "测试", false, false)
    }
    private val songs = (1L..9L).map { id ->
        SongUi("test:$id", id, "新歌测试$id", "测试歌手", "合成专辑", null, 60_000, true)
    }

    @Test fun homeFitsThreeCompletePlaylistTilesAndPreservesShortcutTargets() {
        val targets = mutableListOf<String>()
        val clicked = mutableListOf<Long>()
        compose.setContent {
            Theme {
                DiscoverScreen(
                    state = DiscoverUiState(recommended = tiles, homeNewSongs = songs),
                    onRefresh = { targets += "refresh" }, onSearch = { targets += "search" },
                    onOpenDaily = { targets += "daily" }, onOpenRadio = { targets += "radio" },
                    onOpenDiscovery = { section, _ -> targets += section.name },
                    onOpenPlaylist = { clicked += it }, onOpenAlbum = {},
                    onSong = {}, onMore = { _, _, _ -> },
                )
            }
        }
        compose.onNodeWithTag("discover-search").assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        compose.onNodeWithText("每日推荐").assertHasClickAction().performClick()
        compose.onNodeWithText("私人漫游").assertHasClickAction().performClick()
        compose.onNodeWithText("歌单").assertHasClickAction().performClick()
        compose.onNode(hasText("排行榜") and hasClickAction()).performClick()
        compose.runOnIdle {
            assertEquals(listOf("search", "daily", "radio", "CATEGORIES", "RANKINGS"), targets)
        }

        val rail = compose.onNodeWithTag("discover-recommendation-rail").getUnclippedBoundsInRoot()
        val cards = (1L..3L).map { id ->
            compose.onNodeWithTag("discover-playlist:$id")
                .assertIsDisplayed().assertHasClickAction().assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        val bounds = cards.map { it.getUnclippedBoundsInRoot() }
        assertTrue("First 3 complete tiles fit inside the horizontal rail",
            bounds.all { it.left >= rail.left - 1.dp && it.right <= rail.right + 1.dp })
        assertTrue("Three columns are distinct and ordered", bounds.zipWithNext().all { (a,b) -> a.right <= b.left })
        cards[2].performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf(3L), clicked) }
    }

    @Test fun playlistSquareFirstSixTilesUseTwoRowsAndRealIds() {
        var selected: Long? = null
        compose.setContent {
            Theme {
                DiscoverySectionScreen(
                    state = DiscoverUiState(discoveryExtras = DiscoveryExtras(
                        section = DiscoverySection.CATEGORIES, playlists = tiles,
                    )),
                    requestedSection = DiscoverySection.CATEGORIES, onBack = {},
                    onOpenDiscovery = { _, _ -> }, onLoadMoreDiscovery = {},
                    onOpenPlaylist = { selected = it }, onOpenAlbum = {}, onOpenArtist = {},
                    onSong = {}, onMore = { _, _, _ -> },
                )
            }
        }
        val nodes = (1L..6L).map { id ->
            compose.onNodeWithTag("discover-playlist:$id").assertHasClickAction().assertIsDisplayed()
        }
        val b = nodes.map { it.getUnclippedBoundsInRoot() }
        assertTrue("First three tiles on one row", b.take(3).all { it.top == b[0].top })
        assertTrue("Next three on the next row", b.drop(3).all { it.top == b[3].top })
        assertTrue("Grid has no overlap", b[3].top >= b.take(3).maxOf { it.bottom })
        assertTrue("First and second rows align", (0..2).all { b[it].left == b[it + 3].left })
        nodes[5].performTouchInput { click() }
        compose.runOnIdle { assertEquals(6L, selected) }
    }

    @Test fun rankingCardPreservesOnlyRealPositionsAndTagFilter() {
        var clicked: Long? = null
        val charts = listOf(
            tiles[0].copy(name = "真实摘要测试", tags = listOf("合成分类"),
                rankingToplistType = "S",
                rankingPreview = listOf(RankingTrackPreview(1, "首位合成标题", "合成艺人"),
                    RankingTrackPreview(3, "第三合成标题", null))),
            tiles[1].copy(name = "无摘要测试", rankingToplistType = "N"),
        )
        compose.setContent {
            Theme {
                DiscoverySectionScreen(
                    state = DiscoverUiState(discoveryExtras = DiscoveryExtras(
                        section = DiscoverySection.RANKINGS, playlists = charts,
                    )),
                    requestedSection = DiscoverySection.RANKINGS, onBack = {},
                    onOpenDiscovery = { _, _ -> }, onLoadMoreDiscovery = {},
                    onOpenPlaylist = { clicked = it }, onOpenAlbum = {}, onOpenArtist = {},
                    onSong = {}, onMore = { _, _, _ -> },
                )
            }
        }
        val withPreview = compose.onNodeWithTag("discover-ranking:1")
        withPreview.assertIsDisplayed().assert(hasText("1")).assert(hasText("3"))
            .assert(hasText("首位合成标题 · 合成艺人")).assert(!hasText("2"))
        compose.onNodeWithTag("discover-ranking:2").assert(hasText("暂无曲目预览"))
        compose.onNodeWithText("合成分类").performClick()
        compose.onNodeWithText("合成分类").assertIsSelected()
        compose.onNodeWithTag("discover-ranking:2").assertDoesNotExist()
        withPreview.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1L, clicked) }
    }

    @Test fun loadedFmDoesNotObscureRoamModesAndNeitherFetchNorTabAutoPlays() {
        val calls = mutableListOf<String>()
        var state by mutableStateOf(DiscoverUiState(
            personalFmSongs = songs,
            roam = RoamResult(supported = true, songs = songs.take(3)),
        ))
        compose.setContent {
            Theme {
                RadioDiscoverScreen(
                    state = state, onBack = {},
                    onRoam = { calls += "roam-fetch" }, onPersonalFm = { calls += "fm-fetch" },
                    onPlayPersonalFm = { calls += "fm-play" },
                    onRoamingMode = { mode, scene ->
                        calls += "mode:$mode"
                        state = state.copy(roamMode = mode, roamScene = scene)
                    },
                    onPlayRoam = { calls += "roam-play" },
                    onSong = {}, onMore = { _, _, _ -> },
                    onCaptureAccountScope = { null }, onTrashFm = { calls += "fm-trash" },
                )
            }
        }
        compose.onNodeWithText("探索").assertIsDisplayed().performClick()
        compose.onNodeWithText("探索").assertIsSelected()
        compose.onNodeWithText("获取下一批").performClick()
        compose.runOnIdle { assertEquals(listOf("mode:${RoamingMode.EXPLORE}", "roam-fetch"), calls) }
        compose.onNodeWithText("播放当前批次").performClick()
        compose.onNode(hasText("私人 FM") and hasClickAction()).performClick()
        compose.onNode(hasText("私人 FM") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("获取下一批").performClick()
        compose.runOnIdle {
            assertEquals(listOf("mode:${RoamingMode.EXPLORE}", "roam-fetch", "roam-play", "fm-fetch"), calls)
        }
        compose.onNodeWithText("播放当前批次").performClick()
        compose.onNodeWithText("将当前 FM 歌曲移入垃圾桶").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("mode:${RoamingMode.EXPLORE}", "roam-fetch", "roam-play", "fm-fetch", "fm-play"), calls)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp")
    fun narrowLargeTextRetainsSearchAndCompleteThreeColumnRail() {
        var searchCalls = 0
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.4f)) {
                Theme {
                    DiscoverScreen(
                        state = DiscoverUiState(recommended = tiles),
                        onRefresh = {}, onSearch = { searchCalls++ },
                        onOpenDaily = {}, onOpenRadio = {}, onOpenDiscovery = { _, _ -> },
                        onOpenPlaylist = {}, onOpenAlbum = {},
                        onSong = {}, onMore = { _, _, _ -> },
                    )
                }
            }
        }
        val search = compose.onNodeWithTag("discover-search").assertIsDisplayed()
            .assertHasClickAction().assertHeightIsAtLeast(48.dp)
        search.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, searchCalls) }
        val rail = compose.onNodeWithTag("discover-recommendation-rail").getUnclippedBoundsInRoot()
        val third = compose.onNodeWithTag("discover-playlist:3").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("Third tile is fully visible on 320dp", third.right <= rail.right + 1.dp)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h800dp")
    fun longPlaylistTitlesHaveSeparateAlignedCountRowsAtLargeFontScale() {
        val names = listOf("歌", "很长的民谣歌单\n另一行真实文字", "歌手歌单以及专辑收藏")
        val mixed = tiles.take(3).mapIndexed { index, playlist ->
            playlist.copy(name = names[index], trackCount = index + 40)
        }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.5f)) {
                Theme {
                    DiscoverScreen(
                        state = DiscoverUiState(recommended = mixed),
                        onRefresh = {}, onSearch = {}, onOpenDaily = {}, onOpenRadio = {},
                        onOpenDiscovery = { _, _ -> }, onOpenPlaylist = {}, onOpenAlbum = {},
                        onSong = {}, onMore = { _, _, _ -> },
                    )
                }
            }
        }
        val counts = mixed.map { playlist ->
            compose.onNodeWithText("${playlist.trackCount} 首", useUnmergedTree = true)
                .assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        val titleBounds = names.map { name ->
            compose.onNodeWithText(name, useUnmergedTree = true)
                .assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        for ((index, title) in titleBounds.withIndex()) {
            assertTrue("Title and track count do not overlap", title.bottom <= counts[index].top)
            val card = compose.onNodeWithTag("discover-playlist:${mixed[index].id}")
                .getUnclippedBoundsInRoot()
            assertTrue("Title and count fit the card", title.left >= card.left && title.right <= card.right &&
                counts[index].bottom <= card.bottom)
        }
        assertTrue("Track-count rows align even for mixed title lengths",
            counts.all { kotlin.math.abs((it.top - counts.first().top).value) <= 1f })
    }

    @Composable
    private fun Theme(content: @Composable () -> Unit) {
        BridgeTheme(darkTheme = false, content = content)
    }
}
