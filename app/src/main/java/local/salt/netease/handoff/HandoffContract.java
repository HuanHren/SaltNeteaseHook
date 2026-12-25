package local.salt.netease.handoff;

public final class HandoffContract {
    public static final String MODULE_PACKAGE = "local.salt.netease";
    public static final String HOST_PACKAGE = "com.salt.music";
    public static final String MANIFEST_AUTHORITY = "local.salt.netease.handoff";
    public static final int CAP_QUEUE = 1;
    public static final int CAP_START_INDEX = 1 << 1;
    public static final int CAP_QUEUE_OBSERVER = 1 << 2;
    public static final int CAP_PLAYBACK_OBSERVER = 1 << 3;
    public static final String HOST_NOT_CONNECTED = "Host adapter is not connected";

    private HandoffContract() {
    }
}
