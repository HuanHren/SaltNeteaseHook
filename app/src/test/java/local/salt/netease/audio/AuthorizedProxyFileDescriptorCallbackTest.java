package local.salt.netease.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.system.ErrnoException;
import android.system.OsConstants;
import java.io.IOException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AuthorizedProxyFileDescriptorCallbackTest {
    @Test
    public void trueEndOfFileIsZeroBytesAndFailureRemainsErrno() throws Exception {
        AudioReadSession session = new AudioReadSession() {
            @Override public long length(CancellationToken token) { return 20L; }
            @Override public int read(long position, byte[] data, int offset, int count,
                                      CancellationToken token) throws Exception {
                if (position >= 20L) return -1;
                throw new IOException("https://untrusted.example/private?token=synthetic");
            }
            @Override public void close() {}
        };
        AuthorizedProxyFileDescriptorCallback callback = new AuthorizedProxyFileDescriptorCallback(session);
        assertEquals(20L, callback.onGetSize());
        assertEquals(0, callback.onRead(20L, 4, new byte[4]));
        try {
            callback.onRead(8L, 4, new byte[4]);
            fail("Non-EOF failure must never be treated as no more data");
        } catch (ErrnoException error) {
            assertEquals(OsConstants.EIO, error.errno);
            assertNull(error.getCause());
        }
        callback.onRelease();
    }
}
