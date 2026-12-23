package local.salt.netease.handoff;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReconnectBackoffTest {
    @Test
    public void retriesAreBoundedAndResetOnSuccess() {
        ReconnectBackoff backoff = new ReconnectBackoff();
        assertEquals(250L, backoff.nextDelay());
        assertEquals(500L, backoff.nextDelay());
        assertEquals(1_000L, backoff.nextDelay());
        assertEquals(2_000L, backoff.nextDelay());
        assertEquals(4_000L, backoff.nextDelay());
        for (int i = 0; i < 7; i++) {
            assertEquals(5_000L, backoff.nextDelay());
        }
        assertEquals(-1L, backoff.nextDelay());
        assertEquals(-1L, backoff.nextDelay());
        backoff.reset();
        assertEquals(250L, backoff.nextDelay());
    }
}
