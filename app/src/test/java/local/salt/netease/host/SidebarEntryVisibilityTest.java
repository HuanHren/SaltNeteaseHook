package local.salt.netease.host;

import org.junit.Test;
import static org.junit.Assert.*;

public class SidebarEntryVisibilityTest {
    @Test public void fallbackUntilCompleteAndOnlyForExactActivity() {
        SidebarEntryVisibility<Object> policy = new SidebarEntryVisibility<>();
        Object first = new Object();
        Object next = new Object();
        assertFalse(policy.isConfirmed(first));
        policy.confirm(first);
        assertTrue(policy.isConfirmed(first));
        assertFalse(policy.isConfirmed(next));
        policy.clear(first);
        assertFalse(policy.isConfirmed(first));
        policy.confirm(next);
        policy.clear(first);
        assertTrue(policy.isConfirmed(next));
        policy.reset();
        assertFalse(policy.isConfirmed(next));
        assertFalse(policy.isConfirmed(null));
    }
    @Test public void failedOpenKeepsFallbackEvenAfterSameOwnerRecomposition() {
        SidebarEntryVisibility<Object> policy = new SidebarEntryVisibility<>();
        Object first = new Object();
        Object next = new Object();
        policy.confirm(first);
        policy.openFailed(first);
        policy.confirm(first);
        assertFalse(policy.isConfirmed(first));
        policy.confirm(next);
        assertTrue(policy.isConfirmed(next));
    }
}