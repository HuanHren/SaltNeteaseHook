@file:OptIn(
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
)

package local.salt.netease.ui

import androidx.compose.runtime.Composable
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltTheme
import kotlinx.coroutines.runBlocking
import local.salt.netease.ui.data.PreviewBridgeRepository
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.LibraryUiState
import local.salt.netease.ui.model.MineUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchUiState
import local.salt.netease.ui.screen.DiscoverScreen
import local.salt.netease.ui.screen.LibraryScreen
import local.salt.netease.ui.screen.MineScreen
import local.salt.netease.ui.screen.PlaylistDetailScreen
import local.salt.netease.ui.screen.SearchScreen
import local.salt.netease.playback.PlaybackState
import org.junit.Rule
import org.junit.Test

class PreviewPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private val repository = PreviewBridgeRepository()

    @Test
    fun discoverPhone() {
        repository.handoff.value = HandoffUiState(
            stage = PlaybackState.PLAYING,
            title = "晨光",
            artists = "Salt Artist",
            durationMs = 180_000,
            positionMs = 42_000,
            playing = true,
        )
        paparazzi.snapshot(name = "discover-phone") {
            BridgeApp(repository, darkTheme = false)
        }
    }

    @Test
    fun libraryPhone() {
        val state = LibraryUiState(
            created = runBlocking { repository.createdPlaylists() },
            collected = runBlocking { repository.collectedPlaylists() },
            likedSongs = runBlocking { repository.likedSongs() },
            recent = runBlocking { repository.recentSelections() },
        )
        paparazzi.snapshot(name = "library-phone") {
            PreviewTheme {
                LibraryScreen(
                    state = state,
                    onRefresh = {},
                    onOpenPlaylist = {},
                    onOpenLiked = {},
                    onCreate = {},
                    onQuery = {},
                    onSort = {},
                    onSong = {},
                    onMore = { _, _ -> },
                )
            }
        }
    }

    @Test
    fun playlistPhone() {
        val state = LibraryUiState(
            detail = runBlocking { repository.playlistDetail(10, 0, 500) },
        )
        paparazzi.snapshot(name = "playlist-phone") {
            PreviewTheme {
                PlaylistDetailScreen(
                    state = state,
                    onBack = {},
                    onLoadMore = {},
                    onPlayAll = {},
                    onPlayFrom = { _, _ -> },
                    onMore = { _, _ -> },
                )
            }
        }
    }

    @Test
    fun searchPhone() {
        val state = SearchUiState(
            query = "Salt",
            submittedQuery = "Salt",
            result = SearchPage(
                songs = runBlocking { repository.dailySongs() },
                playlists = runBlocking { repository.recommendedPlaylists() },
                totalCount = 3,
                nextOffset = -1,
            ),
            history = listOf("Salt"),
            hot = listOf("晨光", "晚风"),
        )
        paparazzi.snapshot(name = "search-phone") {
            PreviewTheme {
                SearchScreen(
                    state = state,
                    onQuery = {},
                    onType = {},
                    onSubmit = {},
                    onLoadMore = {},
                    onRemoveHistory = {},
                    onClearHistory = {},
                    onOpenPlaylist = {},
                    onOpenArtist = {},
                    onOpenAlbum = {},
                    onSong = {},
                    onMore = { _, _ -> },
                )
            }
        }
    }

    @Test
    fun minePhone() {
        val state = MineUiState(
            account = repository.account.value,
            cacheBytes = 128 * 1024 * 1024L,
            hostInstalled = true,
            hostVersion = "13.0.0 (2026122201)",
            hostCompatible = true,
            queueCapability = true,
            playbackCapability = true,
        )
        paparazzi.snapshot(name = "mine-phone") {
            PreviewTheme {
                MineScreen(
                    state = state,
                    onCookieLogin = {},
                    onStartQr = {},
                    onStopQr = {},
                    onLogout = {},
                    onQuality = {},
                    onClearCache = {},
                    onClearCoverCache = {},
                    onGlass = {},
                    onReduceMotion = {},
                    onPlaybackReporting = {},
                    onDark = {},
                    onOpenSalt = {},
                )
            }
        }
    }

    @Composable
    private fun PreviewTheme(content: @Composable () -> Unit) {
        SaltTheme(configs = SaltConfigs.default(isDarkTheme = false)) {
            content()
        }
    }
}
