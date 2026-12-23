package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.array
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.Capability
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class RecommendApi internal constructor(private val transport: NcmTransport) {
    public suspend fun dailySongs(): List<Song> {
        val response = transport.request(NcmRequest("/weapi/v3/discovery/recommend/songs"))
        val data = response.body.obj("data") ?: response.body
        val reasons = data.objects("recommendReasons").associateBy(
            { it.long("songId") },
            { it.string("reason").orEmpty() },
        )
        return data.objects("dailySongs").map { songFrom(it, recommendReason = reasons[it.long("id")]) }
    }

    public suspend fun dailyPlaylists(): List<PlaylistBrief> {
        val response = transport.request(NcmRequest("/weapi/v1/discovery/recommend/resource",
            sessionMode = SessionMode.OPTIONAL))
        return response.body.objects("recommend").map(::playlistFrom)
    }

    public suspend fun topPlaylists(limit: Int = 30): List<PlaylistBrief> {
        val response = transport.request(
            NcmRequest("/weapi/top/playlist", mapOf("limit" to limit.toString(), "order" to "hot"),
                sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("playlists").map(::playlistFrom)
    }

    public suspend fun rankings(): List<PlaylistBrief> {
        val response = transport.request(
            NcmRequest("/weapi/toplist", sessionMode = SessionMode.OPTIONAL),
        )
        return response.body.objects("list").map(::playlistFrom)
    }

    public suspend fun personalFm(): List<Song> {
        val response = transport.request(NcmRequest("/weapi/v1/radio/get"))
        val values = response.body.array("data").orEmpty()
        return values.mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let { songFrom(it) }
        }
    }

    public val privateRoamingCapability: Capability = Capability.UNSUPPORTED

    public suspend fun privateRoaming(): List<Song> {
        throw NcmException.unsupported("Private roaming")
    }
}
