package local.salt.netease.audio;

import java.util.Locale;

/** Immutable requested and actual source metadata. No Android classes are required. */
public final class AudioSourceInfo {
    public enum Level {
        STANDARD("standard", 128_000),
        HIGHER("higher", 192_000),
        EXHIGH("exhigh", 320_000),
        LOSSLESS("lossless", 0),
        HIRES("hires", 0),
        SKY("sky", 0),
        JYMASTER("jymaster", 0),
        JYEFFECT("jyeffect", 0),
        DOLBY("dolby", 0);

        private final String apiValue;
        private final int nominalBitrate;

        Level(String apiValue, int nominalBitrate) {
            this.apiValue = apiValue;
            this.nominalBitrate = nominalBitrate;
        }

        public String apiValue() {
            return apiValue;
        }

        public int nominalBitrate() {
            return nominalBitrate;
        }

        public static Level fromApiValue(String value) {
            if (value != null) {
                String normalized = value.trim().toLowerCase(Locale.ROOT);
                for (Level level : values()) {
                    if (level.apiValue.equals(normalized)) {
                        return level;
                    }
                }
            }
            throw new IllegalArgumentException("Unknown audio level: " + value);
        }
    }

    private final Level requestedLevel;
    private final String actualLevel;
    private final String format;
    private final long bitrate;
    private final boolean trial;
    private final long trialStartMs;
    private final long trialEndMs;
    private final int expi;
    private final long version;

    public AudioSourceInfo(Level requestedLevel, String actualLevel, String format, long bitrate,
                           boolean trial, long trialStartMs, long trialEndMs, int expi,
                           long version) {
        if (requestedLevel == null) {
            throw new NullPointerException("requestedLevel == null");
        }
        if (bitrate < 0L || trialStartMs < 0L || trialEndMs < 0L || expi < 0 || version < 0L) {
            throw new IllegalArgumentException("Negative audio metadata");
        }
        if (trial && trialEndMs > 0L && trialEndMs < trialStartMs) {
            throw new IllegalArgumentException("Invalid trial interval");
        }
        this.requestedLevel = requestedLevel;
        this.actualLevel = normalizeLevel(actualLevel);
        this.format = normalizeFormat(format);
        this.bitrate = bitrate;
        this.trial = trial;
        this.trialStartMs = trial ? trialStartMs : 0L;
        this.trialEndMs = trial ? trialEndMs : 0L;
        this.expi = expi;
        this.version = version;
    }

    public static AudioSourceInfo of(Level requestedLevel, String actualLevel, String format,
                                     long bitrate, int expi, long version) {
        return new AudioSourceInfo(requestedLevel, actualLevel, format, bitrate, false,
                0L, 0L, expi, version);
    }

    public Level getRequestedLevel() {
        return requestedLevel;
    }

    public String getActualLevel() {
        return actualLevel;
    }

    public String getFormat() {
        return format;
    }

    public long getBitrate() {
        return bitrate;
    }

    public boolean isTrial() {
        return trial;
    }

    public long getTrialStartMs() {
        return trialStartMs;
    }

    public long getTrialEndMs() {
        return trialEndMs;
    }

    /** Server lifetime in seconds; zero means that the server did not supply one. */
    public int getExpi() {
        return expi;
    }

    /** Server content version; zero means unknown, not a wildcard after a grant is issued. */
    public long getVersion() {
        return version;
    }

    private static String normalizeLevel(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "unknown";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9_\\-]{1,32}")) {
            throw new IllegalArgumentException("Invalid actual audio level");
        }
        return normalized;
    }

    private static String normalizeFormat(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || "null".equals(normalized)) {
            normalized = "unknown";
        }
        if (!normalized.matches("[a-z0-9]{1,16}")) {
            throw new IllegalArgumentException("Invalid audio format");
        }
        return normalized;
    }
}
