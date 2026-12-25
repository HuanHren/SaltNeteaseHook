package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.idObjectsJson
import local.salt.netease.ncmapi.internal.idsJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.bool
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.ChorusSegment
import local.salt.netease.ncmapi.model.DynamicCoverMetadata
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.transport.RequestCrypto
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.privilegeFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class SongApi internal constructor(private val transport: NcmTransport) {
    public suspend fun detail(songId: Long): Song = details(listOf(songId)).firstOrNull()
        ?: throw NcmException(NcmException.Kind.NOT_FOUND, "The song detail was not returned", businessCode = 404)

    /** A sparse queue item may omit artwork. Resolve only the exact authorized song's metadata,
     * never a guessed album or search match, and never use cookies from a new account. */
    public suspend fun artworkForSession(songId: Long, session: SessionInfo): String? {
        require(songId > 0 && session.loggedIn == (session.accountId != null))
        return songBatch(listOf(songId), session)[songId]?.album?.pictureUrl
    }

    public suspend fun details(songIds: List<Long>, batchSize: Int = 500): List<Song> {
        require(songIds.isNotEmpty()) { "songIds must not be empty" }
        require(songIds.all { it > 0 }) { "song ids must be positive" }
        require(batchSize in 1..500) { "batchSize must be in 1..500" }
        val result = linkedMapOf<Long, Song>()
        songIds.chunked(batchSize).forEach { batch -> result += songBatch(batch) }
        return songIds.mapNotNull(result::get)
    }

    public suspend fun similarSongs(songId: Long, limit: Int = 30, offset: Int = 0): List<Song> {
        require(songId > 0 && limit in 1..50 && offset >= 0)
        return transport.request(NcmRequest("/weapi/v1/discovery/simiSong",
            mapOf("songid" to songId, "limit" to limit, "offset" to offset),
            sessionMode = SessionMode.OPTIONAL)).body.objects("songs")
            .map { songFrom(it) }.filter { it.id > 0 }.distinctBy { it.id }
    }

    public suspend fun relatedPlaylists(songId: Long, limit: Int = 30, offset: Int = 0): List<PlaylistBrief> {
        require(songId > 0 && limit in 1..50 && offset >= 0)
        return transport.request(NcmRequest("/weapi/discovery/simiPlaylist",
            mapOf("songid" to songId, "limit" to limit, "offset" to offset),
            sessionMode = SessionMode.OPTIONAL)).body.objects("playlists")
            .map(::playlistFrom).filter { it.id > 0 }.distinctBy { it.id }
    }

    // These service payloads vary by response version. Keep lossless structured results
    // until a verified schema for each block is available. Never infer availability.
    public suspend fun wikiSummary(songId: Long): JsonObject =
        songMetadata("/api/song/play/about/block/page", songId)
    public suspend fun creators(songId: Long): JsonObject =
        songMetadata("/api/song/creators", songId)
    public suspend fun musicDetails(songId: Long): JsonObject =
        songMetadata("/api/song/music/detail/get", songId)
    public suspend fun dynamicCover(songId: Long, expectedAccountId: Long? = null, expectedGeneration: Long? = null): JsonObject {
        require(songId > 0)
        return transport.request(NcmRequest("/api/songplay/dynamic-cover",
            mapOf("songId" to songId), sessionMode = SessionMode.REQUIRED,
            crypto = RequestCrypto.EAPI, maxRetries = 0,
            expectedAccountId = expectedAccountId, expectedGeneration = expectedGeneration)).body
    }

    /** Community schema identifies a short-lived, signed videoPlayUrl. Do not cache or display it. */
    public suspend fun dynamicCoverMetadata(songId: Long, expectedAccountId: Long? = null,
        expectedGeneration: Long? = null): DynamicCoverMetadata? {
        val data = dynamicCover(songId, expectedAccountId, expectedGeneration).obj("data") ?: return null
        val raw = data.string("videoPlayUrl") ?: return null
        if (raw.length > 8192) return null
        val uri = try { java.net.URI(raw) } catch (_: java.net.URISyntaxException) { return null }
        if (!uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank()
            || uri.userInfo != null || uri.fragment != null || uri.rawPath.isNullOrBlank()) return null
        return DynamicCoverMetadata(
            data.int("height")?.takeIf { it in 1..16384 },
            data.int("weight")?.takeIf { it in 1..16384 },
            data.bool("needTransition"),
        )
    }
    public suspend fun chorus(songId: Long): JsonObject {
        require(songId > 0)
        return metadata("/api/song/chorus", mapOf("ids" to idsJson(listOf(songId))))
    }
    public suspend fun chorusSegment(songId: Long, durationMs: Long? = null): ChorusSegment? {
        val response = chorus(songId)
        val matches = (response.objects("chorus") + response.objects("data"))
            .filter { it.long("id") == songId }
            .mapNotNull { row ->
                val start = row.long("startTime") ?: return@mapNotNull null
                val end = row.long("endTime") ?: return@mapNotNull null
                if (start < 0 || end <= start || (durationMs != null && durationMs > 0 && end > durationMs))
                    return@mapNotNull null
                ChorusSegment(songId, start, end)
            }.distinct()
        return matches.singleOrNull()
    }

    /** Bounded, plain-text subset of the documented summary blocks; no actions, links,
     * cover requests, arbitrary JSON rendering or detailed wiki reconstruction. */
    public suspend fun wikiSummaryText(songId: Long): List<String> {
        val data = wikiSummary(songId).obj("data") ?: return emptyList()
        fun texts(item: JsonObject): List<String> {
            val ui = item.obj("uiElement") ?: return emptyList()
            return listOfNotNull(ui.obj("mainTitle")?.string("title")) +
                ui.objects("descriptions").mapNotNull { it.string("description") } +
                ui.objects("subTitles").mapNotNull { it.string("title") }
        }
        val output = mutableListOf<String>()
        fun add(item: JsonObject) {
            texts(item).forEach { value ->
                val safe = value.trim().take(400)
                if (safe.isNotBlank() && safe !in output && output.size < 20) output += safe
            }
        }
        data.objects("blocks").take(16).forEach { block ->
            add(block)
            block.objects("creatives").take(16).forEach { creative ->
                add(creative)
                creative.objects("resources").take(16).filter { it.bool("valid") != false }.forEach(::add)
            }
        }
        return output
    }

    public suspend fun wikiInfo(songId: Long): JsonObject {
        require(songId > 0)
        val ext = buildJsonObject {
            put("states", buildJsonObject {
                put("playingResource", buildJsonObject {
                    put("current", songId)
                    put("scene", "songWiki")
                })
            })
        }
        return metadata("/api/link/page/parent/relation/construct/info",
            mapOf("extJson" to ext.toString(), "positionCode" to "songWikiMainPosition"))
    }

    private suspend fun songMetadata(path: String, songId: Long): JsonObject {
        require(songId > 0)
        return metadata(path, mapOf("songId" to songId))
    }

    private suspend fun metadata(path: String, fields: Map<String, Any>): JsonObject =
        transport.request(NcmRequest(path, fields, sessionMode = SessionMode.OPTIONAL,
            crypto = RequestCrypto.EAPI)).body

    internal suspend fun songBatch(songIds: List<Long>, session: SessionInfo? = null): Map<Long, Song> {
        val response = transport.request(
            NcmRequest(
                path = "/weapi/v3/song/detail",
                sessionMode = when {
                    session == null -> SessionMode.OPTIONAL
                    session.loggedIn -> SessionMode.REQUIRED
                    else -> SessionMode.NONE
                },
                expectedAccountId = session?.takeIf { it.loggedIn }?.accountId,
                expectedGeneration = session?.takeIf { it.loggedIn }?.generation,
                maxRetries = if (session == null) null else 0,
                data = mapOf("ids" to idsJson(songIds), "c" to idObjectsJson(songIds)),
            ),
        )
        val privileges = response.body.objects("privileges").map(::privilegeFrom).associateBy { it.id }
        return response.body.objects("songs")
            .map { songFrom(it, privileges) }
            .filter { it.id != 0L }
            .associateBy { it.id }
    }
}
