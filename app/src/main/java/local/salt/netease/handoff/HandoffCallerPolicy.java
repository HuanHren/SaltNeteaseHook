package local.salt.netease.handoff;

import android.content.Context;
import android.os.Binder;

/** Shared UID gate for exported, read-only handoff providers. */
public final class HandoffCallerPolicy {
    private HandoffCallerPolicy() {
    }

    public static void requireHostOrModule(Context context) {
        if (context == null) {
            throw new SecurityException("Provider context is unavailable");
        }
        String[] packages = context.getPackageManager().getPackagesForUid(Binder.getCallingUid());
        if (packages != null) {
            for (String candidate : packages) {
                if (context.getPackageName().equals(candidate)
                        || HandoffContract.HOST_PACKAGE.equals(candidate)) {
                    return;
                }
            }
        }
        throw new SecurityException("Unauthorized handoff provider caller");
    }
}
