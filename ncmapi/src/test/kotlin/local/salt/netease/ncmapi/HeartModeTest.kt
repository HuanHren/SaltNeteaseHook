package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.transport.TransportConfig
import org.junit.Assert.*
import org.junit.Test

class HeartModeTest {
    @Test fun heartModeUsesEapiAndParsesOnlyNestedSongMetadata() = runTest {
        val transport = mockTransport(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/eapi/playmode/intelligence/list", request.url.encodedPath)
            assertTrue((request.body as FormDataContent).formData["params"].orEmpty().isNotBlank())
            respond("""{"code":200,"data":[
                {"id":11,"recommended":true,"songInfo":{"id":11,"name":"synthetic","dt":1200,"privilege":{"id":11,"st":0}}},
                {"id":11,"songInfo":{"id":11,"name":"duplicate"}},
                {"id":12,"songInfo":{"id":12,"name":"unavailable","privilege":{"st":-1}}},
                {"id":13,"songInfo":{"id":14,"name":"mismatch"}},
                {"id":15,"songInfo":{"id":0}},
                {"id":16}]}""")
        })
        val songs = RecommendApi(transport).heartMode(101, 11)
        assertEquals(listOf(11L, 12L), songs.map { it.song.id })
        assertEquals(true, songs.first().recommended)
        assertEquals(1200L, songs.first().song.durationMs)
        assertFalse(songs.last().song.playable)
        transport.close()
    }

    @Test fun unsupportedOrInvalidBatchIsNotRetriedOrFabricated() = runTest {
        var requests = 0
        val transport = mockTransport(MockEngine {
            requests++
            respond("""{"code":400,"message":"unsupported playlist"}""", HttpStatusCode.BadRequest)
        }, config = TransportConfig(baseUrl = "http://localhost", eapiBaseUrl = "http://localhost",
            maxRetries = 2, retryBaseDelayMillis = 0, maxRetryDelayMillis = 0))
        val api = RecommendApi(transport)
        assertTrue(runCatching { api.heartMode(-1, 11) }.isFailure)
        assertTrue(runCatching { api.heartMode(5, 0) }.isFailure)
        assertEquals(0, requests)
        assertTrue(runCatching { api.heartMode(5, 11) }.isFailure)
        assertEquals(1, requests)
        transport.close()
    }
}
