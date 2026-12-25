package local.salt.netease.ncmapi.model

import kotlinx.serialization.Serializable

public enum class SearchType(public val wireValue: Int) {
    SONG(1),
    ALBUM(10),
    ARTIST(100),
    PLAYLIST(1000),
}

public sealed interface SearchResults {
    public val offset: Int
    public val limit: Int
    public val hasMore: Boolean

    public data class Songs(
        val items: List<Song>,
        override val offset: Int,
        override val limit: Int,
        override val hasMore: Boolean,
        val songCount: Int? = null,
    ) : SearchResults

    public data class Albums(
        val items: List<Album>,
        override val offset: Int,
        override val limit: Int,
        override val hasMore: Boolean,
        val albumCount: Int? = null,
    ) : SearchResults

    public data class Artists(
        val items: List<Artist>,
        override val offset: Int,
        override val limit: Int,
        override val hasMore: Boolean,
        val artistCount: Int? = null,
    ) : SearchResults

    public data class Playlists(
        val items: List<PlaylistBrief>,
        override val offset: Int,
        override val limit: Int,
        override val hasMore: Boolean,
        val playlistCount: Int? = null,
    ) : SearchResults
}

public data class SearchSuggestion(
    val keyword: String,
    val type: SearchType? = null,
)

public data class HotSearch(
    val keyword: String,
    val score: Long? = null,
    val content: String? = null,
    val iconUrl: String? = null,
)

@Serializable
public data class SearchHistoryEntry(
    val accountId: Long?,
    val generation: Long,
    val keyword: String,
    val updatedAtEpochMs: Long,
)

public data class SearchMatch(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<PlaylistBrief> = emptyList(),
)
