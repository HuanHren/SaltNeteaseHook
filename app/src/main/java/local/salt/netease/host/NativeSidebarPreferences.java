package local.salt.netease.host;

import android.content.Context;

/** Module-private, opt-in experiment; the host can only read via the UID-gated provider. */
public final class NativeSidebarPreferences {
    public static final String READ_METHOD = "readNativeSidebarExperiment";
    public static final String REQUESTED_KEY = "requested";
    private static final String FILE = "native_sidebar_experiment";

    private NativeSidebarPreferences() {}

    public static boolean requested(Context context) {
        return context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getBoolean(REQUESTED_KEY, false);
    }

    public static boolean setRequested(Context context, boolean requested) {
        return context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putBoolean(REQUESTED_KEY, requested).commit();
    }
}
