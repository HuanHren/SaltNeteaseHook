package local.salt.netease.metadata;

/** Explicit evidence levels; HOST_DISPLAY_PENDING never implies host rendering. */
public enum MetadataDeliveryStatus {
    FETCHED,
    DELIVERED,
    SIMULATED_PASSED,
    HOST_DISPLAY_PENDING,
    UNSUPPORTED
}
