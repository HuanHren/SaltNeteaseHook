package local.salt.netease.audio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Durable, account/version-separated complete-file cache with full SHA-256 revalidation. */
public final class AudioBlobStore {
    public static final long DEFAULT_MAX_FILE_BYTES = 256L * 1024L * 1024L;
    public static final long DEFAULT_MAX_TOTAL_BYTES = 512L * 1024L * 1024L;
    private static final String MAGIC = "salt-audio-cache-v1";

    public static final class CacheEntry {
        private final AudioCacheKey key;
        private final File file;
        private final long length;
        private final String sha256;
        private long lastAccessMs;
        private long validatedLength = -1L;
        private long validatedLastModified = -1L;

        private CacheEntry(AudioCacheKey key, File file, long length, String sha256,
                           long lastAccessMs) {
            this.key = key;
            this.file = file;
            this.length = length;
            this.sha256 = sha256;
            this.lastAccessMs = lastAccessMs;
        }

        public AudioCacheKey getKey() {
            return key;
        }

        public File getFile() {
            return file;
        }

        public long getLength() {
            return length;
        }

        public String getSha256() {
            return sha256;
        }

        public long getLastAccessMs() {
            return lastAccessMs;
        }
    }

    private final File directory;
    private final long maxFileBytes;
    private final long maxTotalBytes;
    private final int maxEntries;
    private final LinkedHashMap<AudioCacheKey, CacheEntry> entries =
            new LinkedHashMap<>(16, 0.75f, true);
    private final Map<String, CommitLock> commitLocks = new java.util.HashMap<>();
    private long totalBytes;

    public AudioBlobStore(File directory) throws IOException {
        this(directory, DEFAULT_MAX_FILE_BYTES, DEFAULT_MAX_TOTAL_BYTES, 128);
    }

    public AudioBlobStore(File directory, long maxFileBytes, long maxTotalBytes, int maxEntries)
            throws IOException {
        if (directory == null || maxFileBytes <= 0L || maxTotalBytes < maxFileBytes
                || maxEntries <= 0) {
            throw new IllegalArgumentException("Invalid audio cache limits");
        }
        this.directory = directory.getCanonicalFile();
        this.maxFileBytes = maxFileBytes;
        this.maxTotalBytes = maxTotalBytes;
        this.maxEntries = maxEntries;
        restoreMetadata();
    }

    public synchronized CacheEntry findValid(AudioCacheKey key) {
        CacheEntry entry = entries.get(key);
        if (entry == null) {
            return null;
        }
        try {
            long currentLength = entry.file.length();
            long currentModified = entry.file.lastModified();
            if (entry.validatedLength != currentLength
                    || entry.validatedLastModified != currentModified) {
                validateComplete(entry);
                entry.validatedLength = currentLength;
                entry.validatedLastModified = currentModified;
            }
            entry.lastAccessMs = System.currentTimeMillis();
            writeManifestQuietly(entry);
            return entry;
        } catch (IOException | RuntimeException invalid) {
            removeEntry(key, entry, true);
            return null;
        }
    }

    CacheEntry put(AudioCacheKey key, InputStream input, long declaredBodyLength,
                   long requiredResourceLength, CancellationToken token) throws IOException {
        CommitLock commitLock;
        synchronized (commitLocks) {
            commitLock = commitLocks.get(key.fileToken());
            if (commitLock == null) {
                commitLock = new CommitLock();
                commitLocks.put(key.fileToken(), commitLock);
            }
            commitLock.references++;
        }
        try {
            synchronized (commitLock) {
                CacheEntry existing = findValid(key);
                if (existing != null && (requiredResourceLength < 0L
                        || existing.length == requiredResourceLength)) {
                    return existing;
                }
                if (existing != null) {
                    removeEntry(key, existing, true);
                }
                return download(key, input, declaredBodyLength, requiredResourceLength, token);
            }
        } finally {
            synchronized (commitLocks) {
                commitLock.references--;
                if (commitLock.references == 0
                        && commitLocks.get(key.fileToken()) == commitLock) {
                    commitLocks.remove(key.fileToken());
                }
            }
        }
    }

    private CacheEntry download(AudioCacheKey key, InputStream input, long declaredBodyLength,
                                long requiredResourceLength, CancellationToken token)
            throws IOException {
        if (declaredBodyLength > maxFileBytes || requiredResourceLength > maxFileBytes) {
            throw new IOException("Audio exceeds the configured cache limit");
        }
        if (requiredResourceLength >= 0L && declaredBodyLength >= 0L
                && requiredResourceLength != declaredBodyLength) {
            throw new IOException("Complete response length does not match the resource length");
        }
        ensureDirectory();
        String tokenName = key.fileToken();
        File part = new File(directory, tokenName + ".part");
        File target = new File(directory, tokenName + ".audio");
        File manifest = new File(directory, tokenName + ".meta");
        if (part.exists() && !part.delete()) {
            throw new IOException("Cannot remove stale partial audio");
        }
        boolean committed = false;
        try {
            MessageDigest digest = newDigest();
            long count = 0L;
            try (OutputStream output = new FileOutputStream(part, false)) {
                byte[] buffer = new byte[32 * 1024];
                while (true) {
                    token.throwIfCancelled();
                    int read = input.read(buffer);
                    if (read < 0) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    if (read > maxFileBytes - count) {
                        throw new IOException("Audio exceeds the configured cache limit");
                    }
                    output.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    count += read;
                    if (declaredBodyLength >= 0L && count > declaredBodyLength) {
                        throw new IOException("Audio body is longer than Content-Length");
                    }
                }
                ((FileOutputStream) output).getFD().sync();
            }
            if (count == 0L) {
                throw new IOException("Empty audio response");
            }
            if (declaredBodyLength >= 0L && count != declaredBodyLength) {
                throw new IOException("Truncated audio body: expected " + declaredBodyLength
                        + " but received " + count);
            }
            if (requiredResourceLength >= 0L && count != requiredResourceLength) {
                throw new IOException("Downloaded length differs from the source version");
            }
            String sha256 = hex(digest.digest());
            long now = System.currentTimeMillis();
            CacheEntry entry = new CacheEntry(key, target, count, sha256, now);
            if (target.exists() && !target.delete()) {
                throw new IOException("Cannot replace invalid cached audio");
            }
            if (!part.renameTo(target)) {
                throw new IOException("Cannot commit completed audio");
            }
            committed = true;
            try {
                writeManifest(entry);
            } catch (IOException error) {
                target.delete();
                throw error;
            }
            synchronized (this) {
                CacheEntry previous = entries.remove(key);
                if (previous != null && !previous.file.equals(target)) {
                    delete(previous.file, manifestFor(previous.key));
                }
                entries.put(key, entry);
                totalBytes += count;
                trimLocked(key);
            }
            return entry;
        } finally {
            if (part.exists()) {
                part.delete();
            }
            if (!committed && target.exists()) {
                CacheEntry known = entries.get(key);
                if (known == null || !known.file.equals(target)) {
                    target.delete();
                }
            }
        }
    }

    public long clear() throws IOException {
        synchronized (commitLocks) {
            if (!commitLocks.isEmpty()) {
                throw new CacheManagementException("缓存下载写入中，请稍后重试");
            }
            synchronized (this) {
                try {
                    return ManagedCacheDirectory.clearManaged(directory);
                } finally {
                    // A partial filesystem failure must not fabricate zero usage or lose
                    // surviving entries. The visible byte snapshot scans the actual files.
                    Iterator<Map.Entry<AudioCacheKey, CacheEntry>> iterator = entries.entrySet().iterator();
                    totalBytes = 0L;
                    while (iterator.hasNext()) {
                        CacheEntry entry = iterator.next().getValue();
                        if (!entry.file.isFile() || !manifestFor(entry.key).isFile()) iterator.remove();
                        else totalBytes = ManagedCacheDirectory.add(totalBytes, entry.length);
                    }
                }
            }
        }
    }

    public synchronized void removeAccount(String accountId) {
        List<AudioCacheKey> copy = new ArrayList<>(entries.keySet());
        for (AudioCacheKey key : copy) {
            if (key.getAccountId().equals(accountId)) {
                CacheEntry entry = entries.get(key);
                removeEntry(key, entry, true);
            }
        }
    }

    public synchronized long getTotalBytes() {
        return totalBytes;
    }

    public synchronized int size() {
        return entries.size();
    }

    private void restoreMetadata() throws IOException {
        ensureDirectory();
        File[] manifests = directory.listFiles(file -> file.getName().endsWith(".meta")
                && ManagedCacheDirectory.isManagedRegularFile(file));
        if (manifests == null) {
            return;
        }
        for (File file : manifests) {
            try {
                CacheEntry entry = readManifest(file);
                CacheEntry previous = entries.get(entry.key);
                if (previous == null || previous.lastAccessMs <= entry.lastAccessMs) {
                    if (previous != null) {
                        totalBytes -= previous.length;
                    }
                    entries.put(entry.key, entry);
                    totalBytes += entry.length;
                }
            } catch (IOException | RuntimeException ignored) {
                file.delete();
            }
        }
        trimLocked(null);
    }

    private void validateComplete(CacheEntry entry) throws IOException {
        File expected = new File(directory, entry.key.fileToken() + ".audio");
        if (!entry.file.equals(expected) || !ManagedCacheDirectory.isManagedRegularFile(entry.file)) {
            throw new IOException("Cached audio is missing");
        }
        if (entry.length <= 0L || entry.length > maxFileBytes
                || entry.file.length() != entry.length) {
            throw new IOException("Cached audio length mismatch");
        }
        MessageDigest digest = newDigest();
        try (InputStream input = new FileInputStream(entry.file)) {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        String actual = hex(digest.digest());
        if (!MessageDigest.isEqual(actual.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                entry.sha256.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
            throw new IOException("Cached audio SHA-256 mismatch");
        }
    }

    private synchronized void trimLocked(AudioCacheKey protectedKey) {
        while (totalBytes > maxTotalBytes || entries.size() > maxEntries) {
            Iterator<Map.Entry<AudioCacheKey, CacheEntry>> iterator = entries.entrySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            Map.Entry<AudioCacheKey, CacheEntry> eldest = iterator.next();
            if (eldest.getKey().equals(protectedKey) && entries.size() == 1) {
                break;
            }
            if (eldest.getKey().equals(protectedKey)) {
                CacheEntry protectedEntry = eldest.getValue();
                iterator.remove();
                entries.put(protectedKey, protectedEntry);
                continue;
            }
            iterator.remove();
            removeEntry(eldest.getKey(), eldest.getValue(), true);
        }
    }

    private void removeEntry(AudioCacheKey key, CacheEntry entry, boolean deleteFiles) {
        entries.remove(key);
        if (entry != null) {
            totalBytes = Math.max(0L, totalBytes - entry.length);
            if (deleteFiles) {
                delete(entry.file, manifestFor(key));
            }
        }
    }

    private void writeManifest(CacheEntry entry) throws IOException {
        Properties values = new Properties();
        values.setProperty("magic", MAGIC);
        AudioCacheKey key = entry.key;
        values.setProperty("account", key.getAccountId());
        values.setProperty("song", Long.toString(key.getSongId()));
        values.setProperty("requested", key.getRequestedLevel().apiValue());
        values.setProperty("actual", key.getActualLevel());
        values.setProperty("format", key.getFormat());
        values.setProperty("version", Long.toString(key.getVersion()));
        values.setProperty("trial", Boolean.toString(key.isTrial()));
        values.setProperty("trialStart", Long.toString(key.getTrialStartMs()));
        values.setProperty("trialEnd", Long.toString(key.getTrialEndMs()));
        values.setProperty("length", Long.toString(entry.length));
        values.setProperty("sha256", entry.sha256);
        values.setProperty("lastAccess", Long.toString(entry.lastAccessMs));
        File target = manifestFor(key);
        File temporary = new File(directory, key.fileToken() + ".tmp");
        if ((temporary.exists() || !temporary.getCanonicalFile().equals(temporary.getAbsoluteFile()))
                && !temporary.delete()) throw new IOException("Cannot replace temporary cache manifest");
        try (FileOutputStream output = new FileOutputStream(temporary, false)) {
            values.store(output, null);
            output.getFD().sync();
        }
        if (target.exists() && !target.delete()) {
            temporary.delete();
            throw new IOException("Cannot replace audio metadata");
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new IOException("Cannot commit audio metadata");
        }
    }

    private void writeManifestQuietly(CacheEntry entry) {
        try {
            writeManifest(entry);
        } catch (IOException ignored) {
            // Full bytes are still validated; an old access timestamp only affects future LRU order.
        }
    }

    private CacheEntry readManifest(File manifest) throws IOException {
        Properties values = new Properties();
        try (InputStream input = new FileInputStream(manifest)) {
            values.load(input);
        }
        if (!MAGIC.equals(values.getProperty("magic"))) {
            throw new IOException("Unknown audio metadata format");
        }
        AudioSourceInfo info = new AudioSourceInfo(
                AudioSourceInfo.Level.fromApiValue(required(values, "requested")),
                required(values, "actual"), required(values, "format"), 0L,
                Boolean.parseBoolean(required(values, "trial")),
                parse(values, "trialStart"), parse(values, "trialEnd"), 0,
                parse(values, "version"));
        AudioCacheKey key = new AudioCacheKey(required(values, "account"),
                parse(values, "song"), info);
        if (!manifest.equals(manifestFor(key))) {
            throw new IOException("Audio metadata filename does not match its identity");
        }
        String sha = required(values, "sha256");
        if (!sha.matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid audio checksum");
        }
        return new CacheEntry(key, new File(directory, key.fileToken() + ".audio"),
                parse(values, "length"), sha, parse(values, "lastAccess"));
    }

    private static String required(Properties values, String name) throws IOException {
        String value = values.getProperty(name);
        if (value == null || value.isEmpty()) {
            throw new IOException("Missing audio metadata: " + name);
        }
        return value;
    }

    private static long parse(Properties values, String name) throws IOException {
        try {
            long parsed = Long.parseLong(required(values, name));
            if (parsed < 0L) {
                throw new IOException("Negative audio metadata: " + name);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid numeric audio metadata: " + name, e);
        }
    }

    private File manifestFor(AudioCacheKey key) {
        return new File(directory, key.fileToken() + ".meta");
    }

    private void ensureDirectory() throws IOException {
        if (!directory.getCanonicalFile().equals(directory.getAbsoluteFile())) {
            throw new IOException("Audio cache directory is not safe");
        }
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Cannot create audio cache directory");
        }
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte item : bytes) {
            result.append(Character.forDigit((item >>> 4) & 0xf, 16));
            result.append(Character.forDigit(item & 0xf, 16));
        }
        return result.toString();
    }

    private static void delete(File... files) {
        for (File file : files) {
            if (file != null && file.exists()) {
                file.delete();
            }
        }
    }

    private static final class CommitLock {
        private int references;
    }
}
