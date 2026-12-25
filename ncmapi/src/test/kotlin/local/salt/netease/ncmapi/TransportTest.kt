package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.transport.NcmLogger
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.ResponseCookieMode
import local.salt.netease.ncmapi.transport.TransportConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.test.assertFailsWith

class TransportTest {
    @Test
    fun businessCodesAreClassifiedWithoutRetry() = runTest {
        var calls = 0
        val transport = mockTransport(MockEngine {
            calls++
            respond("""{"code":301,"message":"token-A must not leak"}""")
        })
        val error = assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/private")) }
        assertEquals(NcmException.Kind.AUTHENTICATION, error.kind)
        assertEquals(301, error.businessCode)
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun networkFailureRetriesThenSucceeds() = runTest {
        var calls = 0
        val transport = mockTransport(
            MockEngine {
                calls++
                if (calls == 1) throw IOException("offline")
                else respond("""{"code":200,"value":7}""")
            },
            config = TransportConfig(
                baseUrl = "http://localhost", maxRetries = 2,
                retryBaseDelayMillis = 0, maxRetryDelayMillis = 0,
            ),
        )
        val response = transport.request(NcmRequest("/weapi/test"))
        assertEquals(200, response.code)
        assertEquals(2, calls)
        transport.close()
    }

    @Test
    fun rateLimitStopsImmediatelyWithoutOverridingServer() = runTest {
        var calls = 0
        val transport = mockTransport(
            MockEngine {
                calls++
                respond("", status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.RetryAfter, "300"))
            },
            config = TransportConfig(
                baseUrl = "http://localhost", maxRetries = 2,
                retryBaseDelayMillis = 0, maxRetryDelayMillis = 0,
            ),
        )
        val error = assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/test")) }
        assertEquals(NcmException.Kind.RATE_LIMITED, error.kind)
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun businessRateLimitAlsoStopsImmediately() = runTest {
        var calls = 0
        val transport = mockTransport(MockEngine {
            calls++
            respond("""{"code":429}""")
        }, config = TransportConfig(baseUrl = "http://localhost", maxRetries = 2,
            retryBaseDelayMillis = 0, maxRetryDelayMillis = 0))
        assertEquals(NcmException.Kind.RATE_LIMITED,
            assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/test")) }.kind)
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun accountSwitchBeforeRetryDoesNotReplayOldCookie() = runTest {
        var calls = 0
        val session = testSession()
        val transport = mockTransport(MockEngine {
            calls++
            session.clearLocal()
            throw IOException("stopped")
        }, sessions = session, config = TransportConfig(baseUrl = "http://localhost", maxRetries = 2,
            retryBaseDelayMillis = 0, maxRetryDelayMillis = 0))
        assertEquals(NcmException.Kind.STALE_ACCOUNT,
            assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/test")) }.kind)
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun authenticatedDiscardModeRejectsStaleSuccessfulResponse() = runTest {
        val session = testSession()
        val transport = mockTransport(MockEngine {
            session.clearLocal()
            respond("""{"code":200}""")
        }, sessions = session)
        assertEquals(NcmException.Kind.STALE_ACCOUNT,
            assertFailsWith<NcmException> {
                transport.request(NcmRequest("/weapi/test", cookieMode = ResponseCookieMode.DISCARD))
            }.kind)
        transport.close()
    }

    @Test
    fun expectedConfirmationAccountAndGenerationAreCheckedBeforeSending() = runTest {
        var calls = 0
        val session = testSession(accountId = 42, generation = 1)
        val transport = mockTransport(MockEngine {
            calls++
            respond("""{"code":200}""")
        }, sessions = session)
        for (request in listOf(
            NcmRequest("/weapi/write", expectedAccountId = 43, expectedGeneration = 1),
            NcmRequest("/weapi/write", expectedAccountId = 42, expectedGeneration = 2),
        )) {
            assertEquals(NcmException.Kind.STALE_ACCOUNT,
                assertFailsWith<NcmException> { transport.request(request) }.kind)
        }
        assertEquals(0, calls)
        assertEquals(200, transport.request(NcmRequest("/weapi/write",
            maxRetries = 0, expectedAccountId = 42, expectedGeneration = 1)).code)
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun timeoutIsClassified() = runTest {
        val transport = mockTransport(MockEngine { throw SocketTimeoutException("slow") })
        val error = assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/test")) }
        assertEquals(NcmException.Kind.TIMEOUT, error.kind)
        transport.close()
    }

    @Test
    fun malformedSuccessBodyIsDecodeError() = runTest {
        val transport = mockTransport(MockEngine { respond("not-json") })
        val error = assertFailsWith<NcmException> { transport.request(NcmRequest("/weapi/test")) }
        assertEquals(NcmException.Kind.DECODE, error.kind)
        transport.close()
    }

    @Test
    fun cancellationIsPropagatedAndNotRetried() = runTest {
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val transport = mockTransport(MockEngine {
            calls++
            started.complete(Unit)
            awaitCancellation()
        })
        val pending = async { transport.request(NcmRequest("/weapi/test")) }
        started.await()
        pending.cancel()
        assertFailsWith<CancellationException> { pending.await() }
        assertEquals(1, calls)
        transport.close()
    }

    @Test
    fun cookiesAreAbsorbedAndLogsContainNoCredentials() = runTest {
        val messages = mutableListOf<String>()
        val logger = object : NcmLogger {
            override fun debug(message: String) { messages += message }
            override fun warn(message: String) { messages += message }
        }
        val session = testSession()
        val transport = mockTransport(
            MockEngine {
                respond(
                    """{"code":200,"message":"MUSIC_U=server-secret"}""",
                    headers = headersOf(HttpHeaders.SetCookie, "NMTID=cookie-id; Path=/; HttpOnly"),
                )
            },
            sessions = session,
            logger = logger,
        )
        transport.request(NcmRequest("/weapi/test", mapOf("s" to "private-keyword")))
        assertEquals("cookie-id", session.store.load()?.cookies?.get("NMTID"))
        assertFalse(messages.joinToString().contains("token-A"))
        assertFalse(messages.joinToString().contains("private-keyword"))
        assertFalse(messages.joinToString().contains("server-secret"))
        transport.close()
    }
}
