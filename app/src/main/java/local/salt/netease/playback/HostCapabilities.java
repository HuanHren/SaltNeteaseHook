package local.salt.netease.playback;

/** Capabilities proven by a specific host adapter, not inferred from method presence alone. */
public final class HostCapabilities {
    private final boolean queueSubmission;
    private final boolean explicitStartIndex;
    private final boolean queueObservation;
    private final boolean playbackObservation;

    public HostCapabilities(boolean queueSubmission, boolean explicitStartIndex,
                            boolean queueObservation, boolean playbackObservation) {
        this.queueSubmission = queueSubmission;
        this.explicitStartIndex = explicitStartIndex;
        this.queueObservation = queueObservation;
        this.playbackObservation = playbackObservation;
    }

    public boolean hasQueueSubmission() {
        return queueSubmission;
    }

    public boolean hasExplicitStartIndex() {
        return explicitStartIndex;
    }

    public boolean hasQueueObservation() {
        return queueObservation;
    }

    public boolean hasPlaybackObservation() {
        return playbackObservation;
    }
}
