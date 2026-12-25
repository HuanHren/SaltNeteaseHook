package local.salt.netease.ncmapi.api

import kotlinx.coroutines.flow.Flow
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.array
import local.salt.netease.ncmapi.internal.privilegeFrom
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.model.SongPrivilege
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

    /** Modern mobile song and lyric lookup. The service's resource wrapper is unwrapped
     * without changing its permission/privilege state. */
    public suspend fun modernSongs(keyword: String, limit: Int = 30, offset: Int = 0,
        lyrics: Boolean = false): Page<local.salt.netease.ncmapi.model.Song> {
        require(keyword.isNotBlank() && limit in 1..100 && offset >= 0)
        val fields = mutableMapOf<String, Any>("keyword" to keyword.trim(), "limit" to limit, "offset" to offset)
        if (!lyrics) fields["scene"] = "normal"
        val body = transport.request(NcmRequest(
            if (lyrics) "/weapi/search/resource/lyric" else "/weapi/search/song/list/page",
            fields, sessionMode = SessionMode.OPTIONAL,
        )).body
        val result = body.obj("data") ?: body.obj("result") ?: body
        val rawResources = result.array("resources") ?: throw NcmException(NcmException.Kind.DECODE,
            "The modern search response omitted resources")
        val resources = result.objects("resources")
        val songs = resources.mapNotNull { item ->
            val resource = item.obj("resource") ?: item
            val data = resource.obj("songData") ?: resource.obj("simpleSongData")
                ?: resource.obj("song") ?: resource
            val id = data.long("id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val candidates = listOfNotNull(
                data.obj("privilege"), data.obj("privileges"),
                resource.obj("privilege"), resource.obj("privileges"),
                item.obj("privilege"), item.obj("privileges"),
            ).map(::privilegeFrom).filter { it.id == 0L || it.id == id }
            // A denied state is never erased by a more permissive wrapper. Missing fields
            // remain unknown rather than making the search hit a confirmed playable song.
            val privilege = candidates.takeIf { it.isNotEmpty() }?.let { values ->
                SongPrivilege(id = id,
                    fee = values.firstNotNullOfOrNull { it.fee },
                    payed = values.firstNotNullOfOrNull { it.payed },
                    maxBitrate = values.firstNotNullOfOrNull { it.maxBitrate },
                    playMaxBitrate = values.mapNotNull { it.playMaxBitrate }.minOrNull(),
                    downloadMaxBitrate = values.mapNotNull { it.downloadMaxBitrate }.minOrNull(),
                    flag = values.firstNotNullOfOrNull { it.flag },
                    st = values.mapNotNull { it.st }.minOrNull())
            }
            songFrom(data, privilege?.let { mapOf(id to it) }.orEmpty()).let { song ->
                song.copy(privilege = privilege, playable = privilege?.st?.let { it >= 0 } ?: false)
            }
        }.groupBy { it.id }.values.map { duplicates ->
            // If the service repeats an ID with inconsistent metadata, the most restrictive
            // explicit privilege wins rather than whichever duplicate appeared first.
            duplicates.minBy { it.privilege?.st ?: Int.MAX_VALUE }
        }
        if (rawResources.isNotEmpty() && songs.isEmpty()) throw NcmException(NcmException.Kind.DECODE,
            "The modern search response contained no recognizable songs")
        if (resources.isEmpty() && result.bool("hasMore") == true) throw NcmException(NcmException.Kind.DECODE,
            "The modern search response did not make pagination progress")
        return Page(songs, offset, limit,
            resources.isNotEmpty() && (result.bool("hasMore") ?: false),
            result.int("totalCount") ?: result.int("songCount"))
    }

    /** Normal song search may fall back to the existing normal endpoint only on an
     * unsupported/malformed modern contract; not on auth, permission or rate rejection. */
    public suspend fun songsWithVerifiedFallback(keyword: String, limit: Int = 30, offset: Int = 0): Page<Song> = try {
        modernSongs(keyword, limit, offset)
    } catch (error: NcmException) {
        if (!isSearchContractUnavailable(error)) throw error
        searchSongs(keyword, limit, offset).let { page ->
            page.copy(items = page.items.filter { it.id > 0 }.distinctBy { it.id }.map { song ->
                song.copy(playable = song.privilege?.st?.let { it >= 0 } ?: false)
            })
        }
    }

    /** Mobile suggestions fall back only for absent/unsupported shape, never access failures. */
    public suspend fun suggestionsWithVerifiedFallback(keyword: String): List<SearchSuggestion> {
        val modern = try {
            mobileSuggestions(keyword)
        } catch (error: NcmException) {
            if (!isSearchContractUnavailable(error)) throw error
            emptyList()
        }
        return modern.ifEmpty { suggestions(keyword) }
    }

    private fun isSearchContractUnavailable(error: NcmException) =
        error.kind in setOf(NcmException.Kind.NOT_FOUND, NcmException.Kind.UNSUPPORTED, NcmException.Kind.DECODE)

    public suspend fun defaultKeyword(): String? {
        val body = transport.request(NcmRequest("/api/search/defaultkeyword/get",
            crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI,
            sessionMode = SessionMode.OPTIONAL)).body
        return body.obj("data")?.let { it.string("realkeyword") ?: it.string("showKeyword") }
    }

    public suspend fun mobileSuggestions(keyword: String): List<SearchSuggestion> {
        require(keyword.isNotBlank())
        val body = transport.request(NcmRequest("/weapi/search/suggest/keyword/get",
            mapOf("keyword" to keyword.trim()), sessionMode = SessionMode.OPTIONAL)).body
        val result = body.obj("data") ?: body.obj("result") ?: body
        val items = result.objects("resources").ifEmpty { result.objects("allMatch") }
            .ifEmpty { result.objects("suggestions") }
        return items.mapNotNull { item ->
            val resource = item.obj("resource") ?: item
            val song = resource.obj("simpleSongData")
            val word = resource.string("keyword") ?: resource.string("name")
                ?: song?.string("name") ?: return@mapNotNull null
            val type = if (song != null) SearchType.SONG else
                SearchType.entries.firstOrNull { it.wireValue == resource.int("type") }
            SearchSuggestion(word, type)
        }.distinctBy { it.keyword }
    }

    public suspend fun multiMatch(keyword: String): local.salt.netease.ncmapi.model.SearchMatch {
        require(keyword.isNotBlank())
        val body = transport.request(NcmRequest("/weapi/search/suggest/multimatch",
            mapOf("type" to 1, "s" to keyword.trim()), sessionMode = SessionMode.OPTIONAL)).body
        val result = body.obj("result") ?: body
        return local.salt.netease.ncmapi.model.SearchMatch(
            result.objects("song").map { songFrom(it) }.filter { it.id > 0 }.distinctBy { it.id }.map { it.copy(playable = it.privilege?.st?.let { st -> st >= 0 } ?: false) },
            result.objects("album").map(::albumFrom).filter { it.id > 0 }.distinctBy { it.id },
            result.objects("artist").map(::artistFrom).filter { it.id > 0 }.distinctBy { it.id },
            result.objects("playlist").map(::playlistFrom).filter { it.id > 0 }.distinctBy { it.id },
        )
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
        val response = transport.request(NcmRequest("/weapi/hotsearchlist/get",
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
