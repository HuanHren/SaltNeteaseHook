package local.salt.netease.ui.data

import local.salt.netease.playback.PlaybackState
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.LyricPreviewUi
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.QrLoginUiState
import local.salt.netease.ui.model.RoamResult
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SongUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Preview-only data source. It is never installed by BridgeActivity. */
class PreviewBridgeRepository : BridgeRepository {
    private val songs = listOf(
        SongUi("daily:1:0", 1, "晨光", "Salt Artist", "Blue", null, 180_000, true),
        SongUi("daily:2:1", 2, "晚风", "Salt Artist", "Blue", null, 200_000, true),
        SongUi("daily:1:2", 1, "晨光", "Salt Artist", "Blue", null, 180_000, true),
    )
    private val playlists = listOf(
        PlaylistUi(10, "今日私享", null, 30, "Netease", false, false),
        PlaylistUi(20, "我喜欢的音乐", null, 3, "预览用户", true, false),
    )
    override val account = MutableStateFlow(AccountUi(1, "预览用户", null, true))
    override val handoff = MutableStateFlow(HandoffUiState())
    var lastQueueSongIds: List<Long> = emptyList()
        private set

    override suspend fun dailySongs() = songs
    override suspend fun discoverExtras(
        section: local.salt.netease.ui.model.DiscoverySection,
        selection: String?,
    ): local.salt.netease.ui.model.DiscoveryExtras {
        val result = local.salt.netease.ui.model.DiscoveryExtras(section = section, selected = selection)
        return when (section) {
            local.salt.netease.ui.model.DiscoverySection.NEW_SONGS -> result.copy(songs = (1..6).map {
                SongUi("new:$it", 100L + it, "新歌预览 $it", "预览歌手", "预览专辑", null, 0L, true)
            })
            local.salt.netease.ui.model.DiscoverySection.NEW_ALBUMS -> result.copy(albums = (1..6).map {
                local.salt.netease.ui.model.AlbumUi(200L + it, "新碟预览 $it", "预览歌手", null, 3)
            })
            local.salt.netease.ui.model.DiscoverySection.HISTORY -> result.copy(choices = listOf("2026-12-24"),
                songs = if (selection == null) emptyList() else songs.distinctBy { it.songId })
            local.salt.netease.ui.model.DiscoverySection.CATEGORIES,
            local.salt.netease.ui.model.DiscoverySection.QUALITY,
            local.salt.netease.ui.model.DiscoverySection.RANKINGS -> result.copy(playlists = playlists)
            else -> result
        }
    }
    override suspend fun recommendedPlaylists() = playlists
    override suspend fun rankings() = playlists
    override suspend fun hotPlaylists() = playlists
    override suspend fun personalFm() = songs
    override suspend fun personalRoam(cursor: String?) = RoamResult(true, songs)
    override suspend fun searchSuggestions(query: String) = listOf("$query 建议")
    override suspend fun hotSearch() = listOf("晨光", "晚风")
    override suspend fun searchHistory() = listOf("Salt")
    override suspend fun addSearchHistory(query: String) = Unit
    override suspend fun removeSearchHistory(query: String) = Unit
    override suspend fun clearSearchHistory() = Unit
    override suspend fun search(query: String, type: SearchType, offset: Int, limit: Int) =
        SearchPage(songs = songs, totalCount = songs.size, nextOffset = -1)
    override suspend fun artistDetail(id: Long) = local.salt.netease.ui.model.ArtistDetailUi(
        artist = local.salt.netease.ui.model.ArtistUi(id, "Salt Artist", null, songs.size, 0),
        songs = songs,
        albums = emptyList(),
    )
    override suspend fun albumDetail(id: Long) = local.salt.netease.ui.model.AlbumDetailUi(
        album = local.salt.netease.ui.model.AlbumUi(id, "Blue", "Salt Artist", null, songs.size),
        songs = songs,
    )
    override suspend fun createdPlaylists() = playlists.filter { it.createdByMe }
    override suspend fun collectedPlaylists() = playlists.filter { !it.createdByMe }
    override suspend fun likedSongs() = songs.map { it.copy(liked = true) }
    override suspend fun recentPlays() = songs.take(2)
    override suspend fun playlistDetail(id: Long, offset: Int, limit: Int) = PlaylistDetailUi(
        playlist = playlists.first { it.id == id },
        songs = songs,
        loadedCount = songs.size,
        totalCount = songs.size,
        updatedAt = 0,
    )
    override suspend fun recentSelections() = songs.take(2)
    override suspend fun createPlaylist(name: String) = playlists.first()
    override suspend fun deletePlaylist(id: Long) = Unit
    override suspend fun setPlaylistSubscribed(id: Long, subscribed: Boolean) = Unit
    override suspend fun addSongsToPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun removeSongsFromPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun loginWithCookie(raw: String) = account.value!!
    override suspend fun createQrChallenge() = QrLoginUiState(
        challenge = local.salt.netease.ncmapi.model.QrChallenge("preview", "https://example.com"),
        waiting = true,
    )
    override suspend fun pollQrChallenge(state: QrLoginUiState) = state.copy(status = "等待扫码…")
    override suspend fun logout() = Unit
    override suspend fun refreshAccount(): AccountUi? = account.value
    override suspend fun setLiked(song: SongUi, liked: Boolean) = Unit
    override suspend fun lyricPreview(song: SongUi) = LyricPreviewUi(original = "[00:01.00]预览歌词\n[00:03.00]第二行")
    override suspend fun setQuality(level: String) = Unit
    override fun setPlaybackReporting(enabled: Boolean) = Unit
    override fun playbackReportingEnabled() = false
    override fun hostDiagnostics() = local.salt.netease.ui.model.HostDiagnostics(
        installed = true,
        version = "13.0.0 (2026122201)",
        compatible = true,
        queue = true,
        playback = true,
    )
    override fun uiSettings() = local.salt.netease.ui.model.UiSettings()
    override fun writeUiSettings(settings: local.salt.netease.ui.model.UiSettings) = Unit
    override suspend fun clearCache() = 0L
    override suspend fun cacheUsage() = 128 * 1024 * 1024L
    override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) {
        lastQueueSongIds = songs.map { it.songId }
        val song = songs[startIndex]
        handoff.value = HandoffUiState(
            stage = PlaybackState.PLAYING,
            currentEntryId = song.entryId,
            title = song.title,
            artists = song.artists,
            coverUrl = song.coverUrl,
            durationMs = song.durationMs,
            positionMs = 42_000L,
            playing = true,
            actualQuality = "exhigh/flac/320000",
        )
    }
    override fun openSaltPlayer() = Unit
    override fun togglePlayback() = Unit
    override fun nextPlayback() = Unit
    override fun previousPlayback() = Unit
    override fun pausePlayback() = Unit
}
