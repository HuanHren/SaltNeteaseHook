package local.salt.netease.ncmapi.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import local.salt.netease.ncmapi.internal.albumFrom
import local.salt.netease.ncmapi.internal.artistFrom
import local.salt.netease.ncmapi.internal.bool
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.HotSearch
import local.salt.netease.ncmapi.model.Page
import local.salt.netease.ncmapi.model.SearchHistoryEntry
import local.salt.netease.ncmapi.model.SearchResults
import local.salt.netease.ncmapi.model.SearchSuggestion
import local.salt.netease.ncmapi.model.SearchType
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class SearchApi internal constructor(
    private val transport: NcmTransport,
    private val sessions: AccountSession,
    private val historyStore: SearchHistoryStore,
) {
    public suspend fun search(
        keyword: String,
        type: SearchType,
        limit: Int = 30,
        offset: Int = 0,
    ): SearchResults {
        require(keyword.isNotBlank()) { "keyword must not be blank" }
        require(limit in 1..100 && offset >= 0) { "invalid search page" }
        val response = transport.request(
            NcmRequest(
                path = "/weapi/search/get",
                sessionMode = SessionMode.OPTIONAL,
                data = mapOf(
                    "s" to keyword.trim(),
                    "type" to type.wireValue.toString(),
                    "limit" to limit.toString(),
                    "offset" to offset.toString(),
                ),
            ),
        )
        val result = response.body.obj("result") ?: response.body
        val hasMore = result.bool("hasMore") ?: response.body.bool("hasMore") ?: false
        return when (type) {
            SearchType.SONG -> SearchResults.Songs(
                result.objects("songs").map { songFrom(it) }, offset, limit, hasMore,
                result.int("songCount"),
            )
            SearchType.ALBUM -> SearchResults.Albums(
                result.objects("albums").map(::albumFrom), offset, limit, hasMore,
                result.int("albumCount"),
            )
            SearchType.ARTIST -> SearchResults.Artists(
                result.objects("artists").map(::artistFrom), offset, limit, hasMore,
                result.int("artistCount"),
            )
            SearchType.PLAYLIST -> SearchResults.Playlists(
                result.objects("playlists").map(::playlistFrom), offset, limit, hasMore,
                result.int("playlistCount"),
            )
        }
    }

    public suspend fun searchSongs(keyword: String, limit: Int = 30, offset: Int = 0): Page<local.salt.netease.ncmapi.model.Song> =
        (search(keyword, SearchType.SONG, limit, offset) as SearchResults.Songs).let {
            Page(it.items, offset, limit, it.hasMore, it.songCount)
        }

    public suspend fun searchAlbums(keyword: String, limit: Int = 30, offset: Int = 0): Page<local.salt.netease.ncmapi.model.Album> =
        (search(keyword, SearchType.ALBUM, limit, offset) as SearchResults.Albums).let {
            Page(it.items, offset, limit, it.hasMore, it.albumCount)
        }

    public suspend fun searchArtists(keyword: String, limit: Int = 30, offset: Int = 0): Page<local.salt.netease.ncmapi.model.Artist> =
        (search(keyword, SearchType.ARTIST, limit, offset) as SearchResults.Artists).let {
            Page(it.items, offset, limit, it.hasMore, it.artistCount)
        }

    public suspend fun searchPlaylists(keyword: String, limit: Int = 30, offset: Int = 0): Page<local.salt.netease.ncmapi.model.PlaylistBrief> =
        (search(keyword, SearchType.PLAYLIST, limit, offset) as SearchResults.Playlists).let {
            Page(it.items, offset, limit, it.hasMore, it.playlistCount)
        }

    public suspend fun suggestions(keyword: String): List<SearchSuggestion> {
        require(keyword.isNotBlank()) { "keyword must not be blank" }
        val response = transport.request(
            NcmRequest("/weapi/search/suggest/keyword", mapOf("s" to keyword.trim()),
                sessionMode = SessionMode.OPTIONAL),
        )
        val result = response.body.obj("result") ?: response.body
        return result.objects("allMatch").mapNotNull { item ->
            val word = item.string("keyword") ?: item.string("name") ?: return@mapNotNull null
            val type = SearchType.entries.firstOrNull { it.wireValue == item.int("type") }
            SearchSuggestion(word, type)
        }
    }

    public suspend fun hotSearches(): List<HotSearch> {
        val response = transport.request(NcmRequest("/weapi/search/hot/detail",
            sessionMode = SessionMode.OPTIONAL))
        return response.body.objects("data").mapNotNull { item ->
            val word = item.string("searchWord") ?: return@mapNotNull null
            HotSearch(word, item.long("score"), item.string("content"), item.string("iconUrl"))
        }
    }

    public fun history(): Flow<List<SearchHistoryEntry>> = flow {
        val token = sessions.token(requireLogin = false)
        emitAll(historyStore.observe(token.accountId, token.generation))
    }

    public suspend fun addHistory(keyword: String) {
        require(keyword.isNotBlank() && keyword.trim().length <= 100) { "invalid history keyword" }
        val token = sessions.token(requireLogin = false)
        historyStore.add(token.accountId, token.generation, keyword.trim())
    }

    public suspend fun clearHistory() {
        val token = sessions.token(requireLogin = false)
        historyStore.clear(token.accountId, token.generation)
    }

    public suspend fun removeHistory(keyword: String) {
        val token = sessions.token(requireLogin = false)
        historyStore.remove(token.accountId, token.generation, keyword)
    }
}
