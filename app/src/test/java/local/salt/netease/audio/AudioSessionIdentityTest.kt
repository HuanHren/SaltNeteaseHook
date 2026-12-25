package local.salt.netease.audio

import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class AudioSessionIdentityTest {
    @Test fun accountAndGenerationAreBothPartOfUriGrantIdentity() {
        val account = SessionInfo(42, 5, true)
        val key = AudioSessionIdentity.key(account)
        assertEquals("42@g5", key)
        assertTrue(AudioSessionIdentity.matches(key, account))
        assertFalse(AudioSessionIdentity.matches("42", account))
        assertFalse(AudioSessionIdentity.matches(key, account.copy(accountId = 43)))
        assertFalse(AudioSessionIdentity.matches(key, account.copy(generation = 6)))
        assertFalse(AudioSessionIdentity.matches(key, SessionInfo(null, 6, false)))
    }

    @Test fun anonymousIdentityCannotBecomeLoggedInOrUnverifiedSession() {
        val anonymous = SessionInfo(null, 7, false)
        val key = AudioSessionIdentity.key(anonymous)
        assertEquals("anonymous@g7", key)
        assertFalse(AudioSessionIdentity.matches("anonymous", anonymous))
        assertFalse(AudioSessionIdentity.matches(key, SessionInfo(42, 8, true)))
        assertFailsWith<IllegalArgumentException> {
            AudioSessionIdentity.key(SessionInfo(null, 8, true))
        }
    }
}
