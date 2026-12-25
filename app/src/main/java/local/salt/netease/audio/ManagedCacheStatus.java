package local.salt.netease.audio;

/** Snapshot of actual cache storage, never a fabricated relocation. */
public final class ManagedCacheStatus {
    public final ManagedCacheDirectory.Location selectedLocation;
    public final ManagedCacheDirectory.Location activeLocation;
    public final String activePath;
    public final String internalPath;
    public final String externalPath;
    public final long currentBytes;
    public final long otherBytes;
    /** System cache accounting on the application cache volume; -1 when unavailable. */
    public final long systemCacheBytes;
    public final boolean busy;
    public final String notice;

    public ManagedCacheStatus(ManagedCacheDirectory.Location selectedLocation,
                       ManagedCacheDirectory.Location activeLocation,
                       String activePath, String internalPath, String externalPath,
                       long currentBytes, long otherBytes, boolean busy, String notice) {
        this(selectedLocation, activeLocation, activePath, internalPath, externalPath,
                currentBytes, otherBytes, busy, notice, -1L);
    }

    public ManagedCacheStatus(ManagedCacheDirectory.Location selectedLocation,
                       ManagedCacheDirectory.Location activeLocation,
                       String activePath, String internalPath, String externalPath,
                       long currentBytes, long otherBytes, boolean busy, String notice,
                       long systemCacheBytes) {
        this.selectedLocation = selectedLocation;
        this.activeLocation = activeLocation;
        this.activePath = activePath;
        this.internalPath = internalPath;
        this.externalPath = externalPath;
        this.currentBytes = currentBytes;
        this.otherBytes = otherBytes;
        this.systemCacheBytes = systemCacheBytes;
        this.busy = busy;
        this.notice = notice;
    }
}
