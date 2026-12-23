package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.idObjectsJson
import local.salt.netease.ncmapi.internal.idsJson
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.privilegeFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class SongApi internal constructor(private val transport: NcmTransport) {
    public suspend fun detail(songId: Long): Song = details(listOf(songId)).firstOrNull()
        ?: throw NcmException(NcmException.Kind.NOT_FOUND, "The song detail was not returned", businessCode = 404)

    public suspend fun details(songIds: List<Long>, batchSize: Int = 500): List<Song> {
        require(songIds.isNotEmpty()) { "songIds must not be empty" }
        require(songIds.all { it > 0 }) { "song ids must be positive" }
        require(batchSize in 1..500) { "batchSize must be in 1..500" }
        val result = linkedMapOf<Long, Song>()
        songIds.chunked(batchSize).forEach { batch -> result += songBatch(batch) }
        return songIds.mapNotNull(result::get)
    }

    internal suspend fun songBatch(songIds: List<Long>): Map<Long, Song> {
        val response = transport.request(
            NcmRequest(
                path = "/weapi/v3/song/detail",
                sessionMode = SessionMode.OPTIONAL,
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
