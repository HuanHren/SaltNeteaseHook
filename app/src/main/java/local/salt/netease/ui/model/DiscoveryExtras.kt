package local.salt.netease.ui.model

/** A section explicitly loaded by the listener; public and personalized results stay independent. */
enum class DiscoverySection(val title: String) {
    BANNERS("发现精选"),
    STYLES("曲风探索"),
    STYLE_PREFERENCES("我的曲风偏好"),
    RANKINGS("榜单详情"),
    ARTIST_RANKINGS("歌手榜"),
    NEW_SONGS("新歌速递"),
    NEW_ALBUMS("新碟上架"),
    CATEGORIES("歌单分类"),
    QUALITY("精品歌单"),
    FOLLOWED("关注歌手新歌"),
    HISTORY("历史日推"),
    SIMILAR("相似歌曲"),
}

data class DiscoveryExtras(
    val section: DiscoverySection? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val songs: List<SongUi> = emptyList(),
    val albums: List<AlbumUi> = emptyList(),
    val playlists: List<PlaylistUi> = emptyList(),
    val banners: List<local.salt.netease.ncmapi.model.DiscoveryBanner> = emptyList(),
    val choiceLabels: Map<String, String> = emptyMap(),
    val choices: List<String> = emptyList(),
    val selected: String? = null,
    val rankingSummaries: Map<Long, String> = emptyMap(),
    val artistRankings: List<local.salt.netease.ncmapi.model.ArtistRanking> = emptyList(),
    val nextCursor: Long? = null,
    val loadingMore: Boolean = false,
    val moreError: String? = null,
)

/** Homepage previews are deliberately bounded. Full results live on dedicated routes. */
fun DiscoverUiState.homePreviewSongGroups(): List<List<SongUi>> =
    homeNewSongs.distinctBy { it.songId }.take(9).chunked(3)

fun DiscoverUiState.homePreviewAlbumGroups(): List<List<AlbumUi>> =
    homeNewAlbums.distinctBy { it.id }.take(9).chunked(3)


/** Three columns in service order; do not add invisible duplicate or fake rows. */
fun List<PlaylistUi>.playlistGridRows(): List<List<PlaylistUi>> =
    filter { it.id > 0 }.distinctBy { it.id }.chunked(3)

data class RankingPreviewGroups(val withPreview: List<PlaylistUi>, val withoutPreview: List<PlaylistUi>)

fun List<PlaylistUi>.rankingPreviewGroups(): RankingPreviewGroups {
    val (withPreview, withoutPreview) = filter { it.id > 0 }.distinctBy { it.id }
        .partition { it.rankingPreview.isNotEmpty() }
    return RankingPreviewGroups(withPreview, withoutPreview)
}
