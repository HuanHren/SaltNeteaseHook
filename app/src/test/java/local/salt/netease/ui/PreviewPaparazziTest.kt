@file:OptIn(
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
)

package local.salt.netease.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.detectEnvironment
import kotlinx.coroutines.runBlocking
import local.salt.netease.ui.data.PreviewBridgeRepository
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.DiscoverUiState
import local.salt.netease.ui.model.DiscoveryExtras
import local.salt.netease.ui.model.DiscoverySection
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.RoamResult
import local.salt.netease.ncmapi.model.RankingTrackPreview
import local.salt.netease.ui.model.LibraryUiState
import local.salt.netease.ui.model.MineUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchUiState
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.screen.DiscoverScreen
import local.salt.netease.ui.screen.DiscoverySectionScreen
import local.salt.netease.ui.screen.RadioDiscoverScreen
import local.salt.netease.ui.screen.LibraryScreen
import local.salt.netease.ui.screen.MineScreen
import local.salt.netease.ui.screen.AndroidBatteryExemption
import local.salt.netease.ui.screen.LocalBatteryExemptionReader
import local.salt.netease.ui.screen.PlaylistDetailScreen
import local.salt.netease.ui.screen.SearchScreen
import local.salt.netease.playback.PlaybackState
import org.junit.Rule
import org.junit.Test

class PreviewPaparazziTest {
    @get:Rule
    val paparazzi = Paparazzi(
        // This layoutlib release cannot execute Build.getMinorSdkVersion at API 36+.
        // Use this app's target API in the screenshot renderer only; leave production
        // and AGP's non-library testOptions untouched.
        environment = detectEnvironment().copy(compileSdkVersion = 35),
        deviceConfig = DeviceConfig.PIXEL_5,
        // Paparazzi defaults to dark Theme.Material.NoActionBar.Fullscreen.
        // BridgeActivity uses this actual Light.NoActionBar theme; render the
        // real window background rather than dark art beneath light Salt UI.
        theme = "Theme.SaltNeteaseBridge",
    )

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
        // Paparazzi creates a ComposeView with Lifecycle/SavedState owners but no
        // ViewModelStoreOwner. Supply an isolated owner just like an Activity
        // does at runtime; retain the real BridgeApp and clear its ViewModels.
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        try {
            paparazzi.snapshot(name = "discover-phone") {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    BridgeApp(repository, darkTheme = false)
                }
            }
        } finally {
            owner.viewModelStore.clear()
        }
    }

    @Test
    fun discoverPhoneDarkSetting() {
        val preview = PreviewBridgeRepository()
        preview.handoff.value = HandoffUiState(
            stage = PlaybackState.PLAYING,
            title = "晨光",
            artists = "Salt Artist",
            durationMs = 180_000,
            positionMs = 42_000,
            playing = true,
        )
        // Follow the actual saved appearance preference, overriding a light
        // system/default preference. Leave the real Activity window theme
        // unchanged and let BridgeApp/BridgeTheme render the complete UI.
        val darkRepository = object : BridgeRepository by preview {
            override fun uiSettings() = preview.uiSettings().copy(darkTheme = true)
        }
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        try {
            paparazzi.snapshot(name = "discover-phone-dark-setting") {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    BridgeApp(darkRepository, darkTheme = false)
                }
            }
        } finally {
            owner.viewModelStore.clear()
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
        // The shared preview daily list intentionally has a repeated song ID
        // for daily-play regression coverage. A real SearchViewModel normalizes
        // that server result before presenting it to SearchScreen.
        val page = SearchPage(
            songs = runBlocking { repository.dailySongs() },
            playlists = runBlocking { repository.recommendedPlaylists() },
            totalCount = 3,
            nextOffset = -1,
        ).deduplicated()
        val state = SearchUiState(
            query = "Salt",
            submittedQuery = "Salt",
            type = SearchType.All,
            result = page.copy(totalCount = page.songs.size + page.playlists.size),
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
                // Layoutlib has no Android PowerExemptionManager service. This preview
                // can truthfully represent only the unknown state; real service reads
                // and status transitions are tested separately under Robolectric.
                CompositionLocalProvider(LocalBatteryExemptionReader provides { AndroidBatteryExemption.UNKNOWN }) {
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
    }

    // Stable synthetic content provides visual evidence for the new layout rather
    // than timing-dependent empty results in the whole-app navigation preview.
    private val fixturePlaylists = (1L..9L).map { id ->
        PlaylistUi(id, "合成歌单 $id", null, 12, "测试创建者", false, false)
    }
    private val fixtureSongs = (1L..9L).map { id ->
        SongUi("preview:$id", id, "合成新歌 $id", "测试歌手", "合成专辑", null, 120_000, true)
    }
    private val fixtureCharts = listOf(
        fixturePlaylists[0].copy(id = 21, name = "合成推荐榜", rankingRecommended = true,
            rankingUpdateFrequency = "每日更新",
            rankingPreview = (1..3).map { RankingTrackPreview(it, "合成榜单曲目 $it", "测试歌手") }),
        fixturePlaylists[1].copy(id = 22, name = "合成主榜", rankingToplistType = "S",
            rankingPreview = listOf(RankingTrackPreview(1, "合成单曲", null))),
        fixturePlaylists[2].copy(id = 23, name = "无摘要合成主榜", rankingToplistType = "N"),
        fixturePlaylists[3].copy(id = 24, name = "合成曲风榜", tags = listOf("合成分类")),
    )

    @Test fun discoveryCompactLayout() {
        paparazzi.snapshot(name = "discovery-compact") {
            PreviewTheme {
                DiscoverScreen(
                    state = DiscoverUiState(recommended = fixturePlaylists, homeNewSongs = fixtureSongs,
                        rankings = fixtureCharts),
                    onRefresh = {}, onSearch = {}, onOpenDaily = {}, onOpenRadio = {},
                    onOpenDiscovery = { _, _ -> }, onOpenPlaylist = {}, onOpenAlbum = {},
                    onSong = {}, onMore = { _, _, _ -> },
                )
            }
        }
    }

    @Test fun rankingAndPlaylistGridLayouts() {
        paparazzi.snapshot(name = "ranking-detail") {
            PreviewTheme { PreviewDiscoverySection(DiscoverySection.RANKINGS, fixtureCharts) }
        }
        paparazzi.snapshot(name = "playlist-grid") {
            PreviewTheme { PreviewDiscoverySection(DiscoverySection.CATEGORIES, fixturePlaylists) }
        }
    }

    @Test fun radioCompactLayout() {
        paparazzi.snapshot(name = "radio-compact") {
            PreviewTheme {
                RadioDiscoverScreen(
                    state = DiscoverUiState(personalFmSongs = fixtureSongs,
                        roam = RoamResult(supported = true, songs = fixtureSongs.take(3))),
                    onBack = {}, onRoam = {}, onPersonalFm = {}, onPlayPersonalFm = {},
                    onRoamingMode = { _, _ -> }, onPlayRoam = {}, onSong = {},
                    onMore = { _, _, _ -> }, onCaptureAccountScope = { null }, onTrashFm = {},
                )
            }
        }
    }

    @Composable
    private fun PreviewDiscoverySection(section: DiscoverySection, playlists: List<PlaylistUi>) {
        DiscoverySectionScreen(
            state = DiscoverUiState(discoveryExtras = DiscoveryExtras(section = section, playlists = playlists)),
            requestedSection = section, onBack = {}, onOpenDiscovery = { _, _ -> },
            onLoadMoreDiscovery = {}, onOpenPlaylist = {}, onOpenAlbum = {}, onOpenArtist = {},
            onSong = {}, onMore = { _, _, _ -> },
        )
    }

    @Composable
    private fun PreviewTheme(content: @Composable () -> Unit) {
        BridgeTheme(darkTheme = false) {
            content()
        }
    }
}
