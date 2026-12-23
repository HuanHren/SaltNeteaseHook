package local.salt.netease.playback;

/** A host observation tied to one immutable request and monotonically ordered sequence. */
public final class PlaybackReceipt {
    private final String requestId;
    private final String queueId;
    private final long revision;
    private final String entryId;
    private final long sequence;
    private final PlaybackState state;
    private final long positionMs;
    private final String reason;

    public PlaybackReceipt(String requestId, String queueId, long revision, String entryId,
                           long sequence, PlaybackState state, long positionMs, String reason) {
        if (requestId == null || queueId == null || state == null) {
            throw new IllegalArgumentException("Incomplete playback receipt");
        }
        this.requestId = requestId;
        this.queueId = queueId;
        this.revision = revision;
        this.entryId = entryId;
        this.sequence = sequence;
        this.state = state;
        this.positionMs = Math.max(0L, positionMs);
        this.reason = reason == null ? "" : reason;
    }

    static PlaybackReceipt forRequest(PlaybackRequest request, PlaybackState state, String reason) {
        return new PlaybackReceipt(request.getRequestId(), request.getQueueId(), request.getRevision(),
                null, 0L, state, 0L, reason);
    }

    public static PlaybackReceipt forSnapshot(QueueSnapshot snapshot, String entryId, long sequence,
                                              PlaybackState state, long positionMs, String reason) {
        return new PlaybackReceipt(snapshot.getRequestId(), snapshot.getQueueId(),
                snapshot.getRevision(), entryId, sequence, state, positionMs, reason);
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

    public String getEntryId() {
        return entryId;
    }

    public long getSequence() {
        return sequence;
    }

    public PlaybackState getState() {
        return state;
    }

    public long getPositionMs() {
        return positionMs;
    }

    public String getReason() {
        return reason;
    }
}
