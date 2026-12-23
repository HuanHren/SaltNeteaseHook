package local.salt.netease.audio;

import java.util.Objects;

final class AudioGrantKey {
    private final String accountId;
    private final long songId;
    private final AudioSourceInfo.Level requestedLevel;

    AudioGrantKey(String accountId, long songId, AudioSourceInfo.Level requestedLevel) {
        this.accountId = accountId;
        this.songId = songId;
        this.requestedLevel = requestedLevel;
    }

    AudioGrantKey(AudioGrant grant) {
        this(grant.getAccountId(), grant.getSongId(), grant.getSourceInfo().getRequestedLevel());
    }

    String getAccountId() {
        return accountId;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof AudioGrantKey)) {
            return false;
        }
        AudioGrantKey that = (AudioGrantKey) other;
        return songId == that.songId && accountId.equals(that.accountId)
                && requestedLevel == that.requestedLevel;
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, songId, requestedLevel);
    }
}
