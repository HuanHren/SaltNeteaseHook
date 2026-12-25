package local.salt.netease.audio;

import android.system.ErrnoException;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AudioProxySessionGuardTest {
    @Test public void alreadyOpenProxyCannotReadAfterAccountSwitchButLeaseStillCloses() throws Exception {
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicInteger reads = new AtomicInteger();
        AudioReadSession session = new AudioReadSession() {
            @Override public long length(CancellationToken token) { return 32L; }
            @Override public int read(long position, byte[] buffer, int offset, int length,
                                      CancellationToken token) {
                reads.incrementAndGet();
                return length;
            }
            @Override public void close() { closed.set(true); }
        };
        AuthorizedProxyFileDescriptorCallback callback = new AuthorizedProxyFileDescriptorCallback(
                session, () -> { if (!active.get()) throw new IOException("stale fixture"); });
        assertEquals(8, callback.onRead(0, 8, new byte[8]));
        active.set(false);
        try {
            callback.onRead(8, 8, new byte[8]);
            fail("Old descriptor should not read bytes");
        } catch (ErrnoException expected) { }
        try {
            callback.onGetSize();
            fail("Old descriptor should not reveal size");
        } catch (ErrnoException expected) { }
        assertEquals(1, reads.get());
        callback.onRelease();
        assertTrue(closed.get());
    }
}
