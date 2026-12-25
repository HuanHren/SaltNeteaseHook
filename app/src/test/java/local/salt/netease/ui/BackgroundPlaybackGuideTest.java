package local.salt.netease.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class BackgroundPlaybackGuideTest {
    @Test public void firstRunOnlyForAffectedOem() {
        assertTrue(BackgroundGuidePolicy.shouldOffer("Xiaomi", false));
        assertTrue(BackgroundGuidePolicy.shouldOffer("REDMI", false));
        assertTrue(BackgroundGuidePolicy.shouldOffer("POCO", false));
        assertFalse(BackgroundGuidePolicy.shouldOffer("Xiaomi", true));
        assertFalse(BackgroundGuidePolicy.shouldOffer("Google", false));
        assertFalse(BackgroundGuidePolicy.shouldOffer(null, false));
    }
}
