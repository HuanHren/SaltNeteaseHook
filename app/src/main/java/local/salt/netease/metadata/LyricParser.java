package local.salt.netease.metadata;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict LRC and explicit-unit YRC parsing without network or Android dependencies. */
public final class LyricParser {
    public enum YrcUnit {
        MILLISECONDS(1L),
        CENTISECONDS(10L);

        final long multiplier;

        YrcUnit(long multiplier) {
            this.multiplier = multiplier;
        }
    }

    private static final Pattern LRC_TAG = Pattern.compile("\\[(\\d+):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+)(?:,\\d+)?\\)(.*?)(?=\\(\\d+,\\d+(?:,\\d+)?\\)|$)");
    private static final Pattern YRC_HEADER = Pattern.compile("^\\[(\\d+),(\\d+)\\](.*)$");

    private LyricParser() {
    }

    public static LyricDocument parseLrc(long songId, String entryId, long resourceVersion,
                                         String raw) throws LyricParseException {
        return parseLrc(songId, entryId, resourceVersion, raw, false);
    }

    /** Display and host exports can keep valid rows. Never invent or clamp a timestamp. */
    public static LyricDocument parseDisplayLrc(long songId, String entryId, long resourceVersion,
                                                String raw) throws LyricParseException {
        return parseLrc(songId, entryId, resourceVersion, raw, true);
    }

    private static LyricDocument parseLrc(long songId, String entryId, long resourceVersion,
                                          String raw, boolean skipInvalidRows) throws LyricParseException {
        if (raw == null || raw.trim().isEmpty()) {
            return LyricDocument.empty(songId, entryId, resourceVersion, raw, true);
        }
        List<TimedText> parsed = new ArrayList<>();
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int order = 0;
        int kept = 0;
        rows: for (String line : lines) {
            Matcher matcher = LRC_TAG.matcher(line);
            List<Long> starts = new ArrayList<>();
            int end = 0;
            while (matcher.find()) {
                try {
                    starts.add(timestamp(matcher));
                } catch (LyricParseException invalid) {
                    if (!skipInvalidRows) throw invalid;
                    continue rows;
                }
                end = matcher.end();
            }
            lines[kept++] = line;
            if (starts.isEmpty()) {
                order++;
                continue;
            }
            String text = line.substring(end);
            for (Long start : starts) {
                parsed.add(new TimedText(start, text, order++));
            }
        }
        parsed.sort(Comparator.comparingLong((TimedText value) -> value.start).thenComparingInt(value -> value.order));
        List<LyricLine> result = new ArrayList<>();
        for (TimedText value : parsed) {
            result.add(new LyricLine(value.start, value.text, "", "", null));
        }
        if (kept < lines.length) {
            StringBuilder cleaned = new StringBuilder(raw.length());
            for (int i = 0; i < kept; i++) {
                if (i > 0) cleaned.append('\n');
                cleaned.append(lines[i]);
            }
            raw = cleaned.toString();
        }
        return new LyricDocument(songId, entryId, resourceVersion, result, raw, "", result.isEmpty());
    }

    public static LyricDocument parseYrc(long songId, String entryId, long resourceVersion,
                                         String raw, YrcUnit unit) throws LyricParseException {
        if (unit == null) {
            throw new LyricParseException("YRC time unit must be explicit");
        }
        if (raw == null || raw.trim().isEmpty()) {
            return LyricDocument.empty(songId, entryId, resourceVersion, raw, true);
        }
        List<LyricLine> result = new ArrayList<>();
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (String line : lines) {
            // YRC credit metadata has no timed words.
            if (line.trim().isEmpty() || line.trim().startsWith("{")) {
                continue;
            }
            Matcher header = YRC_HEADER.matcher(line);
            if (!header.matches()) {
                throw new LyricParseException("Invalid YRC line header");
            }
            long lineStart = number(header.group(1)) * unit.multiplier;
            List<LyricWord> words = new ArrayList<>();
            Matcher word = YRC_WORD.matcher(header.group(3));
            while (word.find()) {
                long start = number(word.group(1)) * unit.multiplier;
                long duration = number(word.group(2)) * unit.multiplier;
                words.add(new LyricWord(start, duration, word.group(3)));
            }
            if (words.isEmpty()) {
                long duration = number(header.group(2)) * unit.multiplier;
                words.add(new LyricWord(lineStart, duration, header.group(3)));
            }
            result.add(new LyricLine(lineStart, words.stream().map(LyricWord::getText)
                    .reduce((left, right) -> left + right).orElse(""), "", "", words));
        }
        return new LyricDocument(songId, entryId, resourceVersion, result, "", raw, result.isEmpty());
    }

    public static LyricDocument mergeTranslation(LyricDocument original, LyricDocument translation,
                                                 LyricDocument romanized) {
        List<LyricLine> merged = new ArrayList<>();
        for (LyricLine line : original.getLines()) {
            merged.add(new LyricLine(line.getStartMs(), line.getText(),
                    nearest(translation.getLines(), line.getStartMs()),
                    nearest(romanized.getLines(), line.getStartMs()), line.getWords()));
        }
        return new LyricDocument(original.getSongId(), original.getEntryId(),
                original.getResourceVersion(), merged, original.getRawLrc(), original.getRawYrc(),
                original.isInstrumental() && merged.isEmpty());
    }

    private static String nearest(List<LyricLine> candidates, long start) {
        LyricLine best = null;
        long distance = Long.MAX_VALUE;
        for (LyricLine candidate : candidates) {
            long difference = Math.abs(candidate.getStartMs() - start);
            if (difference < distance) {
                distance = difference;
                best = candidate;
            }
        }
        return best == null || distance > 500L ? "" : best.getText();
    }

    private static long timestamp(Matcher matcher) throws LyricParseException {
        try {
            long minutes = Long.parseLong(matcher.group(1));
            long seconds = Long.parseLong(matcher.group(2));
            long fraction = matcher.group(3) == null ? 0L : Long.parseLong(matcher.group(3));
            if (matcher.group(3) != null) {
                int digits = matcher.group(3).length();
                fraction *= digits == 1 ? 100L : digits == 2 ? 10L : 1L;
            }
            if (seconds >= 60L || fraction >= 1000L) {
                throw new LyricParseException("Invalid LRC timestamp");
            }
            return Math.addExact(Math.multiplyExact(minutes, 60_000L), seconds * 1000L + fraction);
        } catch (NumberFormatException | ArithmeticException error) {
            throw new LyricParseException("Invalid LRC timestamp");
        }
    }

    private static long number(String value) throws LyricParseException {
        try {
            long number = Long.parseLong(value);
            if (number < 0L) {
                throw new LyricParseException("Negative YRC timestamp");
            }
            return number;
        } catch (NumberFormatException error) {
            throw new LyricParseException("Invalid YRC timestamp");
        }
    }

    private static final class TimedText {
        final long start;
        final String text;
        final int order;

        TimedText(long start, String text, int order) {
            this.start = start;
            this.text = text;
            this.order = order;
        }
    }
}
