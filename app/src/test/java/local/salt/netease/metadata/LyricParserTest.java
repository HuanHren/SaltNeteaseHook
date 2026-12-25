package local.salt.netease.metadata;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LyricParserTest {
    @Test
    public void yrcIgnoresCreditMetadataAndParsesThreeFieldWordTimings() throws Exception {
        LyricDocument document = LyricParser.parseYrc(7, "e1", 1,
                "{\"t\":0,\"c\":[{\"tx\":\"credit\"}]}\n[120,80](120,30,0)A(150,50,0)B",
                LyricParser.YrcUnit.MILLISECONDS);
        assertEquals(1, document.getLines().size());
        assertEquals("AB", document.getLines().get(0).getText());
        assertEquals(2, document.getLines().get(0).getWords().size());
    }

    @Test
    public void lrcSupportsMultipleTimestampsAndOrdering() throws Exception {
        LyricDocument document = LyricParser.parseLrc(7, "e1", 1,
                "[00:03.00]third[00:01.00]first\n[00:02.00]second");
        assertEquals(3, document.getLines().size());
        assertEquals(1000L, document.getLines().get(0).getStartMs());
        assertEquals("first", document.getLines().get(0).getText());
        assertEquals(3000L, document.getLines().get(2).getStartMs());
    }

    @Test
    public void lrcFractionDigitsUseTheirActualPrecision() throws Exception {
        LyricDocument document = LyricParser.parseLrc(7, "e1", 1,
                "[00:01.5]a\n[00:01.50]b\n[00:01.500]c");
        assertEquals(1500L, document.getLines().get(0).getStartMs());
        assertEquals(1500L, document.getLines().get(1).getStartMs());
        assertEquals(1500L, document.getLines().get(2).getStartMs());
    }

    @Test
    public void translationAndRomanizationAlignByNearestTimestamp() throws Exception {
        LyricDocument original = LyricParser.parseLrc(7, "e1", 1, "[00:01.00]hello");
        LyricDocument translation = LyricParser.parseLrc(7, "e1", 1, "[00:01.20]你好");
        LyricDocument roman = LyricParser.parseLrc(7, "e1", 1, "[00:01.10]ni hao");
        LyricLine line = LyricParser.mergeTranslation(original, translation, roman).getLines().get(0);
        assertEquals("你好", line.getTranslation());
        assertEquals("ni hao", line.getRomanized());
    }

    @Test
    public void yrcUsesExplicitMillisecondUnit() throws Exception {
        LyricDocument document = LyricParser.parseYrc(7, "e1", 1,
                "[0,100](0,50)he(50,50)llo", LyricParser.YrcUnit.MILLISECONDS);
        assertEquals(2, document.getLines().get(0).getWords().size());
        assertEquals(50L, document.getLines().get(0).getWords().get(1).getStartMs());
        assertEquals("hello", document.getLines().get(0).getText());
    }

    @Test
    public void yrcUsesExplicitCentisecondUnit() throws Exception {
        LyricDocument document = LyricParser.parseYrc(7, "e1", 1,
                "[0,100](0,50)he(50,50)llo", LyricParser.YrcUnit.CENTISECONDS);
        assertEquals(500L, document.getLines().get(0).getWords().get(1).getStartMs());
        assertEquals(500L, document.getLines().get(0).getWords().get(1).getDurationMs());
    }

    @Test(expected = LyricParseException.class)
    public void yrcCannotGuessTimeUnit() throws Exception {
        LyricParser.parseYrc(7, "e1", 1, "[0,100](0,50)word", null);
    }

    @Test(expected = LyricParseException.class)
    public void invalidLrcTimestampIsRejected() throws Exception {
        LyricParser.parseLrc(7, "e1", 1, "[00:99.00]bad");
    }

    @Test
    public void emptyLyricsAreExplicitlyInstrumental() throws Exception {
        LyricDocument document = LyricParser.parseLrc(7, "e1", 1, " \n");
        assertTrue(document.isInstrumental());
        assertTrue(document.getLines().isEmpty());
    }
}
