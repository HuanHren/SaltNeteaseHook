package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.transport.TransportConfig
import org.junit.Assert.*
import org.junit.Test

class FmTrashTest {
    @Test fun writesRequirePinnedScopeAndDoNotRetry() = runTest {
        var requests = 0
        val transport = mockTransport(MockEngine { request ->
            requests++
            assertEquals("/weapi/radio/trash/add", request.url.encodedPath)
            assertTrue((request.body as FormDataContent).formData["params"].orEmpty().isNotBlank())
            respond("""{"code":500}""", HttpStatusCode.InternalServerError)
        }, config = TransportConfig(baseUrl = "http://localhost", eapiBaseUrl = "http://localhost",
            maxRetries = 2, retryBaseDelayMillis = 0, maxRetryDelayMillis = 0))
        val api = RecommendApi(transport)
        val scope = SessionInfo(accountId = 42, generation = 1, loggedIn = true)
        assertTrue(runCatching { api.trashFmSong(1, 0, scope) }.isFailure)
        assertTrue(runCatching { api.trashFmSong(1, 3, scope.copy(accountId = 43)) }.isFailure)
        assertEquals(0, requests)
        assertTrue(runCatching { api.trashFmSong(1, 3, scope) }.isFailure)
        assertEquals(1, requests)
        transport.close()
    }
}
