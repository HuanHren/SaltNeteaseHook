package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.albumFrom
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.model.Album
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

/** Artist and album read models; server-specific availability is still validated per account. */
class ArtistApi internal constructor(private val transport: NcmTransport) {
    suspend fun songs(artistId: Long): List<Song> {
        require(artistId > 0)
        val response = transport.request(
            NcmRequest("/weapi/artists", mapOf("id" to artistId.toString()),
                sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("topSongs").map { songFrom(it) }
    }

    suspend fun albums(artistId: Long, limit: Int = 50, offset: Int = 0): List<Album> {
        require(artistId > 0 && limit in 1..100 && offset >= 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/artist/albums",
                data = mapOf("id" to artistId.toString(), "limit" to limit.toString(),
                    "offset" to offset.toString()),
                sessionMode = SessionMode.OPTIONAL,
            ),
        )
        return response.body.objects("hotAlbums").map { albumFrom(it) }
    }

    suspend fun albumSongs(albumId: Long): List<Song> {
        require(albumId > 0)
        val response = transport.request(
            NcmRequest("/weapi/v1/album", mapOf("id" to albumId.toString()),
                sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("songs").map { songFrom(it) }
    }
}
