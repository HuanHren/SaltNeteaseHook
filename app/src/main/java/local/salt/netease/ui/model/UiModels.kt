package local.salt.netease.ui.model

import local.salt.netease.playback.PlaybackState
import local.salt.netease.ncmapi.model.QrChallenge
import kotlinx.serialization.Serializable

enum class Destination(val label: String) {
    Discover("发现"),
    Search("搜索"),
    Library("音乐库"),
    Mine("我的")
}

enum class SearchType(val label: String, val apiValue: Int) {
    Song("歌曲", 1),
    Lyric("歌词", 1006),
    All("综合", 0),
    Album("专辑", 10),
    Artist("歌手", 100),
    Playlist("歌单", 1000)
}

@Serializable
data class SongUi(
    val entryId: String,
    val songId: Long,
    val title: String,
    val artists: String,
    val album: String,
    val coverUrl: String?,
    val durationMs: Long,
    val playable: Boolean,
    val unavailableReason: String? = null,
    val recommendReason: String? = null,
    val liked: Boolean? = null,
    val playAuthorizationUnverified: Boolean = false,
)

data class PlaylistUi(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creator: String,
    val createdByMe: Boolean,
    val subscribed: Boolean,
    val creatorId: Long? = null,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val rankingPreview: List<local.salt.netease.ncmapi.model.RankingTrackPreview> = emptyList(),
    val rankingUpdateFrequency: String? = null,
    val rankingRecommended: Boolean? = null,
    val rankingToplistType: String? = null,
)

data class PlaylistDetailUi(
    val playlist: PlaylistUi,
    val songs: List<SongUi>,
    val loadedCount: Int,
    val totalCount: Int,
    val updatedAt: Long
)

data class AccountUi(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
    val vip: Boolean,
    val signature: String? = null,
    val vipType: Int? = null,
)

data class SearchPage(
    val artists: List<ArtistUi> = emptyList(),
    val albums: List<AlbumUi> = emptyList(),
    val songs: List<SongUi> = emptyList(),
    val playlists: List<PlaylistUi> = emptyList(),
    val titles: List<String> = emptyList(),
    val totalCount: Int,
    val nextOffset: Int
)

data class ArtistUi(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val musicSize: Int,
    val albumSize: Int,
)

data class AlbumUi(
    val id: Long,
    val name: String,
    val artist: String,
    val coverUrl: String?,
    val size: Int,
)

data class ArtistDetailUi(
    val artist: ArtistUi,
    val songs: List<SongUi>,
    val albums: List<AlbumUi>,
)

data class AlbumDetailUi(
    val album: AlbumUi,
    val songs: List<SongUi>,
)

data class RoamResult(
    val supported: Boolean,
    val songs: List<SongUi> = emptyList(),
    val cursor: String? = null,
    val message: String? = null
)

data class HandoffUiState(
    val stage: PlaybackState = PlaybackState.IDLE,
    val requestId: String? = null,
    val queueId: String? = null,
    val currentEntryId: String? = null,
    val acceptedCount: Int = 0,
    val skippedCount: Int = 0,
    val actualQuality: String? = null,
    val title: String? = null,
    val artists: String? = null,
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val playing: Boolean = false,
    val message: String? = null
)

data class DiscoverUiState(
    val dailySongs: List<SongUi> = emptyList(),
    val homeNewSongs: List<SongUi> = emptyList(),
    val homeNewAlbums: List<AlbumUi> = emptyList(),
    val homeNewMusicLoading: Boolean = false,
    val homeNewMusicError: String? = null,
    val dailyFeedbackPending: Boolean = false,
    val discoveryExtras: DiscoveryExtras = DiscoveryExtras(),
    val roamMode: local.salt.netease.ncmapi.model.RoamingMode = local.salt.netease.ncmapi.model.RoamingMode.DEFAULT,
    val roamScene: String? = null,
    val dailyLoading: Boolean = false,
    val dailyError: String? = null,
    val recommended: List<PlaylistUi> = emptyList(),
    val rankings: List<PlaylistUi> = emptyList(),
    val hot: List<PlaylistUi> = emptyList(),
    val recommendationError: String? = null,
    val roam: RoamResult? = null,
    val roamLoading: Boolean = false,
    val recentSelections: List<SongUi> = emptyList(),
    val recentPlays: List<SongUi> = emptyList(),
    val personalFmSongs: List<SongUi> = emptyList(),
    val personalFmLoading: Boolean = false,
    val fmTrashPending: Boolean = false,
    val fmTrashMessage: String? = null,
    val personalFmError: String? = null,
    val playbackError: String? = null,
    val handoff: HandoffUiState = HandoffUiState()
)

data class SearchSuggestionUi(val keyword: String, val type: SearchType? = null)

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    val type: SearchType = SearchType.Song,
    val suggestions: List<SearchSuggestionUi> = emptyList(),
    val history: List<String> = emptyList(),
    val hot: List<String> = emptyList(),
    val defaultKeyword: String? = null,
    val result: SearchPage? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null
)

data class LibraryUiState(
    val created: List<PlaylistUi> = emptyList(),
    val collected: List<PlaylistUi> = emptyList(),
    val likedSongs: List<SongUi> = emptyList(),
    val likedIds: Set<Long> = emptySet(),
    val recent: List<SongUi> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val detail: PlaylistDetailUi? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val operationPending: Boolean = false,
    val query: String = "",
    val sort: LibrarySort = LibrarySort.DEFAULT,
    val handoff: HandoffUiState = HandoffUiState(),
    val artists: List<local.salt.netease.ncmapi.model.Artist> = emptyList(),
    val albums: List<local.salt.netease.ncmapi.model.Album> = emptyList(),
    val collectionKind: String? = null,
    val collectionOffset: Int = 0,
    val collectionHasMore: Boolean = false,
    val collectionLoading: Boolean = false,
    val collectionError: String? = null,
)

enum class LibrarySort(val label: String) {
    DEFAULT("默认"),
    NAME("名称"),
    COUNT("曲目数"),
    CREATOR("创建者"),
}

data class MineUiState(
    val account: AccountUi? = null,
    val accountLoading: Boolean = false,
    val accountError: String? = null,
    val hostInstalled: Boolean = false,
    val hostVersion: String = "未知",
    val hostCompatible: Boolean = false,
    val queueCapability: Boolean = false,
    val playbackCapability: Boolean = false,
    val quality: String = "exhigh",
    val cacheBytes: Long = 0L,
    val coverCacheBytes: Long = -1L,
    val managedCache: local.salt.netease.audio.ManagedCacheStatus? = null,
    val cacheUpdating: Boolean = false,
    val cacheMessage: String? = null,
    val cacheError: String? = null,
    val glassEnabled: Boolean = true,
    val reduceMotion: Boolean = false,
    val darkTheme: Boolean? = null,
    val qrLogin: QrLoginUiState = QrLoginUiState(),
    val playbackReportingEnabled: Boolean = false,
    val diagnostics: List<String> = emptyList(),
    val accountLevel: local.salt.netease.ncmapi.model.AccountLevel? = null,
    val vipDetails: local.salt.netease.ncmapi.model.VipDetails? = null,
    val vipLoading: Boolean = false,
    val vipError: String? = null,
    val report: local.salt.netease.ncmapi.model.ListeningReport? = null,
    val reportLoading: Boolean = false,
    val reportError: String? = null,
)

data class QrLoginUiState(
    val challenge: QrChallenge? = null,
    val status: String = "未开始",
    val waiting: Boolean = false,
    val expired: Boolean = false,
    val error: String? = null
) {
    val qrUrl: String? get() = challenge?.loginUrl
}

data class LyricPreviewUi(
    val original: String? = null,
    val yrc: String? = null,
    val translated: String? = null,
    val romanized: String? = null,
    val yrcTranslated: String? = null,
    val yrcRomanized: String? = null,
    val lines: List<TimedLyricLineUi> = emptyList(),
    val error: String? = null,
)

data class TimedLyricLineUi(
    val startMs: Long,
    val text: String,
    val translated: String = "",
    val romanized: String = "",
)

data class HostDiagnostics(
    val installed: Boolean = false,
    val version: String = "未知",
    val compatible: Boolean = false,
    val queue: Boolean = false,
    val playback: Boolean = false,
)

data class UiSettings(
    val glassEnabled: Boolean = true,
    val reduceMotion: Boolean = false,
    val darkTheme: Boolean? = null,
    val quality: String = "exhigh",
)

data class SongMetadataUi(
    val detail: SongUi,
    val maxPlayableBitrate: Long? = null,
    val similar: List<SongUi> = emptyList(),
    val related: List<PlaylistUi> = emptyList(),
)
