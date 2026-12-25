package local.salt.netease.audio;

import java.io.File;
import java.io.IOException;
import java.util.regex.Pattern;

/** Pure filesystem policy: only the named child in app-provided cache roots may be managed. */
public final class ManagedCacheDirectory {
    public enum Location { INTERNAL, APP_EXTERNAL }
    private static final String OWN_DIRECTORY = "authorized_audio";
    private static final Pattern MANAGED_NAME = Pattern.compile("[0-9a-f]{64}\\.(audio|meta|part|tmp)");

    public static final class Selection {
        public final Location location;
        public final File directory;
        public final boolean fallback;
        Selection(Location location, File directory, boolean fallback) {
            this.location = location;
            this.directory = directory;
            this.fallback = fallback;
        }
    }

    static Selection resolve(File internal, File external, Location selected) throws IOException {
        if (selected == Location.APP_EXTERNAL) {
            try {
                return new Selection(Location.APP_EXTERNAL, checkedDirectory(external, true), false);
            } catch (IOException | SecurityException unavailable) {
                return new Selection(Location.INTERNAL, checkedDirectory(internal, true), true);
            }
        }
        return new Selection(Location.INTERNAL, checkedDirectory(internal, true), false);
    }

    /** The roots are supplied by Android, never a user-controlled arbitrary path. */
    static File checkedDirectory(File root, boolean prepare) throws IOException {
        if (root == null) throw new CacheManagementException("应用缓存目录不可用");
        File base = root.getCanonicalFile();
        File child = new File(base, OWN_DIRECTORY);
        if (!child.getCanonicalFile().equals(child)) {
            throw new CacheManagementException("缓存目录不是应用专属子目录");
        }
        if (prepare) {
            if (!child.isDirectory() && !child.mkdirs() && !child.isDirectory()) {
                throw new CacheManagementException("无法创建应用缓存目录");
            }
            File probe = File.createTempFile("salt-cache-probe-", ".tmp", child);
            if (!probe.delete()) throw new CacheManagementException("无法验证缓存目录写权限");
        } else if (child.exists() && !child.isDirectory()) {
            throw new CacheManagementException("缓存路径不是目录");
        }
        return child;
    }

    static boolean isManagedRegularFile(File child) {
        try {
            return MANAGED_NAME.matcher(child.getName()).matches() && child.isFile()
                    && child.getCanonicalFile().equals(child.getAbsoluteFile());
        } catch (IOException | SecurityException ignored) {
            return false;
        }
    }

    static long managedBytes(File directory) throws IOException {
        long bytes = 0L;
        for (File file : managedFiles(directory)) bytes = add(bytes, file.length());
        return bytes;
    }

    static long clearManaged(File directory) throws IOException {
        long bytes = 0L;
        boolean failure = false;
        for (File file : managedFiles(directory)) {
            if (!isManagedRegularFile(file)) continue;
            long length = file.length();
            if (file.delete()) bytes = add(bytes, length);
            else failure = true;
        }
        if (failure) throw new CacheManagementException("部分缓存未能删除，请刷新容量后重试");
        return bytes;
    }

    private static File[] managedFiles(File directory) throws IOException {
        if (!directory.exists()) return new File[0];
        if (!directory.isDirectory() || !directory.getCanonicalFile().equals(directory.getAbsoluteFile())) {
            throw new CacheManagementException("缓存目录无法安全访问");
        }
        File[] files = directory.listFiles(ManagedCacheDirectory::isManagedRegularFile);
        if (files == null) throw new CacheManagementException("无法读取缓存目录");
        return files;
    }

    static long add(long first, long second) {
        return second > Long.MAX_VALUE - first ? Long.MAX_VALUE : first + second;
    }
}
