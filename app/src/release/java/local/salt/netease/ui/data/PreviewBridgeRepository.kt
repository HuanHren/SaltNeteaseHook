package local.salt.netease.ui.data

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

/** Empty Release preview stub; no demonstration account or track data is shipped. */
class PreviewBridgeRepository : BridgeRepository {
    override val account = MutableStateFlow<AccountUi?>(null)
    override val handoff = MutableStateFlow(HandoffUiState())
    override suspend fun dailySongs() = emptyList<SongUi>()
    override suspend fun recommendedPlaylists() = emptyList<PlaylistUi>()
    override suspend fun rankings() = emptyList<PlaylistUi>()
    override suspend fun hotPlaylists() = emptyList<PlaylistUi>()
    override suspend fun personalFm() = emptyList<SongUi>()
    override suspend fun personalRoam(cursor: String?) = RoamResult(false, message = "预览不可用")
    override suspend fun searchSuggestions(query: String) = emptyList<String>()
    override suspend fun hotSearch() = emptyList<String>()
    override suspend fun searchHistory() = emptyList<String>()
    override suspend fun addSearchHistory(query: String) = Unit
    override suspend fun removeSearchHistory(query: String) = Unit
    override suspend fun clearSearchHistory() = Unit
    override suspend fun search(query: String, type: SearchType, offset: Int, limit: Int) =
        SearchPage(totalCount = 0, nextOffset = -1)
    override suspend fun artistDetail(id: Long): local.salt.netease.ui.model.ArtistDetailUi =
        throw UnsupportedOperationException()
    override suspend fun albumDetail(id: Long): local.salt.netease.ui.model.AlbumDetailUi =
        throw UnsupportedOperationException()
    override suspend fun createdPlaylists() = emptyList<PlaylistUi>()
    override suspend fun collectedPlaylists() = emptyList<PlaylistUi>()
    override suspend fun likedSongs() = emptyList<SongUi>()
    override suspend fun recentPlays() = emptyList<SongUi>()
    override suspend fun playlistDetail(id: Long, offset: Int, limit: Int): PlaylistDetailUi =
        throw UnsupportedOperationException("Release preview has no fixture")
    override suspend fun recentSelections() = emptyList<SongUi>()
    override suspend fun createPlaylist(name: String): PlaylistUi = throw UnsupportedOperationException()
    override suspend fun deletePlaylist(id: Long) = Unit
    override suspend fun setPlaylistSubscribed(id: Long, subscribed: Boolean) = Unit
    override suspend fun addSongsToPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun removeSongsFromPlaylist(id: Long, songs: List<SongUi>) = Unit
    override suspend fun loginWithCookie(raw: String): AccountUi = throw UnsupportedOperationException()
    override suspend fun createQrChallenge() = QrLoginUiState()
    override suspend fun pollQrChallenge(state: QrLoginUiState) = state
    override suspend fun logout() = Unit
    override suspend fun refreshAccount(): AccountUi? = null
    override suspend fun setLiked(song: SongUi, liked: Boolean) = Unit
    override suspend fun lyricPreview(song: SongUi) = LyricPreviewUi()
    override suspend fun setQuality(level: String) = Unit
    override fun setPlaybackReporting(enabled: Boolean) = Unit
    override fun playbackReportingEnabled() = false
    override fun hostDiagnostics() = local.salt.netease.ui.model.HostDiagnostics()
    override fun uiSettings() = local.salt.netease.ui.model.UiSettings()
    override fun writeUiSettings(settings: local.salt.netease.ui.model.UiSettings) = Unit
    override suspend fun clearCache() = 0L
    override suspend fun cacheUsage() = 0L
    override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) = Unit
    override fun openSaltPlayer() = Unit
    override fun togglePlayback() = Unit
    override fun nextPlayback() = Unit
    override fun previousPlayback() = Unit
    override fun pausePlayback() = Unit
}
