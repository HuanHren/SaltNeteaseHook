package local.salt.netease.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

public class PlaybackDiagnosticsTest {
    @Before
    public void setUp() {
        PlaybackDiagnostics.clearForTests();
        PlaybackDiagnostics.configureProcess("test.process");
    }

    @Test
    public void reportContainsStagesProcessThreadAndRedactsSensitiveValues() {
        PlaybackDiagnostics.success("request-1", "entry-1",
                PlaybackDiagnostics.Stage.PLAY_REQUEST_CREATED, 3L, "queue=2");
        PlaybackDiagnostics.failure("request-1", "entry-1",
                PlaybackDiagnostics.Stage.AUDIO_RESOLVED, 8L,
                new IllegalStateException("failed https://example.com/audio?token=secret"));

        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("PLAY_REQUEST_CREATED SUCCESS"));
        assertTrue(report.contains("AUDIO_RESOLVED FAILED"));
        assertTrue(report.contains("process=test.process"));
        assertTrue(report.contains("thread="));
        assertTrue(report.contains("<redacted-uri>"));
        assertFalse(report.contains("example.com"));
        assertFalse(report.contains("secret"));
    }

    @Test
    public void ringIsBoundedAndNewestEvidenceIsRetained() {
        for (int index = 0; index < 200; index++) {
            PlaybackDiagnostics.success("request-" + index, null,
                    PlaybackDiagnostics.Stage.CAPABILITIES_CHECKED, 0L, "index=" + index);
        }
        String report = PlaybackDiagnostics.report();
        assertEquals(192, PlaybackDiagnostics.eventCount());
        assertTrue(report.contains("request=request-199"));
        assertFalse(report.contains("request=request-0 entry="));
    }
}
