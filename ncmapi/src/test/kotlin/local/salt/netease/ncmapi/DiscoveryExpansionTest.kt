package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import org.junit.Assert.*
import org.junit.Test

class DiscoveryExpansionTest {
    @Test fun explicitlySelectedDiscoveryEndpointsParseWithoutInvalidIds() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/discovery/recommend/songs/history/recent" -> respond("""{"code":200,"data":{"dates":["2026-12-20","bad","2026-12-20"]}}""")
                "/weapi/discovery/recommend/songs/history/detail" -> respond("""{"code":200,"data":{"songs":[{"id":5,"name":"fixture"},{"id":0}]}}""")
                "/weapi/v1/discovery/new/songs" -> respond("""{"code":200,"data":[{"id":7,"name":"new"}]}""")
                "/weapi/album/new" -> respond("""{"code":200,"albums":[{"id":9,"name":"album"}]}""")
                "/weapi/playlist/highquality/tags" -> respond("""{"code":200,"tags":[{"name":"流行"}]}""")
                "/weapi/playlist/highquality/list" -> respond("""{"code":200,"playlists":[{"id":1,"name":"精品"}],"lasttime":123,"more":true}""")
                "/weapi/v3/discovery/recommend/songs" -> respond("""{"code":200,"data":{"dailySongs":[{"id":2,"name":"today"}]}}""")
                "/weapi/v2/discovery/recommend/dislike" -> respond("""{"code":200,"data":{"id":3,"name":"replacement"}}""")
                "/eapi/v2/banner/get" -> respond("""{"code":200,"banners":[{"typeTitle":"新歌","targetId":22,"targetType":1},{"typeTitle":"广告","targetType":3000,"url":"https://example.invalid"}]}""")
                "/weapi/tag/list/get" -> respond("""{"code":200,"data":[{"tagId":15,"tagName":"style"}]}""")
                "/weapi/style-tag/home/song" -> respond("""{"code":200,"data":{"songs":[{"id":16,"name":"style song"}]}}""")
                "/weapi/v1/discovery/simiSong" -> respond("""{"code":200,"songs":[{"id":8,"name":"similar"}]}""")
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val api = RecommendApi(transport)
        assertEquals(listOf("2026-12-20"), api.historyDates())
        assertEquals(listOf(5L), api.historySongs("2026-12-20").map { it.id })
        assertEquals(7L, api.newSongs().single().id)
        assertEquals(9L, api.newAlbums().single().id)
        assertEquals(listOf("流行"), api.qualityTags())
        assertEquals(1L, api.highQualityPlaylists("流行").single().id)
        assertEquals(2L, api.refreshDailySongs().single().id)
        assertEquals(3L, api.dislikeDailySong(2)?.id)
        assertEquals(22L, api.banners().first().targetId)
        assertEquals(15L, api.styles().single().id)
        assertEquals(16L, api.styleSongs(15).single().id)
        assertEquals(8L, api.similarSongs(2).single().id)
        transport.close()
    }

    @Test fun dailyRefreshAndDislikeAreNotRetried() = runTest {
        var requests = 0
        val transport = mockTransport(MockEngine {
            requests++
            respond("""{"code":500}""")
        })
        val api = RecommendApi(transport)
        assertTrue(runCatching { api.refreshDailySongs() }.isFailure)
        assertTrue(runCatching { api.dislikeDailySong(1) }.isFailure)
        assertEquals(2, requests)
        transport.close()
    }
}
