package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpMethod
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.RecommendApi
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.model.RoamingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class PrivateRoamingTest {
    @Test
    fun defaultRoamingUsesEapiAndDoesNotReplayBatch() = runTest {
        var calls = 0
        val api = RecommendApi(mockTransport(MockEngine { request ->
            calls++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/eapi/v1/radio/get", request.url.encodedPath)
            val params = (request.body as FormDataContent).formData["params"].orEmpty()
            assertTrue(params.isNotBlank())
            assertFalse(params.contains("DEFAULT"))
            assertFalse(request.url.toString().contains("token-A"))
            respond("""{"code":200,"data":[
                {"id":1,"name":"one","picUrl":"//p1.music.126.net/one.jpg"},
                {"id":1,"name":"duplicate"},{"id":2,"name":"two"}]}""")
        }))
        val songs = api.privateRoaming()
        assertEquals(listOf(1L, 2L), songs.map { it.id })
        assertEquals("https://p1.music.126.net/one.jpg", songs.first().album?.pictureUrl)
        assertEquals(1, calls)
    }

    @Test
    fun roamingRequiresLoginBeforeNetworkAndValidatesMode() = runTest {
        var calls = 0
        val api = RecommendApi(mockTransport(
            MockEngine { calls++; respond("""{"code":200,"data":[]}""") },
            sessions = testSession(musicU = ""),
        ))
        val error = assertFailsWith<NcmException> { api.privateRoaming() }
        assertEquals(NcmException.Kind.AUTHENTICATION, error.kind)
        assertFailsWith<IllegalArgumentException> {
            api.privateRoaming(RoamingMode.SCENE_RCMD)
        }
        assertEquals(0, calls)
    }
}
