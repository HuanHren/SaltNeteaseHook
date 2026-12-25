package local.salt.netease.metadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Native Salt 13.1 cached-lyrics package. Plain LRC only; never invent word timings. */
public final class HostLyricZip {
    public static final int MAX_BYTES = 192 * 1024;

    private HostLyricZip() {}

    public static byte[] build(long songId, String entryId, String original,
                               String translation, String romanized) throws IOException, LyricParseException {
        if (!usable(songId, entryId, original)) return null;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            write(zip, "track.lrc", original);
            if (usableOptional(songId, entryId, translation)) write(zip, "track_trans.lrc", translation);
            if (usableOptional(songId, entryId, romanized)) write(zip, "track_pron.lrc", romanized);
        }
        byte[] result = bytes.toByteArray();
        return result.length <= MAX_BYTES ? result : null;
    }

    private static boolean usable(long songId, String entryId, String raw) throws LyricParseException {
        if (raw == null || raw.length() > MAX_BYTES || raw.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES / 3) return false;
        return !LyricParser.parseLrc(songId, entryId, 0L, raw).getLines().isEmpty();
    }

    private static boolean usableOptional(long songId, String entryId, String raw) {
        try {
            return usable(songId, entryId, raw);
        } catch (LyricParseException malformedOptionalTrack) {
            // A bad optional translation or romanization must not suppress valid original lyrics.
            return false;
        }
    }

    private static void write(ZipOutputStream zip, String name, String raw) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(raw.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
