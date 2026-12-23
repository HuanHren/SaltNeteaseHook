package local.salt.netease.audio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/** Stable identity for bytes; URL expiry never changes this key, while content version does. */
public final class AudioCacheKey {
    private final String accountId;
    private final long songId;
    private final AudioSourceInfo.Level requestedLevel;
    private final String actualLevel;
    private final String format;
    private final long version;
    private final boolean trial;
    private final long trialStartMs;
    private final long trialEndMs;

    public AudioCacheKey(AudioGrant grant) {
        this(grant.getAccountId(), grant.getSongId(), grant.getSourceInfo());
    }

    public AudioCacheKey(String accountId, long songId, AudioSourceInfo info) {
        if (accountId == null || accountId.isEmpty() || songId <= 0L || info == null) {
            throw new IllegalArgumentException("Invalid cache key");
        }
        this.accountId = accountId;
        this.songId = songId;
        this.requestedLevel = info.getRequestedLevel();
        this.actualLevel = info.getActualLevel();
        this.format = info.getFormat();
        this.version = info.getVersion();
        this.trial = info.isTrial();
        this.trialStartMs = info.getTrialStartMs();
        this.trialEndMs = info.getTrialEndMs();
    }

    public String getAccountId() {
        return accountId;
    }

    public long getSongId() {
        return songId;
    }

    public AudioSourceInfo.Level getRequestedLevel() {
        return requestedLevel;
    }

    public String getFormat() {
        return format;
    }

    public long getVersion() {
        return version;
    }

    String getActualLevel() {
        return actualLevel;
    }

    boolean isTrial() {
        return trial;
    }

    long getTrialStartMs() {
        return trialStartMs;
    }

    long getTrialEndMs() {
        return trialEndMs;
    }

    public String fileToken() {
        return sha256(accountId + "\n" + songId + "\n" + requestedLevel.apiValue() + "\n"
                + actualLevel + "\n" + format + "\n" + version + "\n" + trial + "\n"
                + trialStartMs + "\n" + trialEndMs);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof AudioCacheKey)) {
            return false;
        }
        AudioCacheKey that = (AudioCacheKey) other;
        return songId == that.songId && version == that.version && trial == that.trial
                && trialStartMs == that.trialStartMs && trialEndMs == that.trialEndMs
                && accountId.equals(that.accountId) && requestedLevel == that.requestedLevel
                && actualLevel.equals(that.actualLevel) && format.equals(that.format);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, songId, requestedLevel, actualLevel, format, version,
                trial, trialStartMs, trialEndMs);
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) {
                result.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
