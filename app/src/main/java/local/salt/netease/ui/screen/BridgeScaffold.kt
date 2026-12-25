package local.salt.netease.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.material.glass
import com.moriafly.salt.ui.material.glassSource
import com.moriafly.salt.ui.material.rememberGlassSource
import local.salt.netease.ui.DiscoverViewModel
import local.salt.netease.ui.LibraryViewModel
import local.salt.netease.ui.MineViewModel
import local.salt.netease.ui.SearchViewModel
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.model.Destination
import local.salt.netease.ui.model.DiscoverySection
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.SearchType

@OptIn(UnstableSaltUiApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun BridgeScaffold(
    repository: BridgeRepository,
    mineViewModel: MineViewModel? = null,
    initialDestination: Destination = Destination.Discover,
    initialDetail: String? = null,
    initialId: Long = -1L,
    initialQuery: String = "",
    initialSheet: String? = null,
) {
    val discover = viewModel { DiscoverViewModel(repository) }
    val search = viewModel { SearchViewModel(repository) }
    val library = viewModel { LibraryViewModel(repository) }
    val mine = mineViewModel ?: viewModel { MineViewModel(repository) }
    val discoverState by discover.state.collectAsState()
    val searchState by search.state.collectAsState()
    val libraryState by library.state.collectAsState()
    val mineState by mine.state.collectAsState()
    var destination by rememberSaveable { mutableStateOf(initialDestination) }
    var dailyDetail by remember { mutableStateOf(initialDetail == "daily") }
    var discoverPanel by remember { mutableStateOf<String?>(null) }
    var playlistId by remember {
        mutableStateOf(if (initialDetail == "playlist" && initialId >= 0L) initialId else null)
    }
    var artistId by remember {
        mutableStateOf(if (initialDetail == "artist" && initialId >= 0L) initialId else null)
    }
    var albumId by remember {
        mutableStateOf(if (initialDetail == "album" && initialId >= 0L) initialId else null)
    }
    var menuSong by remember { mutableStateOf<SongUi?>(null) }
    var menuIndex by remember { mutableStateOf(0) }
    var menuSongs by remember { mutableStateOf<List<SongUi>>(emptyList()) }
    var infoSong by remember { mutableStateOf<SongUi?>(null) }
    var lyricSong by remember { mutableStateOf<SongUi?>(null) }
    var manageSong by remember { mutableStateOf<SongUi?>(null) }
    var qualityVisible by remember { mutableStateOf(initialSheet == "quality") }
    var createPlaylistVisible by remember { mutableStateOf(initialSheet == "createPlaylist") }
    var restoredQuery by rememberSaveable { mutableStateOf(initialQuery) }
    var initialSheetOpened by remember { mutableStateOf(false) }
    val glassSource = rememberGlassSource()

    val openDiscoverSection: (DiscoverySection, String?) -> Unit = { section, selection ->
        discoverPanel = "discover:${section.name}"
        discover.openDiscovery(section, selection)
    }
    val openPlaylist: (Long) -> Unit = { id ->
        playlistId = id
        library.openPlaylist(id)
    }
    val openLiked = {
        playlistId = LibraryViewModel.LIKED_PLAYLIST_ID
        library.openLiked()
    }
    val openMenu: (SongUi, Int, List<SongUi>) -> Unit = { song, index, songs ->
        menuSong = song.copy(liked = song.liked ?: libraryState.likedIds.contains(song.songId))
        menuIndex = index
        menuSongs = songs
    }
    LaunchedEffect(Unit) {
        search.onQueryChange(initialQuery.ifBlank { restoredQuery })
        if (initialQuery.isNotBlank()) {
            android.util.Log.i("SaltNeteaseBridge", "submit initial query=$initialQuery")
            when (initialDetail) {
                "artist" -> search.onTypeChange(SearchType.Artist)
                "album" -> search.onTypeChange(SearchType.Album)
                else -> search.onTypeChange(SearchType.Song)
            }
            search.submit()
        }
        if (initialDetail == "playlist" && initialId >= 0L) library.openPlaylist(initialId)
        if (initialDetail == "liked") {
            playlistId = LibraryViewModel.LIKED_PLAYLIST_ID
            library.openLiked()
        }
        if (initialSheet == "qrLogin") {
            mine.startQrLogin()
        }
    }
    LaunchedEffect(searchState.query) {
        restoredQuery = searchState.query
    }
    LaunchedEffect(destination) {
        android.util.Log.i("SaltNeteaseNav", "destination observed=$destination")
        if (destination == Destination.Mine) mine.refreshDiagnostics()
    }
    LaunchedEffect(initialDetail, searchState.result) {
        if (initialId >= 0L) return@LaunchedEffect
        val result = searchState.result ?: return@LaunchedEffect
        when (initialDetail) {
            "artist" -> artistId = result.artists.firstOrNull()?.id
            "album" -> albumId = result.albums.firstOrNull()?.id
        }
    }
    LaunchedEffect(searchState.loading, searchState.error, searchState.result) {
        android.util.Log.i(
            "SaltNeteaseBridge",
            "search state query=${searchState.query} loading=${searchState.loading} " +
                "songs=${searchState.result?.songs?.size} artists=${searchState.result?.artists?.size} " +
                "albums=${searchState.result?.albums?.size} error=${searchState.error}",
        )
    }
    LaunchedEffect(initialSheet, searchState.result?.songs) {
        if (initialSheetOpened) return@LaunchedEffect
        val songs = searchState.result?.songs.orEmpty()
        if (songs.isEmpty()) return@LaunchedEffect
        val song = songs.first()
        when (initialSheet) {
            "play" -> library.playFrom(listOf(song), 0)
            "menu" -> {
                menuSong = song
                menuIndex = 0
                menuSongs = songs
            }
            "info" -> infoSong = song
            "lyric" -> lyricSong = song
            "manage" -> manageSong = song
        }
        if (initialSheet in setOf("play", "menu", "info", "lyric", "manage")) {
            initialSheetOpened = true
        }
    }

    BackHandler(enabled = dailyDetail || discoverPanel != null || playlistId != null || artistId != null || albumId != null) {
        when {
            artistId != null -> artistId = null
            albumId != null -> albumId = null
            playlistId != null -> playlistId = null
            discoverPanel != null -> discoverPanel = null
            else -> dailyDetail = false
        }
    }
    SharedTransitionLayout {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            val narrow = maxWidth < 360.dp
            val wide = maxWidth >= 600.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .glassSource(glassSource)
                    .padding(start = if (wide) 88.dp else 0.dp),
            ) {
                val detailKey = when {
                    artistId != null -> "artist:$artistId"
                    albumId != null -> "album:$albumId"
                    playlistId != null -> "playlist:$playlistId"
                    discoverPanel != null -> requireNotNull(discoverPanel)
                    dailyDetail -> "daily"
                    else -> "root"
                }
                val reduceMotion = mineState.reduceMotion
                AnimatedContent(
                    targetState = detailKey,
                    label = "detail",
                    transitionSpec = {
                        if (reduceMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        else fadeIn(tween(300)) togetherWith fadeOut(tween(240))
                    },
                ) { key ->
                    when {
                        key.startsWith("artist:") -> ArtistDetailScreen(
                            id = key.removePrefix("artist:").toLong(),
                            repository = repository,
                            onBack = { artistId = null },
                            onSong = { song -> library.playFrom(listOf(song), 0) },
                            onMore = { song, index, songs -> openMenu(song, index, songs) },
                        )
                        key.startsWith("album:") -> AlbumDetailScreen(
                            id = key.removePrefix("album:").toLong(),
                            repository = repository,
                            onBack = { albumId = null },
                            onSong = { song -> library.playFrom(listOf(song), 0) },
                            onMore = { song, index, songs -> openMenu(song, index, songs) },
                        )
                        key == "daily" -> DailyScreen(
                            state = discoverState,
                            onBack = { dailyDetail = false },
                            onPlayAll = discover::playDaily,
                            onRefreshDaily = discover::refreshDaily,
                            onHistory = { openDiscoverSection(DiscoverySection.HISTORY, null) },
                            onSong = discover::playSong,
                            onMore = { song, index, songs -> openMenu(song, index, songs) },
                            onCaptureAccountScope = repository::captureAccountScope,
                            onDislikeDaily = discover::dislikeDaily,
                        )
                        key == "discover-radio" -> RadioDiscoverScreen(
                            state = discoverState,
                            onBack = { discoverPanel = null },
                            onRoam = discover::loadRoam,
                            onPersonalFm = discover::loadPersonalFm,
                            onPlayPersonalFm = discover::playPersonalFm,
                            onRoamingMode = discover::selectRoamingMode,
                            onPlayRoam = { discoverState.roam?.songs?.let { discover.playFrom(it, 0) } },
                            onSong = discover::playSong,
                            onMore = { song, index, songs -> openMenu(song, index, songs) },
                            onCaptureAccountScope = repository::captureAccountScope,
                            onTrashFm = discover::trashFmSong,
                        )
                        key.startsWith("discover:") -> DiscoverySectionScreen(
                            state = discoverState,
                            requestedSection = DiscoverySection.valueOf(key.removePrefix("discover:")),
                            onBack = { discoverPanel = null },
                            onOpenDiscovery = openDiscoverSection,
                            onLoadMoreDiscovery = discover::loadMoreDiscovery,
                            onOpenPlaylist = openPlaylist,
                            onOpenAlbum = { albumId = it },
                            onOpenArtist = { artistId = it },
                            onSong = discover::playSong,
                            onMore = { song, index, songs -> openMenu(song, index, songs) },
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                        )
                        key.startsWith("playlist:") -> PlaylistDetailScreen(
                            state = libraryState,
                            onBack = { playlistId = null },
                            onLoadMore = library::loadMoreDetail,
                            onPlayAll = library::playPlaylist,
                            onPlayFrom = library::playFrom,
                            onMore = { song, index ->
                                openMenu(song, index, libraryState.detail?.songs.orEmpty())
                            },
                            onBatchRemove = { songs ->
                                library.removeSongs(key.removePrefix("playlist:").toLong(), songs)
                            },
                            onEditField = library::updatePlaylistField,
                            onCaptureAccountScope = library::captureAccountScope,
                            coverKey = "playlist:$playlistId",
                            heartModeContent = { detail -> HeartModePanel(repository, detail) },
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            reduceMotion = reduceMotion,
                        )
                        else -> when (destination) {
                            Destination.Discover -> DiscoverScreen(
                                state = discoverState,
                                onRefresh = discover::refresh,
                                onSearch = { destination = Destination.Search },
                                onOpenDaily = { dailyDetail = true },
                                onOpenRadio = { discoverPanel = "discover-radio" },
                                onOpenDiscovery = openDiscoverSection,
                                onOpenPlaylist = openPlaylist,
                                onOpenAlbum = { albumId = it },
                                onSong = discover::playSong,
                                onMore = { song, index, songs -> openMenu(song, index, songs) },
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this@AnimatedContent,
                            )
                            Destination.Search -> SearchScreen(
                                state = searchState,
                                onQuery = search::onQueryChange,
                                onType = search::onTypeChange,
                                onSubmit = search::submit,
                                onLoadMore = search::loadMore,
                                onRemoveHistory = search::removeHistory,
                                onClearHistory = search::clearHistory,
                                onOpenPlaylist = openPlaylist,
                                onOpenArtist = { artistId = it },
                                onOpenAlbum = { albumId = it },
                                onSong = { song -> library.playFrom(listOf(song), 0) },
                                onMore = { song, index ->
                                    openMenu(song, index, searchState.result?.songs.orEmpty())
                                },
                            )
                            Destination.Library -> LibraryScreen(
                                state = libraryState,
                                onRefresh = library::refresh,
                                onOpenPlaylist = openPlaylist,
                                onOpenLiked = openLiked,
                                onCreate = { createPlaylistVisible = true },
                                onQuery = library::onQueryChange,
                                onSort = library::setSort,
                                onLoadCollection = library::loadCollection,
                                onUpdateCollection = library::updateCollection,
                                onCaptureAccountScope = library::captureAccountScope,
                                onOpenArtist = { artistId = it },
                                onOpenAlbum = { albumId = it },
                                onSong = { song -> library.playFrom(listOf(song), 0) },
                                onMore = { song, index ->
                                    openMenu(song, index, libraryState.recent)
                                },
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = this@AnimatedContent,
                            )
                            Destination.Mine -> MineScreen(
                                state = mineState,
                                onCookieLogin = mine::loginCookie,
                                onStartQr = mine::startQrLogin,
                                onStopQr = mine::stopQrLogin,
                                onLogout = mine::logout,
                                onQuality = { qualityVisible = true },
                                onClearCache = mine::clearCache,
                                onClearCoverCache = mine::clearCoverCache,
                                onRefreshCache = mine::refreshCache,
                                onSelectCacheLocation = mine::selectCacheLocation,
                                onGlass = mine::setGlassEnabled,
                                onReduceMotion = mine::setReduceMotion,
                                onPlaybackReporting = mine::setPlaybackReporting,
                                onDark = mine::setDarkTheme,
                                onRefreshSession = mine::refreshSession,
                                onVipDetails = mine::loadVipDetails,
                                onListeningReport = mine::loadListeningReport,
                                onOpenSalt = repository::openSaltPlayer,
                            )
                        }
                    }
                }
                NowPlayingBar(
                    state = libraryState.handoff,
                    onToggle = repository::togglePlayback,
                    onNext = repository::nextPlayback,
                    onPrevious = repository::previousPlayback,
                    onOpenSalt = repository::openSaltPlayer,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
                )
            }

            val glassEnabled = mineState.glassEnabled
            val selectRoot: (Destination) -> Unit = {
                dailyDetail = false
                discoverPanel = null
                playlistId = null
                artistId = null
                albumId = null
                android.util.Log.i("SaltNeteaseNav", "destination set=$it")
                destination = it
            }
            if (wide) {
                WideNavigationRail(
                    selected = destination,
                    onSelect = selectRoot,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            } else if (narrow || !glassEnabled) {
                CompactBottomBar(
                    selected = destination,
                    onSelect = selectRoot,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp)
                        .then(
                            if (glassEnabled) Modifier.glass(glassSource)
                            else Modifier.background(SaltTheme.colors.popup),
                        ),
                )
            } else {
                LiquidBottomBar(
                    selected = destination,
                    onSelect = selectRoot,
                    glassSource = glassSource,
                    reduceMotion = mineState.reduceMotion,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                )
            }
        }
    }

    SongMenuSheet(
        song = menuSong,
        onDismiss = { menuSong = null },
        onFromHere = {
            val songs = menuSongs
            if (songs.isNotEmpty() && menuIndex in songs.indices) {
                library.playFrom(songs, menuIndex)
            }
            menuSong = null
        },
        onLike = {
            menuSong?.let(library::toggleLiked)
            menuSong = null
        },
        onLyrics = {
            lyricSong = menuSong
            menuSong = null
        },
        onInfo = {
            infoSong = menuSong
            menuSong = null
        },
        onManage = {
            manageSong = menuSong
            menuSong = null
        },
    )
    SongInfoSheet(song = infoSong, repository = repository, onDismiss = { infoSong = null })
    LyricPreviewSheet(song = lyricSong, repository = repository, onDismiss = { lyricSong = null })
    QualitySheet(
        current = mineState.quality,
        visible = qualityVisible,
        onDismiss = { qualityVisible = false },
        onSelect = { level ->
            mine.setQuality(level)
            qualityVisible = false
        },
    )
    CreatePlaylistSheet(
        visible = createPlaylistVisible,
        onDismiss = { createPlaylistVisible = false },
        onCreate = { name ->
            library.createPlaylist(name)
            createPlaylistVisible = false
        },
    )
    PlaylistManagementSheet(
        song = manageSong,
        playlist = playlistId?.takeIf { it >= 0 }?.let { libraryState.detail?.playlist },
        onDismiss = { manageSong = null },
        onCreate = { name ->
            library.createPlaylist(name)
            manageSong = null
        },
        onDelete = {
            playlistId?.let(library::deletePlaylist)
            playlistId = null
            manageSong = null
        },
        onSubscribe = { subscribed ->
            playlistId?.let { library.setSubscribed(it, subscribed) }
            manageSong = null
        },
        onAdd = {
            val id = playlistId
            val song = manageSong
            if (id != null && song != null) library.addSongs(id, listOf(song))
            manageSong = null
        },
        onRemove = {
            val id = playlistId
            val song = manageSong
            if (id != null && song != null) library.removeSongs(id, listOf(song))
            manageSong = null
        },
    )
}

@Composable
private fun WideNavigationRail(
    selected: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(84.dp)
            .background(SaltTheme.colors.background)
            .selectableGroup()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Destination.entries.forEach { item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (selected == item) SaltTheme.colors.highlight.copy(alpha = 0.12f)
                        else androidx.compose.ui.graphics.Color.Transparent,
                    )
                    .selectable(selected = selected == item, onClick = { onSelect(item) }, role = Role.Tab)
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LineIcon(
                    icon = item.bridgeIcon(),
                    tint = if (selected == item) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                )
                Text(
                    text = item.label,
                    color = if (selected == item) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun CompactBottomBar(selected: Destination, onSelect: (Destination) -> Unit, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .selectableGroup(),
    ) {
        Destination.entries.forEach { item ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .selectable(selected = selected == item, onClick = { onSelect(item) }, role = Role.Tab),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                LineIcon(
                    icon = item.bridgeIcon(),
                    tint = if (selected == item) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                )
                if (selected == item) {
                    Text(text = item.label, fontSize = 11.sp, color = SaltTheme.colors.highlight)
                }
            }
        }
    }
}
