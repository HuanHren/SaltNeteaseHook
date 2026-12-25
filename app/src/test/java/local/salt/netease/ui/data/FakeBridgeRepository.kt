package local.salt.netease.ui.data

import local.salt.netease.ui.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeBridgeRepository : BridgeRepository {
    override val account = MutableStateFlow<AccountUi?>(null)
    override val accountSessions = MutableStateFlow(local.salt.netease.ncmapi.session.SessionInfo())
    var historyLookup: (suspend () -> List<String>)? = null
    var hotSearchLookup: (suspend () -> List<String>)? = null
    override val handoff = MutableStateFlow(HandoffUiState())
    val history = mutableListOf<String>()
    val searchCalls = mutableListOf<String>()
    var searchImpl: suspend (String, SearchType, Int, Int) -> SearchPage = { _, _, _, _ ->
        SearchPage(totalCount = 0, nextOffset = -1)
    }
    var likeError: Throwable? = null
    var likeImpl: suspend (SongUi, Boolean) -> Unit = { _, _ -> likeError?.let { throw it } }
    var dailyError: Throwable? = null
    var recommendedResult: List<PlaylistUi> = emptyList()
    var recommendedError: Throwable? = null
    var rankingsResult: List<PlaylistUi> = emptyList()
    var rankingsError: Throwable? = null
    var hotResult: List<PlaylistUi> = emptyList()
    var hotError: Throwable? = null
    var likedSongsResult: List<SongUi> = emptyList()
    var likedPlaylist: PlaylistUi = PlaylistUi(1, "Test", null, 1, "me", true, false)
    var detailSongs: List<SongUi> = emptyList()
    var personalFmImpl: suspend () -> List<SongUi> = { emptyList() }
    var personalRoamImpl: suspend (String?) -> RoamResult = { RoamResult(false) }
    var detailImpl: suspend (Long, Int, Int) -> PlaylistDetailUi = { _, _, _ ->
        PlaylistDetailUi(likedPlaylist, detailSongs, detailSongs.size, likedPlaylist.trackCount, 0)
    }

    override suspend fun dailySongs(): List<SongUi> {
        dailyError?.let { throw it }
        return emptyList()
    }
    override suspend fun recommendedPlaylists(): List<PlaylistUi> {
        recommendedError?.let { throw it }
        return recommendedResult
    }
    override suspend fun rankings(): List<PlaylistUi> {
        rankingsError?.let { throw it }
        return rankingsResult
    }
    override suspend fun hotPlaylists(): List<PlaylistUi> {
        hotError?.let { throw it }
        return hotResult
    }
    override suspend fun personalFm() = personalFmImpl()
    override suspend fun personalRoam(cursor: String?) = personalRoamImpl(cursor)
    override suspend fun searchSuggestions(query: String) = listOf("$query-suggest")
    override suspend fun hotSearch() = hotSearchLookup?.invoke() ?: emptyList<String>()
    override suspend fun searchHistory() = historyLookup?.invoke() ?: history.toList()
    override suspend fun addSearchHistory(query: String) {
        history.remove(query)
        history.add(0, query)
    }
    override suspend fun removeSearchHistory(query: String) { history.remove(query) }
    override suspend fun clearSearchHistory() { history.clear() }
    override suspend fun search(query: String, type: SearchType, offset: Int, limit: Int): SearchPage {
        searchCalls += "$query:$offset"
        return searchImpl(query, type, offset, limit)
    }
    override suspend fun artistDetail(id: Long): ArtistDetailUi = throw UnsupportedOperationException()
    override suspend fun albumDetail(id: Long): AlbumDetailUi = throw UnsupportedOperationException()
    override suspend fun createdPlaylists() = emptyList<PlaylistUi>()
    override suspend fun collectedPlaylists() = emptyList<PlaylistUi>()
    override suspend fun likedSongs() = if (account.value == null) emptyList() else likedSongsResult
    override suspend fun recentPlays() = emptyList<SongUi>()
    override suspend fun playlistDetail(id: Long, offset: Int, limit: Int) =
        detailImpl(id, offset, limit)
    override suspend fun createPlaylist(name: String) = likedPlaylist
    override suspend fun deletePlaylist(id: Long) = Unit
    override suspend fun setPlaylistSubscribed(id: Long, subscribed: Boolean) = Unit
    override suspend fun addSongsToPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun removeSongsFromPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun recentSelections() = emptyList<SongUi>()
    override suspend fun loginWithCookie(raw: String): AccountUi = throw UnsupportedOperationException()
    override suspend fun createQrChallenge() = QrLoginUiState()
    override suspend fun pollQrChallenge(state: QrLoginUiState) = state
    override suspend fun logout() = Unit
    override suspend fun refreshAccount(): AccountUi? = account.value
    override suspend fun setLiked(song: SongUi, liked: Boolean) {
        likeImpl(song, liked)
    }
    override suspend fun lyricPreview(song: SongUi) = LyricPreviewUi()
    override suspend fun setQuality(level: String) = Unit
    override fun setPlaybackReporting(enabled: Boolean) = Unit
    override fun playbackReportingEnabled() = false
    override fun hostDiagnostics() = HostDiagnostics()
    override fun uiSettings() = UiSettings()
    override fun writeUiSettings(settings: UiSettings) = Unit
    override suspend fun clearCache() = 0L
    override suspend fun cacheUsage() = 0L
    override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) = Unit
    override fun openSaltPlayer() = Unit
    override fun togglePlayback() = Unit
    override fun nextPlayback() = Unit
    override fun previousPlayback() = Unit
    override fun pausePlayback() = Unit
}
