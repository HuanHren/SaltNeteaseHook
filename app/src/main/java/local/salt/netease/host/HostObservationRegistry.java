package local.salt.netease.host;

import local.salt.netease.playback.HostCapabilities;

/** Process-local observation switches reported by the entry-point hook installers. */
public final class HostObservationRegistry {
    private static boolean versionSupported;
    private static SaltHostContract contract;
    private static boolean queueObservation;
    private static boolean playbackObservation;
    private static boolean serviceObservation;
    private static boolean serviceReady;

    private HostObservationRegistry() {
    }

    /** Resets all switches for a newly verified module/host process. */
    public static synchronized void beginHostInitialization(boolean supported) {
        beginHostInitialization(supported ? SaltHostContract.forVersion(2026122201L) : null);
    }

    public static synchronized void beginHostInitialization(SaltHostContract selected) {
        contract = selected;
        versionSupported = selected != null;
        queueObservation = false;
        playbackObservation = false;
        serviceObservation = false;
        serviceReady = false;
    }

    static synchronized SaltHostContract getContract() {
        return contract;
    }

    public static synchronized void setQueueObservation(boolean available) {
        queueObservation = available;
    }

    public static synchronized void setPlaybackObservation(boolean available) {
        playbackObservation = available;
    }

    public static synchronized void setServiceObservation(boolean available) {
        serviceObservation = available;
    }

    public static synchronized boolean hasServiceObservation() {
        return serviceObservation;
    }

    public static synchronized void setServiceReady(boolean ready) {
        serviceReady = ready;
    }

    static synchronized boolean isServiceReady() {
        return serviceReady;
    }

    static synchronized boolean isVersionSupported() {
        return versionSupported;
    }

    static synchronized HostCapabilities capabilities(boolean contractReady) {
        boolean submission = versionSupported && contractReady;
        return new HostCapabilities(submission, submission,
                submission && queueObservation, submission && playbackObservation);
    }
}
