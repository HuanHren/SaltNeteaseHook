package local.salt.netease.metadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Native Salt 13.1 cached-lyrics package. Plain LRC only; never invent word timings. */
public final class HostLyricZip {
    public static final int MAX_BYTES = 192 * 1024;

    private HostLyricZip() {}

    public static byte[] build(long songId, String entryId, String original,
                               String translation, String romanized) throws IOException, LyricParseException {
        original = usableTrack(songId, entryId, original);
        if (original == null) return null;
        translation = usableTrack(songId, entryId, translation);
        romanized = usableTrack(songId, entryId, romanized);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            write(zip, "track.lrc", original);
            if (translation != null) write(zip, "track_trans.lrc", translation);
            if (romanized != null) write(zip, "track_pron.lrc", romanized);
        }
        byte[] result = bytes.toByteArray();
        return result.length <= MAX_BYTES ? result : null;
    }

    private static String usableTrack(long songId, String entryId, String raw) throws LyricParseException {
        if (raw == null || raw.length() > MAX_BYTES || raw.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES / 3) return null;
        LyricDocument track = LyricParser.parseDisplayLrc(songId, entryId, 0L, raw);
        for (LyricLine line : track.getLines()) {
            if (!line.getText().trim().isEmpty()) return track.getRawLrc();
        }
        return null;
    }

    /** Prefer supplied LRC. For YRC-only responses keep the supplied line start in ms. */
    public static byte[] buildWithYrc(long songId, String entryId, String original,
            String translation, String romanized, String yrc) throws IOException, LyricParseException {
        byte[] plain = build(songId, entryId, original, translation, romanized);
        if (plain != null || yrc == null || yrc.length() > MAX_BYTES
                || yrc.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return plain;
        StringBuilder lines = new StringBuilder();
        for (String row : yrc.split("[\\r\\n]+")) {
            if (!row.startsWith("[") || row.length() > 4096) continue;
            try {
                LyricDocument document = LyricParser.parseYrc(songId, entryId, 0, row,
                        LyricParser.YrcUnit.MILLISECONDS);
                for (LyricLine line : document.getLines()) {
                    long ms = line.getStartMs();
                    if (line.getText().trim().isEmpty() || ms > Integer.MAX_VALUE) continue;
                    lines.append(String.format(java.util.Locale.ROOT, "[%02d:%02d.%03d]",
                            ms / 60000, ms / 1000 % 60, ms % 1000));
                    lines.append(line.getText()).append('\n');
                    if (lines.length() > MAX_BYTES / 3) return null;
                }
            } catch (LyricParseException invalidRow) {
                // An invalid timestamp cannot invalidate independent rows.
            }
        }
        return build(songId, entryId, lines.toString(), translation, romanized);
    }

    private static void write(ZipOutputStream zip, String name, String raw) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(raw.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
