package local.salt.netease.ncmapi.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.bool
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.internal.privilegeFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.model.Page
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.PlaylistDetail
import local.salt.netease.ncmapi.model.PlaylistTrackPage
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.internal.idObjectsJson
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class PlaylistApi internal constructor(
    private val transport: NcmTransport,
    private val songs: SongApi,
) {
    /** Returns every track, including tracks omitted by the detail endpoint's 1000-item cap. */
    public suspend fun detail(playlistId: Long): PlaylistDetail {
        val metadata = metadata(playlistId)
        val brief = playlistFrom(metadata)
        val initial = initialTracks(metadata)
        val ids = trackIds(metadata, initial)
        val byId = initial.associateByTo(linkedMapOf()) { it.id }
        val missing = ids.filterNot(byId::containsKey)
        missing.chunked(BATCH_SIZE).forEach { batch -> byId += songs.songBatch(batch) }
        val complete = ids.map { id ->
            byId[id] ?: throw NcmException(
                NcmException.Kind.DECODE,
                "The song detail response omitted a playlist track",
            )
        }
        if (brief.trackCount > ids.size) {
            throw NcmException(NcmException.Kind.DECODE, "The playlist track id list is incomplete")
        }
        return PlaylistDetail(brief, complete, ids)
    }

    /** Fetches only the requested page, without downloading the entire playlist. */
    public suspend fun page(playlistId: Long, offset: Int, pageSize: Int = BATCH_SIZE): PlaylistTrackPage {
        require(playlistId > 0 && offset >= 0 && pageSize in 1..BATCH_SIZE)
        val metadata = metadata(playlistId)
        val brief = playlistFrom(metadata)
        val initial = initialTracks(metadata)
        val ids = trackIds(metadata, initial)
        if (brief.trackCount > ids.size) {
            throw NcmException(NcmException.Kind.DECODE, "The playlist track id list is incomplete")
        }
        val idPage = ids.drop(offset).take(pageSize)
        val initialById = initial.associateBy { it.id }
        val missing = idPage.filterNot(initialById::containsKey)
        val fetched = if (missing.isEmpty()) emptyMap() else songs.songBatch(missing)
        val all = initialById + fetched
        val items = idPage.map { id ->
            all[id] ?: throw NcmException(NcmException.Kind.DECODE, "A paged track was not returned")
        }
        return PlaylistTrackPage(
            playlist = brief,
            songs = items,
            total = ids.size,
            nextOffset = if (offset + idPage.size < ids.size) offset + idPage.size else -1,
        )
    }

    /** Pages through the stable trackIds list rather than trusting a truncated tracks array. */
    public fun trackPages(playlistId: Long, pageSize: Int = 500): Flow<Page<Song>> = flow {
        require(pageSize in 1..BATCH_SIZE) { "pageSize must be in 1..500" }
        val metadata = metadata(playlistId)
        val initial = initialTracks(metadata)
        val ids = trackIds(metadata, initial)
        if (playlistFrom(metadata).trackCount > ids.size) {
            throw NcmException(NcmException.Kind.DECODE, "The playlist track id list is incomplete")
        }
        val initialById = initial.associateBy { it.id }
        ids.chunked(pageSize).forEachIndexed { pageIndex, idPage ->
            val offset = pageIndex * pageSize
            val missing = idPage.filterNot(initialById::containsKey)
            val fetched = if (missing.isEmpty()) emptyMap() else songs.songBatch(missing)
            val all = initialById + fetched
            val items = idPage.map { id ->
                all[id] ?: throw NcmException(NcmException.Kind.DECODE, "A paged track was not returned")
            }
            emit(Page(items, offset, pageSize, offset + idPage.size < ids.size, ids.size))
        }
    }

    public suspend fun userPlaylistPage(userId: Long, limit: Int = 30, offset: Int = 0): Page<PlaylistBrief> {
        require(userId > 0 && limit in 1..1000 && offset >= 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/user/playlist",
                data = mapOf(
                    "uid" to userId.toString(),
                    "limit" to limit.toString(),
                    "offset" to offset.toString(),
                    "includeVideo" to true,
                ),
            ),
        )
        return Page(
            items = response.body.objects("playlist").map(::playlistFrom),
            offset = offset,
            limit = limit,
            hasMore = response.body.bool("hasMore") ?: response.body.bool("more") ?: false,
            total = response.body.int("total"),
        )
    }

    public fun userPlaylists(userId: Long, pageSize: Int = 100): Flow<PlaylistBrief> = flow {
        require(pageSize in 1..1000)
        var offset = 0
        while (true) {
            val page = userPlaylistPage(userId, pageSize, offset)
            page.items.forEach { emit(it) }
            if (!page.hasMore) break
            if (page.items.isEmpty()) {
                throw NcmException(NcmException.Kind.DECODE, "Playlist pagination made no progress")
            }
            offset += page.items.size
        }
    }

    public fun createdPlaylists(userId: Long, pageSize: Int = 100): Flow<PlaylistBrief> = flow {
        userPlaylists(userId, pageSize).collect { playlist ->
            if (!playlist.subscribed && playlist.creatorId == userId) emit(playlist)
        }
    }

    public fun collectedPlaylists(userId: Long, pageSize: Int = 100): Flow<PlaylistBrief> = flow {
        userPlaylists(userId, pageSize).collect { playlist ->
            if (playlist.subscribed || playlist.creatorId != userId) emit(playlist)
        }
    }

    public suspend fun create(name: String): PlaylistBrief {
        require(name.isNotBlank() && name.trim().length <= 100)
        val response = transport.request(
            NcmRequest("/weapi/playlist/create", mapOf("name" to name.trim()),
        ))
        val id = response.body.long("id")
            ?: response.body.obj("playlist")?.long("id")
            ?: throw NcmException(NcmException.Kind.DECODE, "The create-playlist response omitted id")
        return PlaylistBrief(id = id, name = name.trim(), subscribed = false)
    }

    public suspend fun delete(playlistId: Long) {
        require(playlistId > 0)
        transport.request(NcmRequest("/weapi/playlist/delete", mapOf("id" to playlistId.toString())))
    }

    public suspend fun setSubscribed(playlistId: Long, subscribed: Boolean) {
        require(playlistId > 0)
        transport.request(
            NcmRequest(
                path = if (subscribed) "/weapi/playlist/subscribe" else "/weapi/playlist/unsubscribe",
                data = mapOf("id" to playlistId.toString()),
            ),
        )
    }

    public suspend fun addSongs(playlistId: Long, songIds: List<Long>) {
        editSongs(playlistId, songIds, add = true)
    }

    public suspend fun removeSongs(playlistId: Long, songIds: List<Long>) {
        editSongs(playlistId, songIds, add = false)
    }

    private suspend fun editSongs(playlistId: Long, songIds: List<Long>, add: Boolean) {
        require(playlistId > 0 && songIds.isNotEmpty() && songIds.all { it > 0 })
        val tracks = songIds.joinToString(",") { """{"type":3,"id":"$it"}""" }
        transport.request(
            NcmRequest(
                path = if (add) "/weapi/playlist/track/add" else "/weapi/playlist/track/delete",
                data = mapOf("tracks" to "[$tracks]"),
            ),
        )
    }

    private suspend fun metadata(playlistId: Long): JsonObject {
        require(playlistId > 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/v6/playlist/detail",
                sessionMode = SessionMode.OPTIONAL,
                data = mapOf("id" to playlistId.toString(), "n" to "1000", "s" to "8"),
            ),
        )
        return response.body.obj("playlist")
            ?: throw NcmException(NcmException.Kind.DECODE, "The playlist response omitted playlist")
    }

    private fun initialTracks(metadata: JsonObject): List<Song> {
        val privileges = metadata.objects("privileges").map(::privilegeFrom).associateBy { it.id }
        return metadata.objects("tracks").map { songFrom(it, privileges) }.filter { it.id != 0L }
    }

    private fun trackIds(metadata: JsonObject, tracks: List<Song>): List<Long> {
        val ids = metadata.objects("trackIds").mapNotNull { it.long("id") }
        return ids.ifEmpty { tracks.map { it.id } }
    }

    private companion object { const val BATCH_SIZE = 500 }
}
