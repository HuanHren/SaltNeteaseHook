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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import local.salt.netease.ncmapi.session.SessionInfo

/** UI-facing facade. Netease protocol, audio delivery and host IPC remain behind this boundary. */
private val AnonymousSessionScope: StateFlow<SessionInfo> = MutableStateFlow(SessionInfo())

/** AccountUi can stay equal across a new login. Reset even when only the session changes. */
internal data class LibraryIdentity(val userId: Long?, val session: SessionInfo) {
    // During login the session changes before the profile is available. Clear old data
    // immediately, but do not request private lists for a mismatched pair.
    val ready: Boolean get() = if (session.loggedIn) userId != null && userId == session.accountId
        else userId == null || session == SessionInfo()
}

internal fun BridgeRepository.libraryIdentity() = LibraryIdentity(account.value?.userId, accountSessions.value)

internal fun BridgeRepository.libraryIdentities() =
    account.combine(accountSessions) { profile, session -> LibraryIdentity(profile?.userId, session) }
        .filter { it == libraryIdentity() }
        .distinctUntilChanged()

interface BridgeRepository {
    /** Credential-free identity, including re-login of the same account. */
    val accountSessions: StateFlow<SessionInfo> get() = AnonymousSessionScope
    val account: StateFlow<AccountUi?>
    val handoff: StateFlow<HandoffUiState>

    suspend fun trashFmSong(target: local.salt.netease.ui.model.FmTrashTarget) {
        throw UnsupportedOperationException("私人 FM 垃圾桶暂不可用")
    }
    suspend fun dailySongs(): List<SongUi>
    suspend fun recommendedPlaylists(): List<PlaylistUi>
    suspend fun rankings(): List<PlaylistUi>
    suspend fun hotPlaylists(): List<PlaylistUi>
    suspend fun personalFm(): List<SongUi>
    suspend fun personalRoam(cursor: String? = null): RoamResult
    suspend fun refreshDailySongs(): List<SongUi> = dailySongs()
    suspend fun dislikeDailySong(songId: Long, scope: SessionInfo): SongUi? =
        throw UnsupportedOperationException("每日推荐反馈暂不可用")
    suspend fun discoverExtras(
        section: local.salt.netease.ui.model.DiscoverySection,
        selection: String? = null,
    ): local.salt.netease.ui.model.DiscoveryExtras =
        throw UnsupportedOperationException("当前发现分区暂不可用")
    suspend fun discoverMore(section: local.salt.netease.ui.model.DiscoverySection, selection: String?, cursor: Long): local.salt.netease.ui.model.DiscoveryExtras =
        throw UnsupportedOperationException("当前发现分区没有后续数据")
    suspend fun personalRoamMode(mode: local.salt.netease.ncmapi.model.RoamingMode, scene: String?): RoamResult =
        personalRoam()

    suspend fun defaultSearchKeyword(): String? = null
    suspend fun typedSearchSuggestions(query: String): List<local.salt.netease.ui.model.SearchSuggestionUi> =
        searchSuggestions(query).map { local.salt.netease.ui.model.SearchSuggestionUi(it) }
    suspend fun heartModeBatch(accountId: Long, playlistId: Long, seedSongId: Long): local.salt.netease.ui.model.HeartModeBatch =
        throw UnsupportedOperationException("当前服务暂不支持心动模式")
    suspend fun playHeartModeBatch(batch: local.salt.netease.ui.model.HeartModeBatch) {
        throw UnsupportedOperationException("当前服务暂不支持心动模式")
    }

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
    suspend fun renewAccount(): AccountUi? = refreshAccount()
    suspend fun vipDetails(): local.salt.netease.ncmapi.model.VipDetails =
        throw UnsupportedOperationException("Vip details unavailable")
    suspend fun accountLevel(): local.salt.netease.ncmapi.model.AccountLevel =
        throw UnsupportedOperationException("Account level unavailable")
    suspend fun listeningReport(period: local.salt.netease.ncmapi.model.ListeningPeriod): local.salt.netease.ncmapi.model.ListeningReport =
        throw UnsupportedOperationException("Listening report unavailable")
    fun captureAccountScope(): SessionInfo? = null
    suspend fun updatePlaylistName(id: Long, name: String, scope: SessionInfo) { throw UnsupportedOperationException("Playlist editing unavailable") }
    suspend fun updatePlaylistDescription(id: Long, desc: String, scope: SessionInfo) { throw UnsupportedOperationException("Playlist editing unavailable") }
    suspend fun updatePlaylistTags(id: Long, tags: List<String>, scope: SessionInfo) { throw UnsupportedOperationException("Playlist editing unavailable") }
    suspend fun importPlaylistSongIds(id: Long, ids: List<Long>, scope: SessionInfo) { throw UnsupportedOperationException("Import unavailable") }
    suspend fun reorderPlaylistTracks(id: Long, ids: List<Long>, scope: SessionInfo) { throw UnsupportedOperationException("Playlist editing unavailable") }
    suspend fun collectedArtistPage(offset: Int): local.salt.netease.ncmapi.model.Page<local.salt.netease.ncmapi.model.Artist> =
        throw UnsupportedOperationException("Collection unavailable")
    suspend fun collectedAlbumPage(offset: Int): local.salt.netease.ncmapi.model.Page<local.salt.netease.ncmapi.model.Album> =
        throw UnsupportedOperationException("Collection unavailable")
    suspend fun setArtistCollection(id: Long, subscribed: Boolean, scope: SessionInfo) { throw UnsupportedOperationException("Collection unavailable") }
    suspend fun setAlbumCollection(id: Long, subscribed: Boolean, scope: SessionInfo) { throw UnsupportedOperationException("Collection unavailable") }

    suspend fun setLiked(song: SongUi, liked: Boolean)
    suspend fun setLiked(song: SongUi, liked: Boolean, expected: SessionInfo) {
        check(accountSessions.value == expected) { "登录状态已变化，请重新确认" }
        setLiked(song, liked)
    }
    suspend fun songMetadata(song: SongUi): local.salt.netease.ui.model.SongMetadataUi =
        local.salt.netease.ui.model.SongMetadataUi(song)
    suspend fun chorusSegment(song: SongUi): local.salt.netease.ncmapi.model.ChorusSegment? =
        throw UnsupportedOperationException("副歌信息暂不可用")
    suspend fun dynamicCoverMetadata(song: SongUi): local.salt.netease.ncmapi.model.DynamicCoverMetadata? =
        throw UnsupportedOperationException("动态封面信息暂不可用")
    suspend fun wikiSummaryText(song: SongUi): List<String> =
        throw UnsupportedOperationException("音乐百科暂不可用")
    fun lyricMarkIdentity(): Pair<Long, Long>? = null
    suspend fun saveLyricMark(song: SongUi, line: local.salt.netease.ui.model.TimedLyricLineUi,
        identity: Pair<Long, Long>) {
        error("歌词摘录暂不可用")
    }
    suspend fun lyricPreview(song: SongUi): local.salt.netease.ui.model.LyricPreviewUi
    suspend fun setQuality(level: String)
    fun setPlaybackReporting(enabled: Boolean)
    fun playbackReportingEnabled(): Boolean
    fun hostDiagnostics(): HostDiagnostics
    fun uiSettings(): UiSettings
    fun writeUiSettings(settings: UiSettings)
    suspend fun clearCache(): Long
    suspend fun cacheUsage(): Long
    suspend fun coverCacheUsage(): Long = -1L
    suspend fun clearCoverCache(): Unit = throw UnsupportedOperationException("封面缓存暂不可用")
    /** Null only in legacy/test facades without the managed cache service. */
    suspend fun managedCacheStatus(): local.salt.netease.audio.ManagedCacheStatus? = null
    suspend fun selectCacheLocation(location: local.salt.netease.audio.ManagedCacheDirectory.Location):
            local.salt.netease.audio.ManagedCacheStatus = throw UnsupportedOperationException("缓存位置选择暂不可用")

    suspend fun playQueue(songs: List<SongUi>, startIndex: Int)
    fun openSaltPlayer()
    fun togglePlayback()
    fun nextPlayback()
    fun previousPlayback()
    fun pausePlayback()
}
