package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.SongApi
import org.junit.Assert.*
import org.junit.Test

class SongMetadataTest {
    @Test fun similarSongAndPlaylistRoutesMapOnlyValidIds() = runTest {
        val api = SongApi(mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/v1/discovery/simiSong" -> respond("""{"code":200,"songs":[{"id":5,"name":"Fixture"},{"id":0}]}""")
                "/weapi/discovery/simiPlaylist" -> respond("""{"code":200,"playlists":[{"id":6,"name":"Fixture list"}]}""")
                else -> error("Unexpected route")
            }
        }))
        assertEquals(5L, api.similarSongs(9L).single().id)
        assertEquals(6L, api.relatedPlaylists(9L).single().id)
    }

    @Test fun metadataUsesVerifiedEapiRoutes() = runTest {
        val paths = mutableListOf<String>()
        val api = SongApi(mockTransport(MockEngine { request ->
            paths += request.url.encodedPath
            respond("""{"code":200,"data":{"fixture":true}}""")
        }))
        api.wikiSummary(9)
        api.wikiInfo(9)
        api.creators(9)
        api.chorus(9)
        api.musicDetails(9)
        api.dynamicCover(9)
        assertEquals(listOf("/eapi/song/play/about/block/page",
            "/eapi/link/page/parent/relation/construct/info", "/eapi/song/creators",
            "/eapi/song/chorus", "/eapi/song/music/detail/get", "/eapi/songplay/dynamic-cover"), paths)
    }
}
