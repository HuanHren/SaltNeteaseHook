package local.salt.netease.audio;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Resolves the current song on its own executor, then prefetches at most one next song. */
public final class AudioPrefetcher implements AutoCloseable {
    public interface Callback {
        void onCurrentResolved(long generation, AudioGrant grant);

        void onError(long generation, Exception error);
    }

    private final CachingAudioSourceResolver resolver;
    private final ExecutorService currentExecutor;
    private final ExecutorService nextExecutor;
    private final AtomicLong generation = new AtomicLong();
    private volatile AudioCancellation active = new AudioCancellation();

    public AudioPrefetcher(CachingAudioSourceResolver resolver) {
        if (resolver == null) {
            throw new NullPointerException("resolver == null");
        }
        this.resolver = resolver;
        this.currentExecutor = Executors.newSingleThreadExecutor();
        this.nextExecutor = Executors.newSingleThreadExecutor();
    }

    /** nextSongId <= 0 disables prefetch. No queue list is copied or traversed. */
    public long select(String accountId, long currentSongId, long nextSongId,
                       AudioSourceInfo.Level level, Callback callback) {
        if (callback == null) {
            throw new NullPointerException("callback == null");
        }
        long selectedGeneration = generation.incrementAndGet();
        AudioCancellation previous = active;
        AudioCancellation cancellation = new AudioCancellation();
        active = cancellation;
        previous.cancel();
        currentExecutor.execute(() -> resolveCurrent(selectedGeneration, accountId, currentSongId,
                nextSongId, level, callback, cancellation));
        return selectedGeneration;
    }

    private void resolveCurrent(long selectedGeneration, String accountId, long currentSongId,
                                long nextSongId, AudioSourceInfo.Level level, Callback callback,
                                AudioCancellation cancellation) {
        try {
            AudioGrant current = resolver.resolve(accountId, currentSongId, level, cancellation);
            if (!isCurrent(selectedGeneration, cancellation)) {
                return;
            }
            callback.onCurrentResolved(selectedGeneration, current);
            if (nextSongId > 0L && isCurrent(selectedGeneration, cancellation)) {
                nextExecutor.execute(() -> resolveNext(selectedGeneration, accountId, nextSongId,
                        level, cancellation));
            }
        } catch (Exception error) {
            if (isCurrent(selectedGeneration, cancellation)) {
                callback.onError(selectedGeneration, error);
            }
        }
    }

    private void resolveNext(long selectedGeneration, String accountId, long nextSongId,
                             AudioSourceInfo.Level level, AudioCancellation cancellation) {
        try {
            resolver.resolve(accountId, nextSongId, level, cancellation);
        } catch (Exception ignored) {
            // A failed speculative request must not replace or fail current playback.
        }
    }

    private boolean isCurrent(long selectedGeneration, AudioCancellation cancellation) {
        return generation.get() == selectedGeneration && active == cancellation
                && !cancellation.isCancelled();
    }

    public void cancel() {
        generation.incrementAndGet();
        active.cancel();
    }

    @Override
    public void close() {
        cancel();
        currentExecutor.shutdownNow();
        nextExecutor.shutdownNow();
    }
}
