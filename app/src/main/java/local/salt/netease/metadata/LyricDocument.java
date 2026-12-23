package local.salt.netease.metadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Identity-bound parsed lyric with raw source retained for diagnostics and preview. */
public final class LyricDocument {
    private final long songId;
    private final String entryId;
    private final long resourceVersion;
    private final List<LyricLine> lines;
    private final String rawLrc;
    private final String rawYrc;
    private final boolean instrumental;

    public LyricDocument(long songId, String entryId, long resourceVersion, List<LyricLine> lines,
                         String rawLrc, String rawYrc, boolean instrumental) {
        this.songId = songId;
        this.entryId = entryId;
        this.resourceVersion = resourceVersion;
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines));
        this.rawLrc = rawLrc == null ? "" : rawLrc;
        this.rawYrc = rawYrc == null ? "" : rawYrc;
        this.instrumental = instrumental;
    }

    public static LyricDocument empty(long songId, String entryId, long resourceVersion,
                                      String raw, boolean instrumental) {
        return new LyricDocument(songId, entryId, resourceVersion, Collections.emptyList(),
                raw, "", instrumental);
    }

    public long getSongId() { return songId; }
    public String getEntryId() { return entryId; }
    public long getResourceVersion() { return resourceVersion; }
    public List<LyricLine> getLines() { return lines; }
    public String getRawLrc() { return rawLrc; }
    public String getRawYrc() { return rawYrc; }
    public boolean isInstrumental() { return instrumental; }
}
