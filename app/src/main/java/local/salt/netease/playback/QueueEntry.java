package local.salt.netease.playback;

import local.salt.netease.model.AudioSource;
import local.salt.netease.model.Song;

import java.util.UUID;

/** A unique position in a queue. Two entries may reference the same Netease songId. */
public final class QueueEntry {
    private final String entryId;
    private final Song song;
    private final String audioUri;
    private final long size;
    private final AudioSource audioSource;

    public QueueEntry(String entryId, Song song) {
        this(entryId, song, null, 0L, null);
    }

    private QueueEntry(String entryId, Song song, String audioUri, long size,
                       AudioSource audioSource) {
        if (entryId == null || entryId.trim().isEmpty()) {
            throw new IllegalArgumentException("entryId is required");
        }
        if (song == null) {
            throw new NullPointerException("song == null");
        }
        this.entryId = entryId;
        this.song = song;
        this.audioUri = audioUri;
        this.size = Math.max(0L, size);
        this.audioSource = audioSource;
    }

    public static QueueEntry create(Song song) {
        return new QueueEntry(UUID.randomUUID().toString(), song);
    }

    public static QueueEntry resolved(String entryId, Song song, String audioUri, long size,
                                      AudioSource audioSource) {
        if (audioUri == null || audioUri.trim().isEmpty()) {
            throw new IllegalArgumentException("audioUri is required");
        }
        return new QueueEntry(entryId, song, audioUri, size, audioSource);
    }

    public QueueEntry withAudio(String uri, long bytes, AudioSource source) {
        return resolved(entryId, song, uri, bytes, source);
    }

    public String getEntryId() {
        return entryId;
    }

    public Song getSong() {
        return song;
    }

    public String getAudioUri() {
        return audioUri;
    }

    public long getSize() {
        return size;
    }

    public AudioSource getAudioSource() {
        return audioSource;
    }

    public boolean hasAudio() {
        return audioUri != null && !audioUri.trim().isEmpty();
    }
}
