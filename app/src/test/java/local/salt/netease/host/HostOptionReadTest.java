package local.salt.netease.host;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;
import static org.junit.Assert.*;

public class HostOptionReadTest {
    private final List<Long> delays = new ArrayList<>();
    private final AtomicInteger attempts = new AtomicInteger();
    private final AtomicInteger retries = new AtomicInteger();

    @Test public void coldStartProviderUnavailableThenReady() throws Exception {
        Boolean enabled = HostOptionRead.read(() -> {
            switch (attempts.incrementAndGet()) {
                case 1: throw new IllegalArgumentException("unknown provider");
                case 2: return null;
                default: return true;
            }
        }, retries::incrementAndGet, delays::add);
        assertEquals(Boolean.TRUE, enabled);
        assertEquals(2, retries.get());
        assertEquals(List.of(80L, 250L), delays);
    }

    @Test public void absentProviderRemainsUnavailableAfterFiniteRetries() throws Exception {
        assertNull(HostOptionRead.read(() -> {
            attempts.incrementAndGet();
            return null;
        }, retries::incrementAndGet, delays::add));
        assertEquals(4, attempts.get());
        assertEquals(3, retries.get());
        assertEquals(List.of(80L, 250L, 750L), delays);
    }

    @Test public void persistentLookupErrorPropagates() {
        IllegalArgumentException cause = new IllegalArgumentException();
        assertSame(cause, assertThrows(IllegalArgumentException.class, () ->
                HostOptionRead.read(() -> { throw cause; }, retries::incrementAndGet, delays::add)));
        assertEquals(3, retries.get());
    }

    @Test public void explicitlyDisabledAndPermissionDeniedAreFinal() throws Exception {
        assertEquals(Boolean.FALSE, HostOptionRead.read(() -> false, retries::incrementAndGet, delays::add));
        assertThrows(SecurityException.class, () -> HostOptionRead.read(() -> {
            throw new SecurityException();
        }, retries::incrementAndGet, delays::add));
        assertEquals(0, retries.get());
        assertTrue(delays.isEmpty());
    }

    @Test public void cancellationStopsBeforeAnotherProviderCall() {
        assertThrows(InterruptedException.class, () -> HostOptionRead.read(() -> {
            attempts.incrementAndGet();
            return null;
        }, retries::incrementAndGet, ms -> { throw new InterruptedException(); }));
        assertEquals(1, attempts.get());
    }
}
