package local.salt.netease.model;

/** Immutable summary of a Netease playlist. */
public final class PlaylistBrief {
    private final long id;
    private final String name;
    private final String creator;
    private final int trackCount;

    public PlaylistBrief(long id, String name, String creator, int trackCount) {
        this.id = id;
        this.name = name;
        this.creator = creator;
        this.trackCount = trackCount;
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCreator() {
        return creator;
    }

    public int getTrackCount() {
        return trackCount;
    }
}
