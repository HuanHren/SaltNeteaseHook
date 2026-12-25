package local.salt.netease.audio;

import java.io.IOException;
import java.util.concurrent.Executor;

/** Complete-file path shared by API 24/25 and servers which answer Range with 200. */
public final class AudioDownloader {
    private final AudioBlobStore store;
    private final HttpTransport transport;
    private final SingleFlight<AudioCacheKey, AudioBlobStore.CacheEntry> downloads;

    public AudioDownloader(AudioBlobStore store, HttpTransport transport, Executor executor) {
        if (store == null || transport == null) {
            throw new NullPointerException("store and transport are required");
        }
        this.store = store;
        this.transport = transport;
        this.downloads = new SingleFlight<>(executor);
    }

    public AudioBlobStore.CacheEntry materialize(AudioGrant grant, CancellationToken token)
            throws Exception {
        AudioBlobStore.CacheEntry cached = store.findValid(grant.cacheKey());
        if (cached != null) {
            return cached;
        }
        return downloads.call(grant.cacheKey(), sharedToken -> {
            AudioBlobStore.CacheEntry existing = store.findValid(grant.cacheKey());
            if (existing != null) {
                return existing;
            }
            HttpTransport.Response response = transport.execute(
                    HttpTransport.Request.range(grant, 0L, -1L), sharedToken);
            try (HttpTransport.Response closeable = response) {
                return consumeComplete(grant, response, -1L, sharedToken);
            }
        }, token);
    }

    AudioBlobStore.CacheEntry consumeComplete(AudioGrant grant, HttpTransport.Response response,
                                              long requiredResourceLength,
                                              CancellationToken token) throws IOException {
        int status = response.getStatusCode();
        if (status == 401 || status == 403) {
            throw new HttpStatusException(status, "Audio authorization expired: HTTP " + status);
        }
        if (status == 416) {
            throw new RangeNotSatisfiableException(
                    RangeHeaders.requireUnsatisfied(response).total);
        }
        if (status == 200) {
            long bodyLength = response.getContentLength();
            return store.put(grant.cacheKey(), response.getBody(), bodyLength,
                    requiredResourceLength, token);
        }
        if (status == 206) {
            RangeHeaders.ContentRange range = RangeHeaders.requireSatisfied(response, 0L, -1L);
            if (range.start != 0L || range.end != range.total - 1L) {
                throw new IOException("A complete download cannot use a partial HTTP 206 body");
            }
            if (requiredResourceLength >= 0L && requiredResourceLength != range.total) {
                throw new SourceChangedException("Source length changed during full download");
            }
            return store.put(grant.cacheKey(), response.getBody(), range.length(), range.total,
                    token);
        }
        throw new HttpStatusException(status, "Unexpected audio HTTP status " + status);
    }

    boolean hasInFlightDownloads() { return downloads.hasInFlight(); }

    public void close() {
        downloads.close();
    }
}
