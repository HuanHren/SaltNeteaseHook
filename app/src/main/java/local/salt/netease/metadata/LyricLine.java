package local.salt.netease.metadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A timed lyric line with optional translation, romanization and word timing. */
public final class LyricLine {
    private final long startMs;
    private final String text;
    private final String translation;
    private final String romanized;
    private final List<LyricWord> words;

    public LyricLine(long startMs, String text, String translation, String romanized,
                     List<LyricWord> words) {
        if (startMs < 0L || text == null) {
            throw new IllegalArgumentException("Invalid lyric line");
        }
        this.startMs = startMs;
        this.text = text;
        this.translation = translation == null ? "" : translation;
        this.romanized = romanized == null ? "" : romanized;
        this.words = Collections.unmodifiableList(new ArrayList<>(words == null
                ? Collections.emptyList() : words));
    }

    public long getStartMs() { return startMs; }
    public String getText() { return text; }
    public String getTranslation() { return translation; }
    public String getRomanized() { return romanized; }
    public List<LyricWord> getWords() { return words; }
}
