package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.internal.array
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.playlistFrom
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.Capability
import local.salt.netease.ncmapi.model.PlaylistBrief
import local.salt.netease.ncmapi.model.RoamingMode
import local.salt.netease.ncmapi.model.Song
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.RequestCrypto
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

    public val privateRoamingCapability: Capability = Capability.SUPPORTED

    public suspend fun privateRoaming(
        mode: RoamingMode = RoamingMode.DEFAULT,
        subMode: String? = null,
        limit: Int = 3,
    ): List<Song> {
        require(limit in 1..3) { "Roaming batches are limited to 1..3 songs" }
        val normalizedSubMode = subMode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        require(normalizedSubMode == null || normalizedSubMode.matches(Regex("[A-Z0-9_]{1,32}")))
        if (mode == RoamingMode.SCENE_RCMD) {
            require(normalizedSubMode != null) { "SCENE_RCMD requires subMode" }
        } else {
            require(normalizedSubMode == null) { "subMode is only valid for SCENE_RCMD" }
        }
        val data = mutableMapOf<String, Any>(
            "mode" to mode.wireValue,
            "limit" to limit.toString(),
        )
        normalizedSubMode?.let { data["subMode"] = it }
        val response = transport.request(
            NcmRequest(
                path = "/api/v1/radio/get",
                data = data,
                sessionMode = SessionMode.REQUIRED,
                crypto = RequestCrypto.EAPI,
                // A response may already have advanced this account's roaming batch.
                maxRetries = 0,
            ),
        )
        return response.body.array("data").orEmpty().mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonObject)?.let(::songFrom)
        }.filter { it.id > 0L }.distinctBy { it.id }
    }
}
