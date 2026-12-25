package local.salt.netease.handoff;

import java.util.Collections;
import local.salt.netease.model.Song;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivePlaybackPriorityTest {
    static final class FakeBinding implements ActivePlaybackPriority.Binding {
        int binds, unbinds;
        boolean succeeds = true;
        @Override public boolean acquire() { binds++; return succeeds; }
        @Override public void release() { unbinds++; }
    }

    private static QueueSnapshot snapshot(String request, String uri) throws Exception {
        QueueEntry entry = QueueEntry.resolved("entry", new Song(7L, "fixture", "fixture", "",
                "", 1000L, 0, true), uri, 100, null);
        return QueueSnapshot.prepare(new PlaybackRequest(request, "queue-" + request, 1L, 1L, "test",
                Collections.singletonList(entry), 0), Collections.singletonList(entry));
    }
    private static PlaybackReceipt receipt(QueueSnapshot q, long n, PlaybackState state, String entry) {
        return PlaybackReceipt.forSnapshot(q, entry, n, state, 1L, "");
    }

    @Test public void bindOnlyWhileBridgeAudioPlayingAndReleaseOnPauseOrEnd() throws Exception {
        FakeBinding b = new FakeBinding();
        ActivePlaybackPriority p = new ActivePlaybackPriority(b);
        Object owner = new Object();
        QueueSnapshot q = snapshot("a", "content://local.salt.netease.audio/audio/7/synthetic");
        p.begin(owner, q);
        p.observe(owner, receipt(q, 0, PlaybackState.QUEUE_CONFIRMED, null));
        assertEquals(0, b.binds);
        p.observe(owner, receipt(q, 1, PlaybackState.BUFFERING, "entry"));
        p.observe(owner, receipt(q, 2, PlaybackState.PLAYING, "entry"));
        p.observe(owner, receipt(q, 3, PlaybackState.OUTPUT_UNCONFIRMED, "entry"));
        assertEquals(1, b.binds);
        assertEquals(0, b.unbinds);
        p.observe(owner, receipt(q, 4, PlaybackState.PAUSED, "entry"));
        assertEquals(1, b.unbinds);
        p.observe(owner, receipt(q, 5, PlaybackState.PLAYING, "entry"));
        assertEquals(2, b.binds);
        p.observe(owner, receipt(q, 6, PlaybackState.COMPLETED, "entry"));
        assertEquals(2, b.unbinds);
        p.observe(owner, receipt(q, 7, PlaybackState.PLAYING, "entry"));
        assertEquals(2, b.binds);
    }

    @Test public void neverPrioritizeLocalOrForeignContent() throws Exception {
        FakeBinding b = new FakeBinding();
        ActivePlaybackPriority p = new ActivePlaybackPriority(b);
        Object owner = new Object();
        for (String uri : new String[]{"file:///fixture.wav",
                "content://foreign.example/audio/7", "https://example.com/audio/file",
                "content://local.salt.netease.audio.evil/audio/7"}) {
            QueueSnapshot q = snapshot(uri, uri);
            p.begin(owner, q);
            p.observe(owner, receipt(q, 1, PlaybackState.PLAYING, "entry"));
        }
        assertEquals(0, b.binds);
        assertEquals(0, b.unbinds);
    }

    @Test public void staleRequestOrOwnerCannotHoldOrReleaseCurrentLease() throws Exception {
        FakeBinding b = new FakeBinding();
        ActivePlaybackPriority p = new ActivePlaybackPriority(b);
        Object old = new Object(), current = new Object();
        QueueSnapshot a = snapshot("a", "content://local.salt.netease.audio/audio/7/synthetic");
        QueueSnapshot c = snapshot("c", "content://local.salt.netease.audio/audio/7/synthetic");
        p.begin(old, a);
        p.observe(old, receipt(a, 1, PlaybackState.PLAYING, "entry"));
        p.begin(current, c);
        assertEquals(1, b.unbinds);
        p.observe(current, receipt(c, 2, PlaybackState.PLAYING, "entry"));
        p.releaseOwner(old);
        p.observe(old, receipt(a, 3, PlaybackState.PAUSED, "entry"));
        p.observe(current, receipt(c, 1, PlaybackState.PAUSED, "entry"));
        assertEquals(1, b.unbinds);
        p.cancel(current, c.getRequestId());
        assertEquals(2, b.unbinds);
    }

    @Test public void failedBindingDoesNotSpinOrChangePlayback() throws Exception {
        FakeBinding b = new FakeBinding(); b.succeeds = false;
        ActivePlaybackPriority p = new ActivePlaybackPriority(b);
        Object o = new Object();
        QueueSnapshot q = snapshot("a", "content://local.salt.netease.audio/audio/7/synthetic");
        p.begin(o, q);
        p.observe(o, receipt(q, 1, PlaybackState.PLAYING, "entry"));
        p.observe(o, receipt(q, 2, PlaybackState.PLAYING, "entry"));
        assertEquals(1, b.binds);
        p.observe(o, receipt(q, 3, PlaybackState.PAUSED, "entry"));
        assertEquals(0, b.unbinds);
        b.succeeds = true;
        p.observe(o, receipt(q, 4, PlaybackState.PLAYING, "entry"));
        assertEquals(2, b.binds);
        p.releaseOwner(o);
        assertEquals(1, b.unbinds);
    }
}
