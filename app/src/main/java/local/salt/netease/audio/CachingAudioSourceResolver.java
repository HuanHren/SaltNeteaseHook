package local.salt.netease.audio;

import java.io.IOException;
import java.util.concurrent.Executor;

/** Account-aware grant metadata LRU with expiry validation and coalesced refresh. */
public final class CachingAudioSourceResolver implements AudioSourceResolver, AutoCloseable {
    public interface Clock {
        long currentTimeMillis();
    }

    private static final long EXPIRY_SAFETY_MS = 30_000L;
    private final AudioSourceResolver delegate;
    private final Clock clock;
    private final LruMetadataCache<AudioGrantKey, AudioGrant> metadata;
    private final SingleFlight<AudioGrantKey, AudioGrant> refreshes;

    public CachingAudioSourceResolver(AudioSourceResolver delegate, Executor executor,
                                      int maxMetadataEntries, Clock clock) {
        if (delegate == null || clock == null) {
            throw new NullPointerException("delegate and clock are required");
        }
        this.delegate = delegate;
        this.clock = clock;
        this.metadata = new LruMetadataCache<>(maxMetadataEntries);
        this.refreshes = new SingleFlight<>(executor);
    }

    @Override
    public void requireCurrentAccount(String accountKey) throws Exception {
        delegate.requireCurrentAccount(accountKey);
    }

    @Override
    public AudioGrant resolve(String accountId, long songId,
                              AudioSourceInfo.Level requestedLevel,
                              CancellationToken token) throws Exception {
        if (accountId == null || accountId.trim().isEmpty() || songId <= 0L
                || requestedLevel == null || token == null) {
            throw new IllegalArgumentException("Invalid audio resolution request");
        }
        requireCurrentAccount(accountId);
        AudioGrantKey key = new AudioGrantKey(accountId, songId, requestedLevel);
        AudioGrant cached = metadata.get(key);
        if (isUsable(cached, key)) {
            requireCurrentAccount(accountId);
            return cached;
        }
        // Do not evict after a stale read: another refresh may have already installed
        // a newer grant. The single-flight loader checks the cache again atomically
        // with respect to its other loaders; an expired value is never returned.
        AudioGrant result = refreshes.call(key, sharedToken -> {
            requireCurrentAccount(accountId);
            AudioGrant recent = metadata.get(key);
            if (isUsable(recent, key)) {
                return recent;
            }
            AudioGrant fresh = delegate.resolve(accountId, songId, requestedLevel, sharedToken);
            validate(fresh, key);
            requireCurrentAccount(accountId);
            metadata.put(key, fresh);
            return fresh;
        }, token);
        requireCurrentAccount(accountId);
        return result;
    }

    public AudioGrant refresh(String accountId, long songId,
                              AudioSourceInfo.Level requestedLevel,
                              CancellationToken token) throws Exception {
        invalidate(accountId, songId, requestedLevel);
        return resolve(accountId, songId, requestedLevel, token);
    }

    public void invalidate(String accountId, long songId, AudioSourceInfo.Level requestedLevel) {
        metadata.remove(new AudioGrantKey(accountId, songId, requestedLevel));
    }

    public void invalidateAccount(String accountId) {
        if (accountId != null) {
            metadata.removeAccount(accountId);
        }
    }

    private boolean isUsable(AudioGrant grant, AudioGrantKey key) {
        return grant != null && new AudioGrantKey(grant).equals(key)
                && !grant.isExpired(clock.currentTimeMillis(), EXPIRY_SAFETY_MS);
    }

    private static void validate(AudioGrant grant, AudioGrantKey key) throws IOException {
        if (grant == null) {
            throw new IOException("No authorized audio source is available");
        }
        if (!new AudioGrantKey(grant).equals(key)) {
            throw new IOException("Resolver returned a grant for a different account or song");
        }
    }

    @Override
    public void close() {
        refreshes.close();
        metadata.clear();
    }
}
