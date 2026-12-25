package local.salt.netease.metadata

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class HostMetadataUriTest {
    @Test fun onlyHttpsNeteaseArtworkAllowed() {
        assertTrue(HostMetadataBridge.allowedArtworkUri(URI("https://p1.music.126.net/synthetic.png")))
        assertEquals("https://p1.music.126.net/synthetic%2Fpath.png?a=1%2B2",
            HostMetadataBridge.normalizedArtworkUri("http://p1.music.126.net/synthetic%2Fpath.png?a=1%2B2").toString())
        assertNull(HostMetadataBridge.normalizedArtworkUri("http://p1.music.126.net:8080/p.png"))
        assertNull(HostMetadataBridge.normalizedArtworkUri("http://p1.music.126.net.evil.invalid/p.png"))
        assertNull(HostMetadataBridge.normalizedArtworkUri("http://user@p1.music.126.net/p.png"))
        listOf("http://p1.music.126.net/synthetic.png", "https://music.126.net.evil.invalid/p.png",
            "https://evil.invalid/p.png", "https://user@p1.music.126.net/p.png",
            "https://p1.music.126.net:8443/p.png", "file:///tmp/fixture.png").forEach {
            assertFalse(it, HostMetadataBridge.allowedArtworkUri(URI(it)))
        }
    }
    @Test fun currentQueueEntryAndAccountGenerationMustMatch() {
        val session = local.salt.netease.ncmapi.session.SessionInfo(42, 3, true)
        val key = MetadataAccessKey("request", "queue", 3L, "entry", "content://local.salt.netease.audio/audio/90/fixture")
        assertTrue(authorized(session, session, key, key))
        listOf(key.copy(requestId = "stale"), key.copy(queueId = "stale"), key.copy(epoch = 4),
            key.copy(entryId = "different"), key.copy(audioUri = "content://elsewhere/audio/90")).forEach {
            assertFalse(authorized(session, session, key, it))
        }
        assertFalse(authorized(session, session.copy(accountId = 43), key, key))
        assertFalse(authorized(session, session.copy(generation = 4), key, key))
        assertFalse(authorized(session, session.copy(accountId = null, loggedIn = false), key, key))
    }
}
