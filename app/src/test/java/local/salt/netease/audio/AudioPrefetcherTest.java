package local.salt.netease.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AudioPrefetcherTest {
    @Test
    public void currentThenExactlyOneNextSongWithoutPlaylistTraversal() throws Exception {
        List<Long> calls = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch next = new CountDownLatch(1);
        AudioSourceResolver delegate = (account, song, level, token) -> {
            calls.add(song);
            if (song == 11L) {
                next.countDown();
            }
            return AudioTestSupport.grant(account, song, 1L);
        };
        CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(delegate,
                Runnable::run, 8, () -> 2_000L);
        AudioPrefetcher prefetcher = new AudioPrefetcher(resolver);
        CountDownLatch current = new CountDownLatch(1);
        prefetcher.select("a", 10L, 11L, AudioSourceInfo.Level.EXHIGH,
                new AudioPrefetcher.Callback() {
                    @Override
                    public void onCurrentResolved(long generation, AudioGrant grant) {
                        assertEquals(10L, grant.getSongId());
                        current.countDown();
                    }

                    @Override
                    public void onError(long generation, Exception error) {
                        throw new AssertionError(error);
                    }
                });
        assertTrue(current.await(2, TimeUnit.SECONDS));
        assertTrue(next.await(2, TimeUnit.SECONDS));
        assertEquals(java.util.Arrays.asList(10L, 11L), calls);
        prefetcher.close();
        resolver.close();
    }

    @Test
    public void accountSwitchCancelsOldWorkAndSuppressesStaleCallback() throws Exception {
        CountDownLatch oldStarted = new CountDownLatch(1);
        CountDownLatch newCurrent = new CountDownLatch(1);
        List<Long> staleCallbacks = Collections.synchronizedList(new ArrayList<>());
        AudioSourceResolver delegate = (account, song, level, token) -> {
            if (account.equals("old")) {
                oldStarted.countDown();
                CountDownLatch cancelled = new CountDownLatch(1);
                token.onCancel(cancelled::countDown);
                assertTrue(cancelled.await(2, TimeUnit.SECONDS));
                token.throwIfCancelled();
            }
            return AudioTestSupport.grant(account, song, 1L);
        };
        CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(delegate,
                Runnable::run, 8, () -> 2_000L);
        AudioPrefetcher prefetcher = new AudioPrefetcher(resolver);
        prefetcher.select("old", 1L, 2L, AudioSourceInfo.Level.EXHIGH, callback(staleCallbacks));
        assertTrue(oldStarted.await(2, TimeUnit.SECONDS));
        prefetcher.select("new", 3L, 4L, AudioSourceInfo.Level.EXHIGH,
                new AudioPrefetcher.Callback() {
                    @Override
                    public void onCurrentResolved(long generation, AudioGrant grant) {
                        assertEquals("new", grant.getAccountId());
                        newCurrent.countDown();
                    }

                    @Override
                    public void onError(long generation, Exception error) {
                        throw new AssertionError(error);
                    }
                });
        assertTrue(newCurrent.await(2, TimeUnit.SECONDS));
        assertTrue(staleCallbacks.isEmpty());
        assertFalse(resolver.resolve("new", 3L, AudioSourceInfo.Level.EXHIGH,
                CancellationToken.NONE).getAccountId().equals("old"));
        prefetcher.close();
        resolver.close();
    }

    private static AudioPrefetcher.Callback callback(List<Long> callbacks) {
        return new AudioPrefetcher.Callback() {
            @Override
            public void onCurrentResolved(long generation, AudioGrant grant) {
                callbacks.add(grant.getSongId());
            }

            @Override
            public void onError(long generation, Exception error) {
                callbacks.add(-1L);
            }
        };
    }
}
