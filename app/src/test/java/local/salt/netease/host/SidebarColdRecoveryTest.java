package local.salt.netease.host;

import org.junit.Test;
import static org.junit.Assert.*;

public class SidebarColdRecoveryTest {
    @Test public void retryOnlyOnceAfterConfirmedBridgeAndTransientUnavailability() {
        SidebarColdRecovery<Object> r = new SidebarColdRecovery<>();
        assertFalse(r.takeRetry());
        r.transientUnavailable();
        assertFalse(r.takeRetry());
        r.bridgeReady();
        assertTrue(r.takeRetry());
        r.transientUnavailable();
        assertFalse(r.takeRetry());
    }
    @Test public void bridgeReadyBeforeTransientFailureMayRetryButTerminalNeverDoes() {
        SidebarColdRecovery<Object> r = new SidebarColdRecovery<>();
        r.bridgeReady();
        assertFalse(r.takeRetry());
        r.terminal();
        assertFalse(r.takeRetry());
        SidebarColdRecovery<Object> transientPath = new SidebarColdRecovery<>();
        transientPath.bridgeReady();
        transientPath.transientUnavailable();
        assertTrue(transientPath.takeRetry());
    }
    @Test public void refreshOnlyOnceWithExactOwnerMissedCompositionAndVerifiedHook() {
        SidebarColdRecovery<Object> r = new SidebarColdRecovery<>();
        Object a = new Object();
        Object b = new Object();
        r.created(a, 100);
        r.missed(a);
        assertFalse(r.takeRefresh(a, 110, true));
        r.verified();
        assertFalse(r.takeRefresh(b, 120, true));
        assertFalse(r.takeRefresh(a, 120, false));
        assertTrue(r.takeRefresh(a, 130, true));
        r.created(b, 140);
        r.missed(b);
        assertFalse(r.takeRefresh(b, 150, true));
    }
    @Test public void userInteractionOrExpiredWindowPreserveFallback() {
        SidebarColdRecovery<Object> r = new SidebarColdRecovery<>();
        Object a = new Object();
        r.created(a, 100);
        r.missed(a);
        r.verified();
        r.interacted(a);
        assertFalse(r.takeRefresh(a, 120, true));
        Object b = new Object();
        r.created(b, 200);
        r.missed(b);
        assertFalse(r.takeRefresh(b, 4001, true));
    }
}
