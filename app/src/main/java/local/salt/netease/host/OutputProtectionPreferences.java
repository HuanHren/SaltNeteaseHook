package local.salt.netease.host;

import android.content.Context;

/** Explicit module-private opt-in. No permission, keepalive or automatic resume. */
public final class OutputProtectionPreferences {
    public static final String READ_METHOD = "readOutputStallExperiment";
    public static final String REQUESTED_KEY = "requested";
    private static final String FILE = "output_stall_experiment";

    private OutputProtectionPreferences() {}

    public static boolean requested(Context context) {
        return context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getBoolean(REQUESTED_KEY, false);
    }

    public static boolean setRequested(Context context, boolean requested) {
        return context != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putBoolean(REQUESTED_KEY, requested).commit();
    }
}
