package local.salt.netease.audio;

import local.salt.netease.diagnostics.PlaybackDiagnostics;
import org.junit.Before;
import org.junit.Test;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class ProxyReadEvidenceTest {
    @Before public void reset() { PlaybackDiagnostics.clearForTests(); }
    @Test public void reportsSampledBeginBeforeCompletionAndMeasuresLatency() {
        AtomicLong now = new AtomicLong(0L);
        ProxyReadEvidence monitor = new ProxyReadEvidence(now::get);
        ProxyReadEvidence.Read first = monitor.begin(4096, 2048);
        String start = PlaybackDiagnostics.report();
        assertTrue(start.contains("phase=begin"));
        assertTrue(start.contains("fd=fd-"));
        assertTrue(start.contains("offset=4096 requested=2048"));
        assertFalse(start.contains("phase=end"));
        now.set(123_000_000);
        monitor.end(first, 2048);
        String end = PlaybackDiagnostics.report();
        assertTrue(end.contains("phase=end"));
        assertTrue(end.contains("durationMs=123"));
        assertTrue(end.contains("count=2048"));
    }
    @Test public void fastUnsampledReadIsQuietButSlowCompletionAndFailureAreVisible() {
        AtomicLong now = new AtomicLong(0);
        ProxyReadEvidence monitor = new ProxyReadEvidence(now::get);
        monitor.end(monitor.begin(0, 8), 8);
        now.set(100_000_000);
        monitor.end(monitor.begin(8, 8), 8);
        assertEquals(2, PlaybackDiagnostics.eventCount());
        ProxyReadEvidence.Read slow = monitor.begin(16, 8);
        now.set(2_100_000_000);
        monitor.end(slow, 8);
        assertTrue(PlaybackDiagnostics.report().contains("durationMs=2000"));
        ProxyReadEvidence.Read failed = monitor.begin(24, 8);
        monitor.fail(failed, "SocketTimeoutException", 0);
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("phase=fail"));
        assertTrue(report.contains("error=SocketTimeoutException"));
        assertEquals(4, PlaybackDiagnostics.eventCount());
    }
    @Test public void samplesCurrentImportanceOnlyForRetainedEvidence() {
        AtomicLong now = new AtomicLong(0);
        java.util.concurrent.atomic.AtomicInteger importance = new java.util.concurrent.atomic.AtomicInteger(125);
        java.util.concurrent.atomic.AtomicInteger samples = new java.util.concurrent.atomic.AtomicInteger();
        ProxyReadEvidence monitor = new ProxyReadEvidence(now::get, () -> {
            samples.incrementAndGet();
            return importance.get();
        });
        ProxyReadEvidence.Read first = monitor.begin(0, 8);
        importance.set(400);
        now.set(100_000_000);
        monitor.end(first, 8);
        monitor.end(monitor.begin(8, 8), 8);
        assertEquals(2, samples.get());
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("phase=begin onRead offset=0 requested=8 processImportance=125"));
        assertTrue(report.contains("phase=end onRead offset=0 requested=8 count=8 processImportance=400"));
    }

    @Test public void twoDescriptorsHaveDistinctAnonymousAliases() {
        AtomicLong now = new AtomicLong(0);
        ProxyReadEvidence first = new ProxyReadEvidence(now::get);
        ProxyReadEvidence second = new ProxyReadEvidence(now::get);
        assertNotEquals(first.id(), second.id());
        first.begin(0, 8);
        second.begin(0, 8);
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("fd=" + first.id()));
        assertTrue(report.contains("fd=" + second.id()));
        assertEquals(2, PlaybackDiagnostics.eventCount());
    }
}
