package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.SearchApi
import local.salt.netease.ncmapi.api.InMemorySearchHistoryStore
import local.salt.netease.ncmapi.model.SearchResults
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith
import local.salt.netease.ncmapi.error.NcmException

class ModernSearchTest {
    @Test fun modernResourcesAndLyricHits() = runTest {
        val transport = mockTransport(MockEngine { req ->
            when(req.url.encodedPath) {
                "/weapi/search/song/list/page", "/weapi/search/resource/lyric" ->
                    respond("""{"code":200,"data":{"resources":[{"resource":{"songData":{"id":9,"name":"Fixture"}}},{"resource":{}}],"hasMore":true,"totalCount":99}}""")
                else -> error("unexpected ${req.url.encodedPath}")
            }
        })
        val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
        for (lyrics in listOf(false, true)) {
            val page = api.modernSongs("fixture", 20, 40, lyrics)
            assertEquals(9L, page.items.single().id)
            assertTrue(page.hasMore)
            assertEquals(40, page.offset)
            assertEquals(99, page.total)
        }
    }

    @Test fun wrapperPrivilegePreservedUnknownNotPlayableAndDenialWins() = runTest {
        val transport = mockTransport(MockEngine {
            respond("""{"code":200,"data":{"resources":[
              {"resource":{"songData":{"id":1,"name":"Allowed"},"privilege":{"id":1,"st":0,"playMaxBr":320000}}},
              {"resource":{"songData":{"id":2,"name":"Denied","privilege":{"st":0}}},"privilege":{"id":2,"st":-200}},
              {"resource":{"songData":{"id":3,"name":"Unknown"}}},
              {"resource":{"songData":{"id":4,"name":"Foreign"},"privilege":{"id":999,"st":0}}}
            ],"hasMore":false}}""")
        })
        val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
        val result = api.modernSongs("fixture").items
        assertTrue(result[0].playable)
        assertEquals(320000L, result[0].privilege?.playMaxBitrate)
        assertFalse(result[1].playable)
        assertEquals(-200, result[1].privilege?.st)
        assertFalse(result[2].playable)
        assertNull(result[2].privilege)
        assertFalse(result[3].playable)
        assertNull(result[3].privilege)
    }

    @Test fun malformedOrUnavailableModernContractFallsBackButNotDeniedAccess() = runTest {
        for (modernCode in listOf(200,404,401,403,429)) {
            val paths = mutableListOf<String>()
            val transport = mockTransport(MockEngine { request ->
                paths += request.url.encodedPath
                if (paths.size == 1) respond("""{"code":$modernCode,"data":{}}""")
                else respond("""{"code":200,"result":{"songs":[{"id":7,"name":"legacy","privilege":{"st":0}}],"songCount":1}}""")
            })
            val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
            if (modernCode in listOf(200,404)) {
                assertEquals(7L, api.songsWithVerifiedFallback("fixture").items.single().id)
                assertEquals(listOf("/weapi/search/song/list/page", "/weapi/search/get"), paths)
            } else {
                assertFailsWith<NcmException> { api.songsWithVerifiedFallback("fixture") }
                assertEquals(listOf("/weapi/search/song/list/page"), paths)
            }
        }
    }

    @Test fun emptyModernResultsAreNotReplacedAndLyricDoesNotFallBackToSongSearch() = runTest {
        val paths = mutableListOf<String>()
        val transport = mockTransport(MockEngine { request ->
            paths += request.url.encodedPath
            if (paths.size == 1) respond("""{"code":200,"data":{"resources":[],"hasMore":false}}""")
            else respond("""{"code":404}""")
        })
        val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
        assertTrue(api.songsWithVerifiedFallback("fixture").items.isEmpty())
        assertFailsWith<NcmException> { api.modernSongs("fixture", lyrics=true) }
        assertEquals(listOf("/weapi/search/song/list/page", "/weapi/search/resource/lyric"), paths)
    }

    @Test fun mobileSuggestionFallbackNeverRetriesAccessRejections() = runTest {
        for (code in listOf(404,401,403,429)) {
            val paths = mutableListOf<String>()
            val transport = mockTransport(MockEngine { request ->
                paths += request.url.encodedPath
                if (paths.size == 1) respond("""{"code":$code}""")
                else respond("""{"code":200,"result":{"allMatch":[{"keyword":"fixture","type":1}]}}""")
            })
            val api = SearchApi(transport, testSession(), InMemorySearchHistoryStore())
            if (code == 404) assertEquals("fixture", api.suggestionsWithVerifiedFallback("fixture").single().keyword)
            else assertFailsWith<NcmException> { api.suggestionsWithVerifiedFallback("fixture") }
            assertEquals(if (code == 404) 2 else 1, paths.size)
        }
    }
}
