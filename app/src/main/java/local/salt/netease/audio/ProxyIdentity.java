package local.salt.netease.audio;

import android.os.ParcelFileDescriptor;
import android.system.Os;

/** AppFuse mount + callback inode. Never retain a descriptor or export a raw path. */
public final class ProxyIdentity {
    private ProxyIdentity() {}

    public static String of(ParcelFileDescriptor file) {
        try {
            return parse(Os.readlink("/proc/self/fd/" + file.getFd()));
        } catch (Exception unavailable) { return null; }
    }

    static String parse(String path) {
        if (path == null || !path.matches("/mnt/appfuse/[0-9]{1,10}_[0-9]{1,10}/[0-9]{1,10}")) return null;
        return path.substring("/mnt/appfuse/".length());
    }
}
