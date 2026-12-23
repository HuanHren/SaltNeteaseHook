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
    TIMEOUT
}
