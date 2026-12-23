package local.salt.netease.model;

/** Immutable song metadata returned by Netease APIs. */
public final class Song {
    private final long id;
    private final String name;
    private final String artists;
    private final String album;
    private final String picUrl;
    private final long durationMs;
    private final int fee;
    private final boolean playable;
    private final String recommendReason;

    public Song(long id, String name, String artists, String album, String picUrl,
                long durationMs, int fee, boolean playable) {
        this(id, name, artists, album, picUrl, durationMs, fee, playable, "");
    }

    public Song(long id, String name, String artists, String album, String picUrl,
                long durationMs, int fee, boolean playable, String recommendReason) {
        this.id = id;
        this.name = name;
        this.artists = artists;
        this.album = album;
        this.picUrl = picUrl;
        this.durationMs = durationMs;
        this.fee = fee;
        this.playable = playable;
        this.recommendReason = recommendReason == null ? "" : recommendReason;
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getArtists() {
        return artists;
    }

    public String getAlbum() {
        return album;
    }

    public String getPicUrl() {
        return picUrl;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public int getFee() {
        return fee;
    }

    public boolean isPlayable() {
        return playable;
    }

    public String getRecommendReason() {
        return recommendReason;
    }

    @Override
    public String toString() {
        return "Song{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", artists='" + artists + '\'' +
                ", album='" + album + '\'' +
                ", durationMs=" + durationMs +
                ", fee=" + fee +
                ", playable=" + playable +
                '}';
    }
}
