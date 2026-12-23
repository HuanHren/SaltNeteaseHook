package local.salt.netease.audio;

import java.io.IOException;

import local.salt.netease.model.AudioSource;
import local.salt.netease.net.NeteaseApi;

/** Adapter for the existing API; richer expi/version/trial fields use the same public model. */
public final class NeteaseAudioSourceResolver implements AudioSourceResolver {
    private final NeteaseApi api;

    public NeteaseAudioSourceResolver(NeteaseApi api) {
        if (api == null) {
            throw new NullPointerException("api == null");
        }
        this.api = api;
    }

    @Override
    public AudioGrant resolve(String accountId, long songId,
                              AudioSourceInfo.Level requestedLevel,
                              CancellationToken token) throws Exception {
        token.throwIfCancelled();
        AudioSource source = api.songSource(songId, requestedLevel.apiValue());
        token.throwIfCancelled();
        if (source == null) {
            throw new IOException("No authorized Netease audio source is available");
        }
        String actualLevel = source.getLevel();
        if (actualLevel == null || actualLevel.trim().isEmpty()) {
            actualLevel = "unknown";
        }
        // NeteaseApi's legacy model exposes actual level/format/bitrate but not expi/version/trial.
        AudioSourceInfo info = new AudioSourceInfo(requestedLevel, actualLevel,
                source.getFormat(), source.getBitrate(), false, 0L, 0L, 0, 0L);
        return new AudioGrant(accountId, songId, info, source.getUrl(), api.playbackHeaders(),
                System.currentTimeMillis());
    }
}
