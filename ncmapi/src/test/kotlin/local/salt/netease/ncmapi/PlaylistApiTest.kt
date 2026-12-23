package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import local.salt.netease.ncmapi.api.PlaylistApi
import local.salt.netease.ncmapi.api.SongApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistApiTest {
    @Test
    fun detailAndPagesComplete1005Tracks() = runTest {
        var detailCalls = 0
        var songCalls = 0
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/v6/playlist/detail" -> {
                    detailCalls++
                    respond(largePlaylist().toString())
                }
                "/weapi/v3/song/detail" -> {
                    songCalls++
                    respond(
                        buildJsonObject {
                            put("code", JsonPrimitive(200))
                            put("songs", JsonArray((1001L..1005L).map(::song)))
                            put("privileges", JsonArray(emptyList()))
                        }.toString(),
                    )
                }
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val songs = SongApi(transport)
        val api = PlaylistApi(transport, songs)

        val detail = api.detail(9)
        assertEquals(1005, detail.tracks.size)
        assertEquals(1, detail.tracks.first().id)
        assertEquals(1005, detail.tracks.last().id)

        val pages = api.trackPages(9).toList()
        assertEquals(listOf(0, 500, 1000), pages.map { it.offset })
        assertEquals(listOf(500, 500, 5), pages.map { it.items.size })
        assertEquals(listOf(true, true, false), pages.map { it.hasMore })
        assertEquals(2, detailCalls)
        assertEquals(2, songCalls)
        transport.close()
    }

    @Test
    fun userCreatedAndCollectedPlaylistsConsumeAllPages() = runTest {
        var calls = 0
        val transport = mockTransport(MockEngine {
            val first = calls++ % 2 == 0
            val playlists = if (first) {
                listOf(playlist(1, 42, false), playlist(2, 99, true))
            } else {
                listOf(playlist(3, 42, false))
            }
            respond(
                buildJsonObject {
                    put("code", JsonPrimitive(200))
                    put("playlist", JsonArray(playlists))
                    put("hasMore", JsonPrimitive(first))
                    put("total", JsonPrimitive(3))
                }.toString(),
            )
        })
        val api = PlaylistApi(transport, SongApi(transport))
        assertEquals(listOf(1L, 3L), api.createdPlaylists(42, 2).toList().map { it.id })
        assertEquals(listOf(2L), api.collectedPlaylists(42, 2).toList().map { it.id })
        assertEquals(4, calls)
        transport.close()
    }

    private fun largePlaylist(): JsonObject = buildJsonObject {
        put("code", JsonPrimitive(200))
        put("playlist", buildJsonObject {
            put("id", JsonPrimitive(9))
            put("name", JsonPrimitive("large"))
            put("trackCount", JsonPrimitive(1005))
            put("creator", buildJsonObject { put("userId", JsonPrimitive(42)) })
            put("tracks", JsonArray((1L..1000L).map(::song)))
            put("trackIds", JsonArray((1L..1005L).map { id ->
                buildJsonObject { put("id", JsonPrimitive(id)) }
            }))
            put("privileges", JsonArray(emptyList()))
        })
    }

    private fun song(id: Long): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("name", JsonPrimitive("song-$id"))
        put("dt", JsonPrimitive(1000))
    }

    private fun playlist(id: Long, creator: Long, subscribed: Boolean): JsonObject = buildJsonObject {
        put("id", JsonPrimitive(id))
        put("name", JsonPrimitive("playlist-$id"))
        put("creator", buildJsonObject { put("userId", JsonPrimitive(creator)) })
        put("subscribed", JsonPrimitive(subscribed))
    }
}
