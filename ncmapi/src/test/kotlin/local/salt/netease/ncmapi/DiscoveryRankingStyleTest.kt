package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import org.junit.Assert.*
import org.junit.Test

class DiscoveryRankingStyleTest {
    @Test fun catalogPreservesGroupsArtistRankAndNestedPersonalStyle() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/eapi/playlist/catalogue" -> respond("""{"code":200,"categories":{"0":"语言","1":"风格"},"sub":[{"name":"华语","category":0},{"name":"爵士","category":1}]}""")
                "/weapi/toplist/detail" -> respond("""{"code":200,"list":[{"id":7,"name":"fixture rank","updateFrequency":"每日更新"},{"id":0}]}""")
                "/weapi/toplist/artist" -> respond("""{"code":200,"list":{"artists":[{"id":9,"name":"fixture artist","lastRank":4,"score":88}]}}""")
                "/weapi/tag/list/get" -> respond("""{"code":200,"data":[{"tagId":1,"tagName":"root","childrenTags":[{"tagId":2,"tagName":"child"}]}]}""")
                "/weapi/tag/my/preference/get" -> respond("""{"code":200,"data":{"tagPreferenceVos":[{"tagId":2,"tagName":"child","ratio":"15%"},{"tagId":0,"tagName":"invalid"}]}}""")
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val api = RecommendApi(transport)
        assertEquals(listOf("语言", "风格"), api.playlistCatalog().map { it.group })
        assertEquals("每日更新", api.rankingSummaries().single().updateFrequency)
        assertEquals(9L, api.artistRankings(2).single().artist.id)
        assertEquals(4, api.artistRankings(2).single().lastRank)
        assertEquals(listOf(1L, 2L), api.styles().map { it.id })
        assertEquals("15%", api.stylePreferences().single().ratio)
        transport.close()
    }

    @Test fun listRankingPreviewUsesOnlyReturnedFirstThreeOrderedRows() = runTest {
        val transport = mockTransport(MockEngine { request ->
            assertTrue(request.url.encodedPath in listOf("/weapi/toplist", "/weapi/toplist/detail"))
            respond("""{"code":200,"list":[{"id":7,"name":"fixture chart","updateFrequency":"每日更新","ToplistType":"S","opRecommend":true,
                "tracks":[{"first":"fixture A","second":"artist A"},{"first":123},{"first":"fixture C","second":false},
                {"first":"fixture D"}]},{"id":8,"name":"no preview"}]}""")
        })
        val api = RecommendApi(transport)
        for (lists in listOf(api.rankings(), api.rankingSummaries().map { it.playlist })) {
            assertEquals(listOf(1, 3), lists.first().rankingPreview.map { it.position })
            assertEquals(listOf("fixture A", "fixture C"), lists.first().rankingPreview.map { it.title })
            assertEquals(listOf("artist A", null), lists.first().rankingPreview.map { it.artist })
            assertEquals("每日更新", lists.first().rankingUpdateFrequency)
            assertEquals("S", lists.first().rankingToplistType)
            assertEquals(true, lists.first().rankingRecommended)
            assertTrue(lists.last().rankingPreview.isEmpty())
            assertNull(lists.last().rankingUpdateFrequency)
        }
        transport.close()
    }

    @Test fun cursorOnlyAdvancesWhenServiceIndicatesProgress() = runTest {
        val transport = mockTransport(MockEngine { request ->
            when (request.url.encodedPath) {
                "/weapi/playlist/list" -> respond("""{"code":200,"playlists":[{"id":1},{"id":1},{"id":2}],"more":true}""")
                "/weapi/playlist/highquality/list" -> respond("""{"code":200,"playlists":[{"id":5}],"lasttime":30,"more":true}""")
                "/weapi/style-tag/home/song" -> respond("""{"code":200,"data":{"songs":[{"id":9,"name":"fixture"}],"page":{"cursor":99,"more":true}}}""")
                else -> error("unexpected ${request.url.encodedPath}")
            }
        })
        val api = RecommendApi(transport)
        val categories = api.categorizedPlaylistPage("全部")
        assertEquals(listOf(1L, 2L), categories.items.map { it.id })
        assertEquals(3L, categories.nextCursor)
        assertEquals(30L, api.highQualityPlaylistPage("爵士").nextCursor)
        assertNull(api.highQualityPlaylistPage("爵士", before = 30).nextCursor)
        assertEquals(99L, api.styleSongPage(1).nextCursor)
        assertNull(api.styleSongPage(1, cursor = 99).nextCursor)
        transport.close()
    }
}
