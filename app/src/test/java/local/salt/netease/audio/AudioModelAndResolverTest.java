package local.salt.netease.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class AudioModelAndResolverTest {
    @Test
    public void cleartextCdnGrantUsesHttpsBeforeFirstRangeRead() {
        AudioSourceInfo info = AudioSourceInfo.of(AudioSourceInfo.Level.LOSSLESS,
                "hires", "flac", 0, 120, 1L);
        AudioGrant grant = new AudioGrant("account", 42L, info,
                "http://m803.music.126.net/a%2Fb/song.flac?key=a+b%3D&v=1", null, 0L);

        HttpTransport.Request first = HttpTransport.Request.range(grant, 0, 262143);
        assertEquals("https://m803.music.126.net/a%2Fb/song.flac?key=a+b%3D&v=1", first.getUrl());
        assertEquals("bytes=0-262143", first.rangeHeader());
    }

    @Test
    public void unknownFormatIsNotReportedAsMp3() {
        AudioSourceInfo info = AudioSourceInfo.of(AudioSourceInfo.Level.EXHIGH,
                "unknown", "unknown", 0, 0, 1L);
        assertEquals("unknown", info.getFormat());
    }

    @Test
    public void nineLevelsTrialExpiryAndCacheIdentityAreExplicit() {
        assertEquals(9, AudioSourceInfo.Level.values().length);
        assertEquals(AudioSourceInfo.Level.DOLBY,
                AudioSourceInfo.Level.fromApiValue(" DOLBY "));
        AudioSourceInfo trial = new AudioSourceInfo(AudioSourceInfo.Level.HIRES, "lossless",
                "flac", 1_411_200L, true, 0L, 60_000L, 120, 7L);
        AudioGrant grant = new AudioGrant("account-a", 42L, trial,
                "https://cdn.example/song", null, 10_000L);
        assertTrue(grant.getSourceInfo().isTrial());
        assertEquals("flac", grant.getSourceInfo().getFormat());
        assertEquals(1_411_200L, grant.getSourceInfo().getBitrate());
        assertEquals(130_000L, grant.getExpiresAtMs());
        assertFalse(grant.isExpired(99_999L, 0L));
        assertTrue(grant.isExpired(100_000L, 30_000L));
        assertNotEquals(grant.cacheKey(), AudioTestSupport.grant("account-b", 42L, 7L).cacheKey());
        assertNotEquals(grant.cacheKey(), AudioTestSupport.grant("account-a", 42L, 8L).cacheKey());
    }

    @Test
    public void metadataLruUsesAccessOrderAndAccountIsolation() {
        LruMetadataCache<AudioGrantKey, AudioGrant> lru = new LruMetadataCache<>(2);
        AudioGrant a = AudioTestSupport.grant("a", 1L, 1L);
        AudioGrant b = AudioTestSupport.grant("a", 2L, 1L);
        AudioGrant c = AudioTestSupport.grant("b", 3L, 1L);
        lru.put(new AudioGrantKey(a), a);
        lru.put(new AudioGrantKey(b), b);
        assertEquals(a, lru.get(new AudioGrantKey(a)));
        lru.put(new AudioGrantKey(c), c);
        assertEquals(2, lru.size());
        assertEquals(1, lru.removeAccount("a").size());
        assertEquals(1, lru.size());
    }

    @Test
    public void concurrentResolutionUsesOneSingleFlightRefresh() throws Exception {
        ExecutorService executor = Executors.newCachedThreadPool();
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        AudioGrant expected = AudioTestSupport.grant("a", 1L, 1L);
        AudioSourceResolver delegate = (account, song, level, token) -> {
            calls.incrementAndGet();
            loaderStarted.countDown();
            assertTrue(releaseLoader.await(2, TimeUnit.SECONDS));
            return expected;
        };
        CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(delegate, executor,
                8, () -> 2_000L);
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(8);
        for (int i = 0; i < 8; i++) {
            executor.execute(() -> {
                try {
                    assertEquals(expected, resolver.resolve("a", 1L,
                            AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE));
                } catch (Throwable error) {
                    failures.add(error);
                } finally {
                    done.countDown();
                }
            });
        }
        assertTrue(loaderStarted.await(2, TimeUnit.SECONDS));
        releaseLoader.countDown();
        assertTrue(done.await(3, TimeUnit.SECONDS));
        assertTrue(failures.toString(), failures.isEmpty());
        assertEquals(1, calls.get());
        resolver.close();
        executor.shutdownNow();
    }

    @Test
    public void staleReaderCannotEvictNewlyRefreshedGrant() throws Exception {
        ExecutorService executor = Executors.newCachedThreadPool();
        CountDownLatch staleReaderHasValue = new CountDownLatch(1);
        CountDownLatch allowStaleReader = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(0L);
        ThreadLocal<Boolean> delayNextClock = ThreadLocal.withInitial(() -> false);
        AudioGrant oldGrant = AudioTestSupport.grant("a", 1L, 1L, 30);
        AudioGrant newGrant = AudioTestSupport.grant("a", 1L, 2L, 120);
        CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(
                (account, song, level, token) -> calls.incrementAndGet() == 1 ? oldGrant : newGrant,
                executor, 8, () -> {
                    if (delayNextClock.get()) {
                        delayNextClock.set(false);
                        staleReaderHasValue.countDown();
                        try {
                            if (!allowStaleReader.await(3, TimeUnit.SECONDS)) throw new AssertionError("stale reader timed out");
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(e);
                        }
                    }
                    return now.get();
                });
        try {
            assertEquals(oldGrant, resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE));
            now.set(2_000L);
            java.util.concurrent.Future<AudioGrant> delayed = executor.submit(() -> {
                delayNextClock.set(true);
                return resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
            });
            assertTrue(staleReaderHasValue.await(2, TimeUnit.SECONDS));
            assertEquals(newGrant, resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE));
            allowStaleReader.countDown();
            assertEquals(newGrant, delayed.get(3, TimeUnit.SECONDS));
            assertEquals(2, calls.get());
        } finally {
            allowStaleReader.countDown();
            resolver.close();
            executor.shutdownNow();
        }
    }

    @Test
    public void cancellingOneWaiterDoesNotCancelSharedRefreshForAnother() throws Exception {
        ExecutorService executor = Executors.newCachedThreadPool();
        SingleFlight<String, String> flight = new SingleFlight<>(executor);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger cancellations = new AtomicInteger();
        AudioCancellation first = new AudioCancellation();
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        executor.execute(() -> {
            try {
                flight.call("key", token -> {
                    token.onCancel(cancellations::incrementAndGet);
                    started.countDown();
                    while (!token.isCancelled()) {
                        if (finish.await(20L, TimeUnit.MILLISECONDS)) {
                            break;
                        }
                    }
                    token.throwIfCancelled();
                    return "value";
                }, first);
            } catch (Throwable error) {
                failures.add(error);
            }
        });
        assertTrue(started.await(2, TimeUnit.SECONDS));
        CountDownLatch secondStarted = new CountDownLatch(1);
        List<String> secondResult = Collections.synchronizedList(new ArrayList<>());
        executor.execute(() -> {
            secondStarted.countDown();
            try {
                secondResult.add(flight.call("key", token -> "duplicate", CancellationToken.NONE));
            } catch (Exception error) {
                failures.add(error);
            }
        });
        assertTrue(secondStarted.await(1, TimeUnit.SECONDS));
        Thread.sleep(100L);
        first.cancel();
        Thread.sleep(100L);
        assertEquals(0, cancellations.get());
        finish.countDown();
        long deadline = System.currentTimeMillis() + 2_000L;
        while (secondResult.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertEquals(java.util.Collections.singletonList("value"), secondResult);
        assertEquals(1, failures.size());
        assertTrue(failures.get(0) instanceof java.io.InterruptedIOException);
        flight.close();
        executor.shutdownNow();
    }

    @Test
    public void refreshFailureIsNotCachedAndAccountSwitchCannotReuseMetadata() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AudioSourceResolver delegate = (account, song, level, token) -> {
            if (calls.incrementAndGet() == 1) {
                throw new java.io.IOException("temporary");
            }
            return AudioTestSupport.grant(account, song, 1L);
        };
        CachingAudioSourceResolver resolver = new CachingAudioSourceResolver(delegate,
                Runnable::run, 8, () -> 2_000L);
        try {
            resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
            fail("Expected refresh failure");
        } catch (java.io.IOException expected) {
            assertEquals("temporary", expected.getMessage());
        }
        resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
        resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
        assertEquals(2, calls.get());
        resolver.resolve("b", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
        resolver.invalidateAccount("a");
        resolver.resolve("a", 1L, AudioSourceInfo.Level.EXHIGH, CancellationToken.NONE);
        assertEquals(4, calls.get());
        resolver.close();
    }
}
