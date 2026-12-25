package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.SongApi
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class SongArtworkSessionTest {
    @Test fun sparseCoverLookupUsesOnlyExactSongDetail() = runTest {
        val api = SongApi(mockTransport(MockEngine { request ->
            assertEquals("/weapi/v3/song/detail", request.url.encodedPath)
            respond("""{"code":200,"songs":[{"id":7,"al":{"picUrl":"https://p1.music.126.net/unrelated.png"}},{"id":90,"al":{"picUrl":"http://p2.music.126.net/fixture.png"}}]}""")
        }))
        assertEquals("https://p2.music.126.net/fixture.png", api.artworkForSession(90, SessionInfo(42, 1, true)))
        assertNull(api.artworkForSession(91, SessionInfo(42, 1, true)))
    }

    @Test fun staleAccountCannotIssueFallbackMetadataRequest() = runTest {
        var calls = 0
        val api = SongApi(mockTransport(MockEngine { calls++; respond("""{"code":200}""") }))
        assertFailsWith<NcmException> { api.artworkForSession(90, SessionInfo(42, 2, true)) }
        assertFailsWith<NcmException> { api.artworkForSession(90, SessionInfo(43, 1, true)) }
        assertEquals(0, calls)
    }

    @Test fun anonymousFallbackDoesNotBorrowCurrentAccountCookies() = runTest {
        val api = SongApi(mockTransport(MockEngine { request ->
            assertFalse(request.headers["Cookie"].orEmpty().contains("MUSIC_U"))
            respond("""{"code":200,"songs":[{"id":90,"al":{"picUrl":"https://p1.music.126.net/fixture.png"}}]}""")
        }))
        assertNotNull(api.artworkForSession(90, SessionInfo(null, 1, false)))
    }
}
