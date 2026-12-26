package local.salt.netease.host;

import org.junit.Test;
import static org.junit.Assert.*;

/** Simulated observations only; does not fetch music or use wall-clock sleep. */
public class OutputStallGuardTest {
    @Test public void pausesOnceOnlyAfterSameConfirmedEntryHasSustainedAbsentOutputAndAdvancingPosition() {
        OutputStallGuard guard = new OutputStallGuard();
        guard.confirmed("a", 1000);
        assertFalse(guard.unconfirmed("a", 1100, 0));
        assertFalse(guard.unconfirmed("a", 2000, 1000));
        assertFalse(guard.unconfirmed("a", 3200, 2000));
        assertFalse(guard.unconfirmed("a", 4200, 3000));
        assertTrue(guard.unconfirmed("a", 5200, 4000));
        assertFalse(guard.unconfirmed("a", 6200, 5000));
        guard.confirmed("a", 6300);
        assertFalse(guard.unconfirmed("a", 6400, 6000));
        assertFalse(guard.unconfirmed("a", 8400, 8000));
        assertTrue(guard.unconfirmed("a", 10400, 10000));
    }

    @Test public void neverPausesUnconfirmedFirstStartOrDifferentEntry() {
        OutputStallGuard guard = new OutputStallGuard();
        assertFalse(guard.unconfirmed("a", 1000, 0));
        assertFalse(guard.unconfirmed("a", 9000, 8000));
        guard.confirmed("a", 10000);
        assertFalse(guard.unconfirmed("b", 1000, 9000));
        assertFalse(guard.unconfirmed("b", 6000, 14000));
        guard.confirmed("b", 6100);
        assertFalse(guard.unconfirmed("b", 6200, 14100));
        assertFalse(guard.unconfirmed("b", 8200, 16100));
        assertTrue(guard.unconfirmed("b", 10200, 18100));
    }

    @Test public void seekingBackOrNoProgressDoesNotTriggerAndResetCancelsEvidence() {
        OutputStallGuard guard = new OutputStallGuard();
        guard.confirmed("a", 1000);
        assertFalse(guard.unconfirmed("a", 1000, 0));
        assertFalse(guard.unconfirmed("a", 1000, 6000));
        assertFalse(guard.unconfirmed("a", 100, 7000));
        assertFalse(guard.unconfirmed("a", 2100, 9000));
        guard.reset();
        assertFalse(guard.unconfirmed("a", 6200, 15000));
    }

    @Test public void bufferingOrTemporaryObservationLossBreaksContinuousEpisode() {
        OutputStallGuard guard = new OutputStallGuard();
        guard.confirmed("a", 1000);
        assertFalse(guard.unconfirmed("a", 1100, 0));
        guard.interrupt();
        assertFalse(guard.unconfirmed("a", 4100, 3000));
        assertFalse(guard.unconfirmed("a", 5100, 4000));
        assertTrue(guard.unconfirmed("a", 8100, 7000));
        guard.reset();
        assertFalse(guard.unconfirmed("a", 12000, 11000));
    }
}
