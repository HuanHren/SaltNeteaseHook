package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.AudioApi
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class AudioSessionBindingTest {
    @Test fun staleAccountCannotStartQualityFallback() = runTest {
        val sessions = testSession()
        var calls = 0
        val api = AudioApi(mockTransport(MockEngine { calls++; respond("""{"code":200}""") }, sessions), sessions)
        assertFailsWith<NcmException> {
            api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(42, 2, true))
        }
        assertFailsWith<NcmException> {
            api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(43, 1, true))
        }
        assertEquals(0, calls)
    }

    @Test fun accountChangeMidRequestRejectsResultAndDoesNotTrySecondQuality() = runTest {
        val sessions = testSession()
        var calls = 0
        val api = AudioApi(mockTransport(MockEngine {
            calls++
            sessions.clearLocal()
            respond("""{"code":200,"data":[{"id":7,"url":null,"code":404}]}""")
        }, sessions), sessions)
        val error = assertFailsWith<NcmException> {
            api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(42, 1, true))
        }
        assertEquals(NcmException.Kind.STALE_ACCOUNT, error.kind)
        assertEquals(1, calls)
    }

    @Test fun anonymousPlaybackNeverBorrowsNewAccountCookies() = runTest {
        val sessions = local.salt.netease.ncmapi.session.AccountSession(
            local.salt.netease.ncmapi.session.InMemorySessionStore(
                local.salt.netease.ncmapi.session.StoredSession(generation = 3)))
        var calls = 0
        val api = AudioApi(mockTransport(MockEngine { request ->
            calls++
            assertFalse(request.headers["Cookie"].orEmpty().contains("MUSIC_U"))
            val token = sessions.replaceCookieHeader("MUSIC_U=fixture-token")
            sessions.bindAccount(token, 42L)
            respond("""{"code":200,"data":[{"id":7,"url":null,"code":404}]}""")
        }, sessions), sessions)
        val error = assertFailsWith<NcmException> {
            api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(null, 3, false))
        }
        assertEquals(NcmException.Kind.STALE_ACCOUNT, error.kind)
        assertEquals(1, calls)
    }

    @Test fun sameVerifiedAccountCanUseCompleteLowerQualityAuthorizedByService() = runTest {
        val sessions = testSession()
        var calls = 0
        val api = AudioApi(mockTransport(MockEngine {
            calls++
            if (calls == 1) respond("""{"code":200,"data":[{"id":7,"url":null,"code":404}]}""")
            else respond("""{"code":200,"data":[{"id":7,"url":"https://fixture.invalid/synthetic","code":200,"level":"exhigh"}]}""")
        }, sessions), sessions)
        val result = api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(42, 1, true))
        assertTrue(result.completePlaybackGranted)
        assertEquals("exhigh", result.level)
        assertEquals(2, calls)
    }

    @Test fun explicitDenialStopsQualityFallback() = runTest {
        val sessions = testSession()
        var calls = 0
        val api = AudioApi(mockTransport(MockEngine {
            calls++; respond("""{"code":200,"data":[{"id":7,"code":403,"url":null}]}""")
        }, sessions), sessions)
        val error = assertFailsWith<NcmException> {
            api.urlWithFallback(7, AudioLevel.LOSSLESS, SessionInfo(42, 1, true))
        }
        assertEquals(NcmException.Kind.PERMISSION, error.kind)
        assertEquals(1, calls)
    }
}
