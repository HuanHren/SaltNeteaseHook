package local.salt.netease;

import android.content.Context;

import local.salt.netease.host.SaltPlayer1300Adapter;

/**
 * Compatibility name for the previous native bridge. Full queue handoff now uses the versioned
 * adapter; the legacy single-URI method remains available for explicit rollback experiments only.
 */
@Deprecated
final class NativePlaybackBridge extends SaltPlayer1300Adapter {
    NativePlaybackBridge(Context context) {
        super(context);
    }

    /** Does not form a queue and is never used as an automatic full-queue fallback. */
    void playUri(String uri) {
        startLegacyUri(uri);
    }
}
