package local.salt.netease.metadata;

import java.util.Objects;

/** Identity for an image and its current queue entry; old artwork cannot overwrite a new entry. */
public final class ArtworkIdentity {
    private final String accountId;
    private final long songId;
    private final String entryId;
    private final long resourceVersion;
    private final String url;
    private final int width;
    private final int height;

    public ArtworkIdentity(String accountId, long songId, String entryId, long resourceVersion,
                           String url, int width, int height) {
        if (accountId == null || accountId.trim().isEmpty() || songId <= 0L
                || entryId == null || entryId.trim().isEmpty() || url == null || url.trim().isEmpty()
                || resourceVersion < 0L || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Invalid artwork identity");
        }
        this.accountId = accountId;
        this.songId = songId;
        this.entryId = entryId;
        this.resourceVersion = resourceVersion;
        this.url = url;
        this.width = width;
        this.height = height;
    }

    public String getAccountId() { return accountId; }
    public long getSongId() { return songId; }
    public String getEntryId() { return entryId; }
    public long getResourceVersion() { return resourceVersion; }
    public String getUrl() { return url; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }

    String fileKey() {
        return accountId + "|" + songId + "|" + resourceVersion + "|" + width + "x" + height;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof ArtworkIdentity)) return false;
        ArtworkIdentity that = (ArtworkIdentity) other;
        return songId == that.songId && resourceVersion == that.resourceVersion
                && width == that.width && height == that.height
                && accountId.equals(that.accountId) && entryId.equals(that.entryId)
                && url.equals(that.url);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, songId, entryId, resourceVersion, url, width, height);
    }
}
