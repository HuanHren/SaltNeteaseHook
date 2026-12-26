package local.salt.netease.diagnostics;

import android.app.ActivityManager;

/** Best-effort instantaneous Android process importance, not evidence of freeze or network access. */
public final class ProcessImportance {
    private ProcessImportance() {}

    public static int current() {
        try {
            ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
            ActivityManager.getMyMemoryState(info);
            int importance = info.importance;
            return importance > 0 && importance <= 999 ? importance : -1;
        } catch (RuntimeException | LinkageError unavailable) {
            return -1;
        }
    }
}
