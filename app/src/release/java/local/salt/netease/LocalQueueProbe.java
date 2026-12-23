package local.salt.netease;

import android.content.Context;

import local.salt.netease.playback.PlaybackRequest;

/** Release builds never expose the local queue probe. */
final class LocalQueueProbe {
    private LocalQueueProbe() {
    }

    static boolean isEnabled() {
        return false;
    }

    static PlaybackRequest create(Context context, int kind) {
        throw new UnsupportedOperationException("Local queue probe is debug-only");
    }
}
