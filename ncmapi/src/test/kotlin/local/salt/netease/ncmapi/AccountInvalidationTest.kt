package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.AccountApi
import local.salt.netease.ncmapi.error.NcmException
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class AccountInvalidationTest {
    @Test fun explicitAuthenticationRejectionRevokesExactCredentialGeneration() = runTest {
        val session = testSession()
        val api = AccountApi(mockTransport(MockEngine { respond("""{"code":301}""") }, session), session)
        assertFailsWith<NcmException> { api.refreshProfile() }
        assertFalse(session.state.value.loggedIn)
        assertEquals(2L, session.state.value.generation)
    }

    @Test fun authFailureFromOldCredentialsCannotRevokeRenewedCookies() = runTest {
        val session = testSession()
        val api = AccountApi(mockTransport(MockEngine {
            val token = session.token()
            session.absorb(token, listOf("MUSIC_U=renewed-fixture; Path=/"))
            respond("""{"code":301}""")
        }, session), session)
        assertFailsWith<NcmException> { api.refreshProfile() }
        assertTrue(session.state.value.loggedIn)
        assertEquals(1L, session.state.value.generation)
        assertEquals("renewed-fixture", session.token().cookies["MUSIC_U"])
    }
}
