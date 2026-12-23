package local.salt.netease.metadata;

/** A word interval in milliseconds. */
public final class LyricWord {
    private final long startMs;
    private final long durationMs;
    private final String text;

    public LyricWord(long startMs, long durationMs, String text) {
        if (startMs < 0L || durationMs < 0L || text == null) {
            throw new IllegalArgumentException("Invalid lyric word");
        }
        this.startMs = startMs;
        this.durationMs = durationMs;
        this.text = text;
    }

    public long getStartMs() { return startMs; }
    public long getDurationMs() { return durationMs; }
    public String getText() { return text; }
}
