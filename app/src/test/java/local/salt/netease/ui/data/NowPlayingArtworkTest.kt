package local.salt.netease.ui.data

import local.salt.netease.metadata.CurrentArtwork
import local.salt.netease.ncmapi.session.SessionInfo
import org.junit.Assert.*
import org.junit.Test

class NowPlayingArtworkTest {
    @Test fun sameSongCannotCarryArtworkBetweenQueuesEntriesOrSessions() {
        val account = SessionInfo(42, 5, true)
        val image = CurrentArtwork("req", "queue", "entry", account, byteArrayOf(1, 2))
        assertArrayEquals(byteArrayOf(1, 2), image.forEntry("req", "queue", "entry", account))
        assertNull(image.forEntry("req2", "queue", "entry", account))
        assertNull(image.forEntry("req", "queue2", "entry", account))
        assertNull(image.forEntry("req", "queue", "entry2", account))
        assertNull(image.forEntry("req", "queue", "entry", SessionInfo(42, 6, true)))
        assertNull(image.forEntry("req", "queue", "entry", null))
    }
}
