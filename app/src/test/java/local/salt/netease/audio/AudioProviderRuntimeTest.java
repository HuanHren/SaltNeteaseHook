package local.salt.netease.audio;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AudioProviderRuntimeTest {
    @Test
    public void fiftyStandardQueueUrisAreLazyUniqueAndAuthenticate() throws Exception {
        AtomicInteger resolutions = new AtomicInteger();
        AudioSourceResolver resolver = (accountId, songId, requestedLevel, token) -> {
            resolutions.incrementAndGet();
            throw new AssertionError("Queue URI creation must not resolve the network source");
        };
        AudioProviderRuntime runtime = new AudioProviderRuntime(
                RuntimeEnvironment.getApplication(), resolver);
        try {
            Set<String> unique = new HashSet<>();
            for (int i = 0; i < 50; i++) {
                long songId = i + 1L;
                AudioRequest request = new AudioRequest("account", songId,
                        AudioSourceInfo.Level.STANDARD, -1L);
                String value = runtime.resolveContentUri(request, CancellationToken.NONE).toString();
                unique.add(value);
                AudioRequest restored = runtime.parseAndAuthenticate(android.net.Uri.parse(value));
                assertEquals("account", restored.getAccountId());
                assertEquals(songId, restored.getSongId());
                assertEquals(AudioSourceInfo.Level.STANDARD, restored.getRequestedLevel());
                assertEquals(-1L, restored.getVersion());
            }
            assertEquals(50, unique.size());
            assertEquals(0, resolutions.get());
        } finally {
            runtime.close();
        }
    }
}
