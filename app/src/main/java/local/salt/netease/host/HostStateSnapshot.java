package local.salt.netease.host;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Atomic host observations captured from Salt Player's queue and playback state flows. */
public final class HostStateSnapshot {
    final List<String> normalSongIds;
    final String activeSongId;
    final String publishedSongId;
    final boolean controllerPlaying;
    final boolean outputActive;
    final boolean buffering;
    final long positionMs;
    final boolean playbackAvailable;

    public HostStateSnapshot(List<String> normalSongIds, String activeSongId,
                             String publishedSongId, boolean controllerPlaying,
                             boolean outputActive, boolean buffering, long positionMs) {
        this(normalSongIds, activeSongId, publishedSongId, controllerPlaying,
                outputActive, buffering, positionMs, true);
    }

    public HostStateSnapshot(List<String> normalSongIds, String activeSongId,
                             String publishedSongId, boolean controllerPlaying,
                             boolean outputActive, boolean buffering, long positionMs,
                             boolean playbackAvailable) {
        this.normalSongIds = Collections.unmodifiableList(new ArrayList<>(normalSongIds));
        this.activeSongId = activeSongId;
        this.publishedSongId = publishedSongId;
        this.controllerPlaying = controllerPlaying;
        this.outputActive = outputActive;
        this.buffering = buffering;
        this.positionMs = positionMs;
        this.playbackAvailable = playbackAvailable;
    }
}
