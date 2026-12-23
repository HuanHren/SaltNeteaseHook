package local.salt.netease.ui.data

import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.AlbumDetailUi
import local.salt.netease.ui.model.ArtistDetailUi
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.HostDiagnostics
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.QrLoginUiState
import local.salt.netease.ui.model.RoamResult
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.UiSettings
import local.salt.netease.playback.PlaybackState
import kotlinx.coroutines.flow.StateFlow

/** UI-facing facade. Netease protocol, audio delivery and host IPC remain behind this boundary. */
interface BridgeRepository {
    val account: StateFlow<AccountUi?>
    val handoff: StateFlow<HandoffUiState>

    suspend fun dailySongs(): List<SongUi>
    suspend fun recommendedPlaylists(): List<PlaylistUi>
    suspend fun rankings(): List<PlaylistUi>
    suspend fun hotPlaylists(): List<PlaylistUi>
    suspend fun personalFm(): List<SongUi>
    suspend fun personalRoam(cursor: String? = null): RoamResult

    suspend fun searchSuggestions(query: String): List<String>
    suspend fun hotSearch(): List<String>
    suspend fun searchHistory(): List<String>
    suspend fun addSearchHistory(query: String)
    suspend fun removeSearchHistory(query: String)
    suspend fun clearSearchHistory()
    suspend fun search(query: String, type: SearchType, offset: Int, limit: Int): SearchPage
    suspend fun artistDetail(id: Long): ArtistDetailUi
    suspend fun albumDetail(id: Long): AlbumDetailUi

    suspend fun createdPlaylists(): List<PlaylistUi>
    suspend fun collectedPlaylists(): List<PlaylistUi>
    suspend fun likedSongs(): List<SongUi>
    suspend fun recentPlays(): List<SongUi>
    suspend fun playlistDetail(id: Long, offset: Int, limit: Int): PlaylistDetailUi
    suspend fun createPlaylist(name: String): PlaylistUi
    suspend fun deletePlaylist(id: Long)
    suspend fun setPlaylistSubscribed(id: Long, subscribed: Boolean)
    suspend fun addSongsToPlaylist(id: Long, songs: List<SongUi>)
    suspend fun removeSongsFromPlaylist(id: Long, songs: List<SongUi>)
    suspend fun recentSelections(): List<SongUi>

    suspend fun loginWithCookie(raw: String): AccountUi
    suspend fun createQrChallenge(): QrLoginUiState
    suspend fun pollQrChallenge(state: QrLoginUiState): QrLoginUiState
    suspend fun logout()
    suspend fun refreshAccount(): AccountUi?
    suspend fun setLiked(song: SongUi, liked: Boolean)
    suspend fun lyricPreview(song: SongUi): local.salt.netease.ui.model.LyricPreviewUi
    suspend fun setQuality(level: String)
    fun setPlaybackReporting(enabled: Boolean)
    fun playbackReportingEnabled(): Boolean
    fun hostDiagnostics(): HostDiagnostics
    fun uiSettings(): UiSettings
    fun writeUiSettings(settings: UiSettings)
    suspend fun clearCache(): Long
    suspend fun cacheUsage(): Long

    suspend fun playQueue(songs: List<SongUi>, startIndex: Int)
    fun openSaltPlayer()
    fun togglePlayback()
    fun nextPlayback()
    fun previousPlayback()
    fun pausePlayback()
}
