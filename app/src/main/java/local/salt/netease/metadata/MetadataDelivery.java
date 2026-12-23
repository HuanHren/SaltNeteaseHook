package local.salt.netease.metadata;

/** Host-specific delivery boundary. Implementations may only report what they actually performed. */
public interface MetadataDelivery {
    MetadataDeliveryStatus deliverArtwork(ArtworkResource resource);

    MetadataDeliveryStatus deliverLyrics(LyricDocument document);
}
