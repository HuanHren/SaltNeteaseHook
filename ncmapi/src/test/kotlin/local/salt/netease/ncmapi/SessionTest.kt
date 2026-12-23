package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.InMemorySearchHistoryStore
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.transport.NcmRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.test.assertFailsWith

class SessionTest {
    @Test
    fun staleResponseCannotOverwriteReplacementAccount() = runTest {
        val sessions = testSession(accountId = 1, generation = 1, musicU = "account-A")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val transport = mockTransport(
            MockEngine {
                started.complete(Unit)
                release.await()
                respond(
                    """{"code":200}""",
                    headers = headersOf(HttpHeaders.SetCookie, "MUSIC_U=stale-token; Path=/"),
                )
            },
            sessions = sessions,
        )
        val error = supervisorScope {
            val response = async { transport.request(NcmRequest("/weapi/test")) }
            started.await()
            sessions.replaceCookieHeader("MUSIC_U=account-B")
            release.complete(Unit)
            assertFailsWith<NcmException> { response.await() }
        }
        assertEquals(NcmException.Kind.STALE_ACCOUNT, error.kind)
        val saved = sessions.store.load()!!
        assertEquals("account-B", saved.cookies["MUSIC_U"])
        assertEquals(2, saved.generation)
        transport.close()
    }

    @Test
    fun clearLeavesGenerationTombstoneWithoutSecrets() = runTest {
        val sessions = testSession(generation = 7)
        sessions.clearLocal()
        val saved = sessions.store.load()!!
        assertEquals(8, saved.generation)
        assertFalse(saved.loggedInForTest())
        assertEquals(emptyMap<String, String>(), saved.cookies)
        val reloaded = AccountSession(sessions.store)
        reloaded.initialize()
        assertEquals(8, reloaded.state.value.generation)
    }

    @Test
    fun searchHistoryIsolatedByAccountAndGeneration() = runTest {
        val history = InMemorySearchHistoryStore(clock = { 1234 })
        history.add(1, 1, "alpha")
        history.add(2, 2, "beta")
        history.add(null, 3, "anonymous")
        history.add(1, 1, "alpha")
        assertEquals(listOf("alpha"), history.observe(1, 1).first().map { it.keyword })
        assertEquals(listOf("beta"), history.observe(2, 2).first().map { it.keyword })
        assertEquals(listOf("anonymous"), history.observe(null, 3).first().map { it.keyword })
        history.clear(1, 1)
        assertEquals(emptyList<String>(), history.observe(1, 1).first().map { it.keyword })
        assertEquals(listOf("beta"), history.observe(2, 2).first().map { it.keyword })
    }

    private fun local.salt.netease.ncmapi.session.StoredSession.loggedInForTest(): Boolean =
        !cookies["MUSIC_U"].isNullOrBlank()
}
