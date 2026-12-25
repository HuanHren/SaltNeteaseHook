package local.salt.netease.audio;

import static org.junit.Assert.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class AudioGrantSessionGuardTest {
    @Test public void cacheHitAndRefreshRejectOldGenerationBeforeNetwork() throws Exception {
        AtomicReference<String> active = new AtomicReference<>("42@g1");
        AtomicInteger calls = new AtomicInteger();
        AudioSourceResolver delegate = new AudioSourceResolver() {
            @Override public void requireCurrentAccount(String account) throws IOException {
                if (!active.get().equals(account)) throw new IOException("stale fixture");
            }
            @Override public AudioGrant resolve(String account, long song, AudioSourceInfo.Level level,
                                                CancellationToken token) {
                calls.incrementAndGet();
                return AudioTestSupport.grant(account, song, 1L);
            }
        };
        try (CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(
                delegate, Runnable::run, 8, () -> 2_000L)) {
            AudioGrant first = resolver.resolve("42@g1", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
            assertEquals("42@g1", first.getAccountId());
            resolver.resolve("42@g1", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
            assertEquals(1, calls.get());

            active.set("42@g2");
            try {
                resolver.resolve("42@g1", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
                fail("Stale cached authorization should be rejected");
            } catch (IOException expected) { assertEquals("stale fixture", expected.getMessage()); }
            try {
                resolver.refresh("42@g1", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
                fail("Stale authorization refresh should be rejected");
            } catch (IOException expected) { assertEquals("stale fixture", expected.getMessage()); }
            assertEquals(1, calls.get());

            AudioGrant current = resolver.resolve("42@g2", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
            resolver.invalidateAccount("42@g1");
            assertSame(current, resolver.resolve("42@g2", 7L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE));
            assertEquals(2, calls.get());
        }
    }
}
