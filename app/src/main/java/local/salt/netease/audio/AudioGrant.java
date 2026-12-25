package local.salt.netease.audio;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** An authorized URL bound to one account, song, request level and content version. */
public final class AudioGrant {
    private final String accountId;
    private final long songId;
    private final AudioSourceInfo sourceInfo;
    private final String url;
    private final Map<String, String> headers;
    private final long resolvedAtMs;
    private final long expiresAtMs;

    public AudioGrant(String accountId, long songId, AudioSourceInfo sourceInfo, String url,
                      Map<String, String> headers, long resolvedAtMs) {
        if (accountId == null || accountId.trim().isEmpty()) {
            throw new IllegalArgumentException("accountId is required");
        }
        if (songId <= 0L || sourceInfo == null || resolvedAtMs < 0L) {
            throw new IllegalArgumentException("Invalid audio grant identity");
        }
        this.accountId = accountId;
        this.songId = songId;
        this.sourceInfo = sourceInfo;
        this.url = secureAudioUrl(url);
        LinkedHashMap<String, String> copy = new LinkedHashMap<>();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !entry.getKey().trim().isEmpty()) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        this.headers = Collections.unmodifiableMap(copy);
        this.resolvedAtMs = resolvedAtMs;
        this.expiresAtMs = expiration(resolvedAtMs, sourceInfo.getExpi());
    }

    public String getAccountId() {
        return accountId;
    }

    public long getSongId() {
        return songId;
    }

    public AudioSourceInfo getSourceInfo() {
        return sourceInfo;
    }

    public String getUrl() {
        return url;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public long getResolvedAtMs() {
        return resolvedAtMs;
    }

    public long getExpiresAtMs() {
        return expiresAtMs;
    }

    public boolean isExpired(long nowMs, long safetyWindowMs) {
        return expiresAtMs > 0L && nowMs >= Math.max(0L, expiresAtMs - safetyWindowMs);
    }

    public AudioCacheKey cacheKey() {
        return new AudioCacheKey(this);
    }

    private static long expiration(long resolvedAtMs, int expiSeconds) {
        if (expiSeconds <= 0) {
            return 0L;
        }
        long lifetimeMs = expiSeconds * 1_000L;
        return resolvedAtMs > Long.MAX_VALUE - lifetimeMs
                ? Long.MAX_VALUE : resolvedAtMs + lifetimeMs;
    }

    private static String secureAudioUrl(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Audio URL is required");
        }
        try {
            String url = value.trim();
            // The CDN may return HTTP. Keep the signed path and query intact on initial
            // resolution and refresh, before either a range read or a full download.
            if (url.regionMatches(true, 0, "http://", 0, 7)) {
                url = "https://" + url.substring(7);
            }
            URL parsed = new URL(url);
            if (!"https".equalsIgnoreCase(parsed.getProtocol()) || parsed.getHost().isEmpty()) {
                throw new IllegalArgumentException("An HTTPS audio URL with a host is required");
            }
            return parsed.toExternalForm();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid audio URL", e);
        }
    }
}
