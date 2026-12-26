package local.salt.netease.host;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SidebarInsertionGuardTest {
    private final Object composer = new Object();
    private final SidebarInsertionGuard<Object> guard = new SidebarInsertionGuard<>();
    private static final long KEY = 99L;

    private SidebarInsertionGuard.Result prefix(SidebarInsertionGuard.Scope<Object> scope,
                                                 boolean inserting, boolean activate) {
        int[] icons = {0x7f0802c1, 0x7f0802b9, 0x7f0802b5, 0x7f080292};
        SidebarInsertionGuard.Result result = SidebarInsertionGuard.Result.NONE;
        for (int i = 0; i < icons.length; i++) {
            result = guard.row(scope, composer, KEY, 5 + i, icons[i], 0, 196608, 24,
                    true, false, inserting, activate);
            if (i < icons.length - 1) assertEquals(SidebarInsertionGuard.Result.NONE, result);
        }
        return result;
    }

    private void about(SidebarInsertionGuard.Scope<Object> scope) {
        assertEquals(SidebarInsertionGuard.Result.NONE, guard.row(scope, composer, KEY,
                9, 0x7f080186, 0, 0, 8, true, false, false, true));
        assertTrue(guard.complete(scope, true));
    }

    @Test public void newCompositionInsertsAndAllLaterBodyReplaysReuseExactlyOneCallback() {
        Object callback = new Object();
        SidebarInsertionGuard.Scope<Object> initial = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.INITIAL_INSERT, prefix(initial, true, true));
        assertTrue(guard.commitInitial(initial, callback));
        assertTrue(initial.mounted());
        assertFalse(guard.commitInitial(initial, callback));
        about(initial);
        for (int n = 0; n < 4; n++) {
            SidebarInsertionGuard.Scope<Object> replay = guard.begin(null, 1, composer, KEY, false);
            // Replay also when no Activity is currently active. The callback remains
            // bound weakly and runtime click checks the active Activity separately.
            assertEquals(SidebarInsertionGuard.Result.REPLAY, prefix(replay, false, false));
            assertSame(callback, replay.replayCallback());
            assertTrue(replay.mounted());
            about(replay);
        }
    }

    @Test public void skipAndStandaloneRestartNeverEmitAnotherGroup() {
        SidebarInsertionGuard.Scope<Object> initial = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.INITIAL_INSERT, prefix(initial, true, true));
        Object callback = new Object();
        assertTrue(guard.commitInitial(initial, callback));
        about(initial);
        SidebarInsertionGuard.Scope<Object> skipped = guard.begin(null, 1, composer, KEY, false);
        assertEquals(0, skipped.position);
        assertSame(callback, skipped.replayCallback());
        // Native parent skip branch calls no row, so no experimental row call is made.
        assertEquals(SidebarInsertionGuard.Result.NONE, guard.row(null, composer, KEY,
                8, 0x7f080292, 0, 196608, 24, true, false, false, true));
        SidebarInsertionGuard.Scope<Object> nested = guard.begin(skipped, 0, composer, KEY, false);
        assertEquals(SidebarInsertionGuard.Result.NONE, prefix(nested, false, false));
    }

    @Test public void existingCompositionCannotBeEnabledInPlace() {
        SidebarInsertionGuard.Scope<Object> old = guard.begin(null, 1, composer, KEY, false);
        assertEquals(SidebarInsertionGuard.Result.WAIT_INITIAL, prefix(old, false, true));
        assertFalse(guard.commitInitial(old, new Object()));
        about(old);
        assertFalse(old.mounted());
        SidebarInsertionGuard.Scope<Object> notActive = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.WAIT_INITIAL, prefix(notActive, true, false));
        about(notActive);
        assertFalse(notActive.mounted());
        SidebarInsertionGuard.Scope<Object> changedMidway = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.WAIT_INITIAL, prefix(changedMidway, false, true));
    }

    @Test public void waitDiagnosticsDisambiguateFourGatesWithoutChangingInsertion() {
        SidebarInsertionGuard.Scope<Object> old = guard.begin(null, 1, composer, KEY, false);
        assertEquals(SidebarInsertionGuard.Result.WAIT_INITIAL, prefix(old, false, true));
        assertEquals(java.util.EnumSet.of(SidebarInsertionGuard.WaitReason.PARENT_REMEMBERED,
                SidebarInsertionGuard.WaitReason.SETTINGS_NOT_INSERTING),
                guard.waitReasons(old, false, true, true));
        SidebarInsertionGuard.Scope<Object> fresh = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.WaitReason.ACTIVITY_UNAVAILABLE,
                guard.waitReasons(fresh, true, false, false).iterator().next());
        assertEquals(java.util.EnumSet.of(SidebarInsertionGuard.WaitReason.TITLE_MISMATCH),
                guard.waitReasons(fresh, true, true, false));
        assertTrue(guard.waitReasons(fresh, true, true, true).isEmpty());
        assertEquals(SidebarInsertionGuard.Result.INITIAL_INSERT, prefix(fresh, true, true));
    }

    @Test public void badGroupOrUnexpectedOriginalRowDoesNotQualify() {
        SidebarInsertionGuard.Scope<Object> scope = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.MISMATCH, guard.row(scope, composer, KEY + 1,
                5, 0x7f0802c1, 0, 196608, 24, true, false, true, true));
        assertFalse(guard.commitInitial(scope, new Object()));
        SidebarInsertionGuard.Scope<Object> badNode = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.MISMATCH, guard.row(badNode, composer, KEY,
                5, 0x7f0802c1, 0, 196608, 24, true, true, true, true));
    }

    @Test public void aboutSeasonalVariantRemainsASeparateOriginalCall() {
        SidebarInsertionGuard.Scope<Object> scope = guard.begin(null, 1, composer, KEY, true);
        assertEquals(SidebarInsertionGuard.Result.INITIAL_INSERT, prefix(scope, true, true));
        assertTrue(guard.commitInitial(scope, new Object()));
        assertEquals(SidebarInsertionGuard.Result.NONE, guard.row(scope, composer, KEY,
                9, 0x7f0802e3, 2, 0, 8, true, false, true, true));
        assertTrue(guard.complete(scope, true));
        assertFalse(guard.complete(scope, false));
    }

    @Test public void orderedGroupIsIndependentOfSettingsAndAboutAndDoesNotFakeUnwindOnError()
            throws Throwable {
        List<String> steps = new ArrayList<>();
        steps.add("settings original");
        SidebarGroupEmitter.emit(() -> steps.add("start movable key"),
                () -> steps.add("bridge row"), () -> steps.add("end movable key"));
        steps.add("about original");
        assertEquals(List.of("settings original", "start movable key", "bridge row",
                "end movable key", "about original"), steps);
        steps.clear();
        RuntimeException expected = new RuntimeException("unknown nested-group depth");
        try {
            SidebarGroupEmitter.emit(() -> steps.add("start"), () -> { throw expected; },
                    () -> steps.add("unsafe unwind"));
            fail("Mutation failure must propagate");
        } catch (RuntimeException error) { assertSame(expected, error); }
        assertEquals(List.of("start"), steps);
    }
}
