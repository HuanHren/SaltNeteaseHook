package local.salt.netease.host;

import local.salt.netease.model.AudioSource;
import local.salt.netease.playback.QueueEntry;

/** Pure mapping to the 32 arguments of Salt Player 13.0.0's Song constructor. */
public final class HostSongSpec {
    public static final Class<?>[] CONSTRUCTOR_TYPES = {
            String.class, int.class, int.class, long.class,
            String.class, String.class, String.class, long.class, long.class,
            String.class, String.class, String.class, String.class,
            int.class, int.class, long.class, long.class,
            int.class, int.class, int.class, String.class,
            long.class, long.class, int.class,
            boolean.class, boolean.class, boolean.class,
            String.class, String.class, String.class, Integer.class, Double.class
    };

    private final QueueEntry entry;
    private final int position;
    private final long now;

    private HostSongSpec(QueueEntry entry, int position, long now) {
        this.entry = entry;
        this.position = position;
        this.now = now;
    }

    public static HostSongSpec from(QueueEntry entry, int position, long now) {
        if (entry == null || !entry.hasAudio()) {
            throw new IllegalArgumentException("Resolved queue entry is required");
        }
        if (position < 0) {
            throw new IllegalArgumentException("position must be non-negative");
        }
        return new HostSongSpec(entry, position, now);
    }

    public Object[] toConstructorArguments() {
        AudioSource source = entry.getAudioSource();
        return new Object[]{
                hostId(entry), position, 2, 0L,
                "", "", entry.getAudioUri(), 0L, 0L,
                entry.getSong().getName(), entry.getSong().getArtists(),
                entry.getSong().getArtists(), entry.getSong().getAlbum(),
                0, clampInt(source == null ? 0L : source.getBitrate()),
                entry.getSize(), entry.getSong().getDurationMs(),
                0, 0, 0, "", now, now, 0,
                true, false, false, "", "", "", null, null
        };
    }

    public static String hostId(QueueEntry entry) {
        return "netease_" + entry.getEntryId();
    }

    private static int clampInt(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }
}
