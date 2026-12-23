package local.salt.netease.metadata;

/** Immutable complete image bytes and their queue identity. */
public final class ArtworkResource {
    private final ArtworkIdentity identity;
    private final byte[] bytes;
    private final String sha256;

    ArtworkResource(ArtworkIdentity identity, byte[] bytes, String sha256) {
        this.identity = identity;
        this.bytes = bytes.clone();
        this.sha256 = sha256;
    }

    public ArtworkIdentity getIdentity() { return identity; }
    public byte[] getBytes() { return bytes.clone(); }
    public String getSha256() { return sha256; }
}
