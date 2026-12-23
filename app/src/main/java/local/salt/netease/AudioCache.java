package local.salt.netease;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import local.salt.netease.model.Song;

/** Synchronous, size-bounded audio cache. Network calls must run on a worker thread. */
public final class AudioCache {
    private static final long MIN_FILE_BYTES = 64L * 1024L;
    private static final long MAX_FILE_BYTES = 256L * 1024L * 1024L;
    private static final long MAX_TOTAL_BYTES = 512L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int BUFFER_BYTES = 32 * 1024;
    private static final int HEADER_BYTES = 64;

    private static AudioCache instance;

    private final File cacheDir;

    public static synchronized AudioCache get(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("Context is required");
        }
        if (instance == null) {
            Context applicationContext = context.getApplicationContext();
            Context hostContext = applicationContext != null ? applicationContext : context;
            File root = hostContext.getCacheDir();
            if (root == null) {
                throw new IllegalStateException("Cache directory is unavailable");
            }
            instance = new AudioCache(new File(root, "netease_audio"));
        }
        return instance;
    }

    private AudioCache(File cacheDir) {
        this.cacheDir = cacheDir;
    }

    File obtain(Song song, String url, Map<String, String> headers, Progress progress)
            throws IOException {
        return obtain(song, url, "exhigh", "mp3", headers, progress);
    }

    File obtain(Song song, String url, String requestedLevel, String format,
                Map<String, String> headers, Progress progress) throws IOException {
        File cached = findCached(song, requestedLevel, format);
        if (cached != null) {
            return cached;
        }
        return download(song, url, requestedLevel, format, headers, progress);
    }

    File findCached(Song song) {
        return findCached(song, "exhigh", "mp3");
    }

    File findCached(Song song, String requestedLevel, String format) {
        if (song == null || song.getId() <= 0L) {
            return null;
        }
        File target = targetFor(song, requestedLevel, format);
        if (isValidAudio(target)) {
            return target;
        }
        if ("exhigh".equals(requestedLevel) && "mp3".equals(format)) {
            File legacy = new File(cacheDir, song.getId() + ".mp3");
            return isValidAudio(legacy) ? legacy : null;
        }
        return null;
    }

    public synchronized long clear() {
        long released = 0L;
        File[] files = cacheDir.listFiles();
        if (files == null) {
            return released;
        }
        for (File file : files) {
            if (!file.isFile()) {
                continue;
            }
            long length = file.length();
            if (file.delete()) {
                released = saturatedAdd(released, length);
            }
        }
        return released;
    }

    synchronized long totalBytes() {
        long total = 0L;
        File[] files = cacheDir.listFiles();
        if (files == null) {
            return total;
        }
        for (File file : files) {
            if (file.isFile()) {
                total = saturatedAdd(total, file.length());
            }
        }
        return total;
    }

    private synchronized File download(Song song, String url, String requestedLevel, String format,
                                       Map<String, String> headers, Progress progress)
            throws IOException {
        File existing = findCached(song, requestedLevel, format);
        if (existing != null) {
            return existing;
        }
        File target = targetFor(song, requestedLevel, format);

        URL source = parseHttpUrl(url);
        ensureCacheDirectory();
        File part = new File(cacheDir, target.getName() + ".part");
        if (part.exists() && !part.delete()) {
            throw new IOException("Unable to remove stale partial audio file");
        }

        HttpURLConnection connection = null;
        boolean replaced = false;
        try {
            connection = (HttpURLConnection) source.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestMethod("GET");
            if (headers != null) {
                for (Map.Entry<String, String> header : headers.entrySet()) {
                    if (header.getKey() != null && header.getValue() != null) {
                        connection.setRequestProperty(header.getKey(), header.getValue());
                    }
                }
            }

            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                throw new IOException("Audio server returned HTTP " + responseCode);
            }
            long declaredBytes = connection.getContentLengthLong();
            if (declaredBytes > MAX_FILE_BYTES) {
                throw new IOException("Audio file exceeds the 256 MiB limit");
            }
            long progressTotal = declaredBytes >= 0L ? declaredBytes : -1L;
            long downloaded = 0L;

            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 OutputStream output = new BufferedOutputStream(new FileOutputStream(part, false))) {
                if (progress != null) {
                    progress.onProgress(0L, progressTotal);
                }
                byte[] buffer = new byte[BUFFER_BYTES];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > MAX_FILE_BYTES - downloaded) {
                        throw new IOException("Audio file exceeds the 256 MiB limit");
                    }
                    output.write(buffer, 0, count);
                    downloaded += count;
                    if (progress != null) {
                        progress.onProgress(downloaded, progressTotal);
                    }
                }
                output.flush();
            }

            if (declaredBytes >= 0L && downloaded != declaredBytes) {
                throw new IOException("Audio download is incomplete");
            }
            if (!isValidAudio(part)) {
                throw new IOException("Downloaded audio failed basic validation");
            }
            if (isValidAudio(target)) {
                return target;
            }
            if (target.exists() && !target.delete()) {
                throw new IOException("Unable to replace invalid cached audio");
            }
            if (!part.renameTo(target)) {
                throw new IOException("Unable to move completed audio into cache");
            }
            replaced = true;
            if (!target.setLastModified(System.currentTimeMillis())) {
                throw new IOException("Unable to update cached audio timestamp");
            }
            trimExcess(target);
            return target;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
            if (!replaced && part.exists()) {
                part.delete();
            }
        }
    }

    private File targetFor(Song song, String requestedLevel, String format) {
        if (song == null) {
            throw new IllegalArgumentException("Song is required");
        }
        if (song.getId() <= 0L) {
            throw new IllegalArgumentException("Song id must be positive");
        }
        String level = safeToken(requestedLevel, "exhigh");
        String extension = safeToken(format, "mp3");
        return new File(cacheDir, song.getId() + "-" + level + "." + extension);
    }

    private static String safeToken(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9]{1,12}")) {
            return fallback;
        }
        return normalized;
    }

    private void ensureCacheDirectory() throws IOException {
        if (cacheDir.isDirectory()) {
            return;
        }
        if (!cacheDir.mkdirs() && !cacheDir.isDirectory()) {
            throw new IOException("Unable to create audio cache directory");
        }
    }

    private void trimExcess(File completedFile) {
        File[] children = cacheDir.listFiles();
        if (children == null) {
            return;
        }
        List<File> files = new ArrayList<>();
        long total = 0L;
        for (File file : children) {
            if (file.isFile()) {
                files.add(file);
                total = saturatedAdd(total, file.length());
            }
        }
        if (total < MAX_TOTAL_BYTES) {
            return;
        }
        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                int byTime = Long.compare(left.lastModified(), right.lastModified());
                return byTime != 0 ? byTime : left.getName().compareTo(right.getName());
            }
        });
        for (File file : files) {
            if (total < MAX_TOTAL_BYTES) {
                break;
            }
            if (file.equals(completedFile)) {
                continue;
            }
            long length = file.length();
            if (file.delete()) {
                total -= length;
            }
        }
    }

    private static URL parseHttpUrl(String value) throws IOException {
        if (value == null) {
            throw new IOException("Audio URL is required");
        }
        final URL url;
        try {
            url = new URL(value);
        } catch (MalformedURLException e) {
            throw new IOException("Invalid audio URL");
        }
        String protocol = url.getProtocol();
        if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
            throw new IOException("Only HTTP and HTTPS audio URLs are supported");
        }
        return url;
    }

    private static boolean isValidAudio(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        long length = file.length();
        if (length < MIN_FILE_BYTES || length > MAX_FILE_BYTES) {
            return false;
        }

        byte[] header = new byte[HEADER_BYTES];
        int count = 0;
        try (InputStream input = new FileInputStream(file)) {
            while (count < header.length) {
                int read = input.read(header, count, header.length - count);
                if (read < 0) {
                    break;
                }
                count += read;
            }
        } catch (IOException | SecurityException e) {
            return false;
        }

        int start = 0;
        if (count >= 3 && (header[0] & 0xff) == 0xef
                && (header[1] & 0xff) == 0xbb && (header[2] & 0xff) == 0xbf) {
            start = 3;
        }
        while (start < count && isAsciiWhitespace(header[start])) {
            start++;
        }
        if (start == count) {
            return true;
        }
        int first = header[start] & 0xff;
        if (first == '{' || first == '[') {
            return false;
        }
        String prefix = new String(header, start, Math.min(count - start, 24),
                StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        return !prefix.startsWith("<html")
                && !prefix.startsWith("<!doctype html")
                && !prefix.startsWith("<head")
                && !prefix.startsWith("<body");
    }

    private static boolean isAsciiWhitespace(byte value) {
        int unsigned = value & 0xff;
        return unsigned == ' ' || unsigned == '\t' || unsigned == '\r'
                || unsigned == '\n' || unsigned == '\f';
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    interface Progress {
        void onProgress(long downloadedBytes, long totalBytes);
    }
}
