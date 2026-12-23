package local.salt.netease.model;

import java.util.Locale;

/** Immutable metadata for a playable audio URL returned by Netease. */
public final class AudioSource {
    private final String url;
    private final String requestedLevel;
    private final String level;
    private final String format;
    private final long bitrate;

    public AudioSource(String url, String requestedLevel, String level, String format,
                       long bitrate) {
        this.url = url;
        this.requestedLevel = requestedLevel;
        this.level = level;
        this.format = normalizeFormat(format);
        this.bitrate = bitrate;
    }

    public String getUrl() {
        return url;
    }

    public String getRequestedLevel() {
        return requestedLevel;
    }

    public String getLevel() {
        return level;
    }

    public String getFormat() {
        return format;
    }

    public long getBitrate() {
        return bitrate;
    }

    private static String normalizeFormat(String format) {
        if (format == null) {
            return "mp3";
        }
        String normalized = format.trim().toLowerCase(Locale.ROOT);
        return normalized.isEmpty() || normalized.equals("unknown")
                || normalized.equals("null") ? "mp3" : normalized;
    }
}
