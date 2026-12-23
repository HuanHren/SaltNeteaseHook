package local.salt.netease.metadata;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded complete-file cache with account isolation and atomic writes. */
public final class ArtworkCache {
    private static final int MAX_IMAGE_BYTES = 16 * 1024 * 1024;
    private final File directory;
    private final int maxEntries;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    public ArtworkCache(File directory, int maxEntries) {
        if (directory == null || maxEntries <= 0) {
            throw new IllegalArgumentException("Invalid artwork cache configuration");
        }
        this.directory = directory;
        this.maxEntries = maxEntries;
    }

    public synchronized ArtworkResource get(ArtworkIdentity identity, String currentEntryId) {
        if (!identity.getEntryId().equals(currentEntryId)) {
            return null;
        }
        Entry entry = entries.get(identity.fileKey());
        if (entry == null || !entry.identity.equals(identity)) {
            return null;
        }
        try {
            byte[] bytes = read(entry.file);
            if (bytes.length != entry.length || !entry.sha256.equals(sha256(bytes))) {
                entry.file.delete();
                entries.remove(identity.fileKey());
                return null;
            }
            return new ArtworkResource(identity, bytes, entry.sha256);
        } catch (IOException error) {
            entries.remove(identity.fileKey());
            return null;
        }
    }

    public synchronized void put(ArtworkIdentity identity, byte[] bytes) throws IOException {
        if (identity == null || bytes == null || bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
            throw new IOException("Invalid artwork bytes");
        }
        directory.mkdirs();
        File target = new File(directory, Integer.toHexString(identity.fileKey().hashCode()) + ".img");
        File temporary = new File(directory, target.getName() + ".part");
        String hash = sha256(bytes);
        write(temporary, bytes);
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("Unable to commit artwork");
        }
        entries.put(identity.fileKey(), new Entry(identity, target, bytes.length, hash));
        trim();
    }

    public synchronized void invalidateAccount(String accountId) {
        Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Entry> next = iterator.next();
            if (next.getKey().startsWith(accountId + "|")) {
                next.getValue().file.delete();
                iterator.remove();
            }
        }
    }

    public synchronized long clear() {
        long released = 0L;
        for (Entry entry : entries.values()) {
            released += entry.file.length();
            entry.file.delete();
        }
        entries.clear();
        return released;
    }

    public synchronized int size() {
        return entries.size();
    }

    private void trim() {
        while (entries.size() > maxEntries) {
            String oldestKey = entries.keySet().iterator().next();
            entries.remove(oldestKey).file.delete();
        }
    }

    private static byte[] read(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) >= 0) {
                total += count;
                if (total > MAX_IMAGE_BYTES) {
                    throw new IOException("Artwork exceeds the cache limit");
                }
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static void write(File file, byte[] bytes) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(bytes);
            output.getFD().sync();
        }
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            StringBuilder result = new StringBuilder(64);
            for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (Exception error) {
            throw new IOException("Unable to hash artwork", error);
        }
    }

    private static final class Entry {
        final ArtworkIdentity identity;
        final File file;
        final int length;
        final String sha256;

        Entry(ArtworkIdentity identity, File file, int length, String sha256) {
            this.identity = identity;
            this.file = file;
            this.length = length;
            this.sha256 = sha256;
        }
    }
}
