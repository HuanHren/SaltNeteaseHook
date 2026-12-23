package local.salt.netease.playback;

/** Version-specific host boundary. Implementations must not perform network or disk IO on UI threads. */
public interface HostAdapter {
    interface Callback {
        void onReceipt(PlaybackReceipt receipt);
    }

    HostCapabilities getCapabilities();

    void submit(QueueSnapshot snapshot, Callback callback);

    void cancel(String requestId);

    void toggle();

    void next();

    void previous();

    void pause();

    void close();
}
