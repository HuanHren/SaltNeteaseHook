package local.salt.netease.audio;

/** A single lazy queue item. Version -1 means "resolve now", never "mix any version". */
public final class AudioRequest {
    private final String accountId;
    private final long songId;
    private final AudioSourceInfo.Level requestedLevel;
    private final long version;

    public AudioRequest(String accountId, long songId, AudioSourceInfo.Level requestedLevel,
                        long version) {
        if (accountId == null || accountId.trim().isEmpty() || songId <= 0L
                || requestedLevel == null || version < -1L) {
            throw new IllegalArgumentException("Invalid audio request");
        }
        this.accountId = accountId;
        this.songId = songId;
        this.requestedLevel = requestedLevel;
        this.version = version;
    }

    public AudioRequest(String accountId, long songId, AudioSourceInfo.Level requestedLevel) {
        this(accountId, songId, requestedLevel, -1L);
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

    public long getVersion() {
        return version;
    }

    public AudioRequest withVersion(long resolvedVersion) {
        return new AudioRequest(accountId, songId, requestedLevel, resolvedVersion);
    }
}
