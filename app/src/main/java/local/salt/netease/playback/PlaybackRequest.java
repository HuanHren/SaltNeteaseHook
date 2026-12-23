package local.salt.netease.playback;

import local.salt.netease.model.Song;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Immutable user intent. Audio references remain unresolved until a delivery policy needs them. */
public final class PlaybackRequest {
    private final String requestId;
    private final String queueId;
    private final long revision;
    private final long sessionEpoch;
    private final String deliveryKey;
    private final List<QueueEntry> entries;
    private final int startIndex;

    public PlaybackRequest(String requestId, String queueId, long revision, long sessionEpoch,
                           String deliveryKey, List<QueueEntry> entries, int startIndex) {
        if (requestId == null || requestId.trim().isEmpty()
                || queueId == null || queueId.trim().isEmpty()) {
            throw new IllegalArgumentException("requestId and queueId are required");
        }
        if (revision <= 0L || sessionEpoch < 0L) {
            throw new IllegalArgumentException("Invalid revision or sessionEpoch");
        }
        if (entries == null) {
            throw new NullPointerException("entries == null");
        }
        this.requestId = requestId;
        this.queueId = queueId;
        this.revision = revision;
        this.sessionEpoch = sessionEpoch;
        this.deliveryKey = deliveryKey == null ? "" : deliveryKey;
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.startIndex = startIndex;
    }

    public static PlaybackRequest create(List<Song> songs, int startIndex, long sessionEpoch,
                                         String deliveryKey) {
        if (songs == null) {
            throw new NullPointerException("songs == null");
        }
        List<QueueEntry> entries = new ArrayList<>(songs.size());
        for (Song song : songs) {
            entries.add(QueueEntry.create(song));
        }
        String queueId = UUID.randomUUID().toString();
        return new PlaybackRequest(UUID.randomUUID().toString(), queueId, 1L, sessionEpoch,
                deliveryKey, entries, startIndex);
    }

    public String getRequestId() {
        return requestId;
    }

    public String getQueueId() {
        return queueId;
    }

    public long getRevision() {
        return revision;
    }

    public long getSessionEpoch() {
        return sessionEpoch;
    }

    public String getDeliveryKey() {
        return deliveryKey;
    }

    public List<QueueEntry> getEntries() {
        return entries;
    }

    public int getStartIndex() {
        return startIndex;
    }

    public String fingerprint() {
        StringBuilder value = new StringBuilder();
        value.append(sessionEpoch).append('|').append(deliveryKey).append('|').append(startIndex);
        for (QueueEntry entry : entries) {
            value.append('|').append(entry.getSong().getId()).append(':')
                    .append(entry.getSong().isPlayable() ? 1 : 0).append(':')
                    .append(entry.hasAudio() ? entry.getAudioUri() : "");
        }
        return value.toString();
    }
}
