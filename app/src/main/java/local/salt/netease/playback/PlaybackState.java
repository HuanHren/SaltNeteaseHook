package local.salt.netease.playback;

/** Observable stages of a queue handoff. A dispatch callback is not playback evidence. */
public enum PlaybackState {
    IDLE,
    PREPARING,
    RESOLVING,
    DISPATCHING,
    DISPATCHED,
    HOST_ACCEPTED,
    QUEUE_CONFIRMED,
    PLAYBACK_CONFIRMED,
    PLAYING,
    PAUSED,
    BUFFERING,
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMEOUT,
    /** Host control/clock reports playing while host output flag is not active.
     * Appended so the existing integer IPC values are unchanged. */
    OUTPUT_UNCONFIRMED
}
