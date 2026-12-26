package local.salt.netease.host;

import org.junit.Test;
import static org.junit.Assert.*;

public class SidebarObservationMatcherTest {
    @Test public void identifiesExactRowsInOrderOnSameComposer() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        Object composer = new Object();
        SidebarObservationMatcher.Scope scope = matcher.begin(1, composer);
        matcher.row(composer, 8, 0x7f080292, true);
        matcher.row(composer, 9, 0x7f080186, true);
        assertEquals(SidebarObservationMatcher.Result.MATCHED, matcher.end(scope, true));
        assertNull(matcher.current());
    }

    @Test public void ignoresUnscopedRestartsAndMasksNestedOtherSelectors() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        Object composer = new Object();
        matcher.row(composer, 8, 0x7f080292, true);
        assertNull(matcher.current());
        SidebarObservationMatcher.Scope parent = matcher.begin(1, composer);
        SidebarObservationMatcher.Scope nested = matcher.begin(0, composer);
        matcher.row(composer, 8, 0x7f080292, true);
        assertNull(matcher.end(nested, true));
        matcher.row(composer, 8, 0x7f080292, true);
        matcher.row(composer, 9, 0x7f0802e3, true);
        assertEquals(SidebarObservationMatcher.Result.MATCHED, matcher.end(parent, true));
    }

    @Test public void restoresParentAfterNestedFailureAndClearsOnUnbalancedEnd() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        Object composer = new Object();
        SidebarObservationMatcher.Scope parent = matcher.begin(1, composer);
        SidebarObservationMatcher.Scope nested = matcher.begin(1, composer);
        assertEquals(SidebarObservationMatcher.Result.FAILED, matcher.end(nested, false));
        assertSame(parent, matcher.current());
        matcher.row(composer, 8, 0x7f080292, true);
        matcher.row(composer, 9, 0x7f080186, true);
        assertEquals(SidebarObservationMatcher.Result.MATCHED, matcher.end(parent, true));
        SidebarObservationMatcher.Scope stale = matcher.begin(1, composer);
        matcher.begin(1, composer);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(stale, true));
        assertNull(matcher.current());
    }

    @Test public void distinguishesSkippedPartialOrderAndUnexpectedComposer() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        Object composer = new Object();
        SidebarObservationMatcher.Scope scope = matcher.begin(1, composer);
        assertEquals(SidebarObservationMatcher.Result.NOT_OBSERVED, matcher.end(scope, true));
        scope = matcher.begin(1, composer);
        matcher.row(composer, 8, 0x7f080292, true);
        assertEquals(SidebarObservationMatcher.Result.PARTIAL, matcher.end(scope, true));
        scope = matcher.begin(1, composer);
        matcher.row(composer, 9, 0x7f080186, true);
        matcher.row(composer, 8, 0x7f080292, true);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
        scope = matcher.begin(1, composer);
        matcher.row(new Object(), 8, 0x7f080292, true);
        matcher.row(composer, 9, 0x7f080186, true);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
    }

    @Test public void lifecycleClearAndMissingComposerDiscardEvidence() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        SidebarObservationMatcher.Scope scope = matcher.begin(1, null);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
        Object composer = new Object();
        scope = matcher.begin(1, composer);
        matcher.row(composer, 8, 0x7f080292, true);
        matcher.clear();
        matcher.row(composer, 9, 0x7f080186, true);
        assertNull(matcher.current());
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
    }

    @Test public void failedRowAndWrongIconAreNotEvidence() {
        SidebarObservationMatcher matcher = new SidebarObservationMatcher();
        Object composer = new Object();
        SidebarObservationMatcher.Scope scope = matcher.begin(1, composer);
        matcher.row(composer, 8, 0x7f080292, false);
        matcher.row(composer, 9, 0x7f080186, true);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
        scope = matcher.begin(1, composer);
        matcher.row(composer, 8, 0, true);
        assertEquals(SidebarObservationMatcher.Result.MISMATCH, matcher.end(scope, true));
    }
}
