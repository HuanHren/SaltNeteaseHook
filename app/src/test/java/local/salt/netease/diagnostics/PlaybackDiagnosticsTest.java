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
        PlaybackDiagnostics.configureProcess("local.salt.netease");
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
        assertTrue(report.contains("process=module"));
        assertTrue(report.contains("thread="));
        assertTrue(report.contains("errorType=IllegalStateException"));
        assertTrue(report.contains("detail=queue=2"));
        assertFalse(report.contains("example.com"));
        assertFalse(report.contains("secret"));
    }

    @Test
    public void reportNeverIncludesRawIdentifiersThrowableOrUntrustedText() {
        PlaybackDiagnostics.configureProcess("account=987654321");
        PlaybackDiagnostics.record("content://auth/raw-signature", "account-entry-987654321",
                PlaybackDiagnostics.Stage.AUDIO_RANGE_READ, PlaybackDiagnostics.Outcome.FAILED, 12L,
                "onRead offset=1024 count=4096 error=HttpStatusException http=403 content://auth/raw-signature"
                        + " Cookie=MUSIC_U=hidden-token authorization: Bearer hidden-bearer account=987654321",
                new SecurityException("raw-message https://secret/path"));
        PlaybackDiagnostics.success("content://auth/raw-signature", "account-entry-987654321",
                PlaybackDiagnostics.Stage.ARTWORK_DELIVERY, 8L,
                "artwork=WAIT_TIMEOUT");
        PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ,
                PlaybackDiagnostics.Outcome.FAILED, 0L, "Authorized audio open failed: HttpStatusException HTTP 403", null);
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("operation=open error=HttpStatusException http=403"));
        assertTrue(report.contains("offset=1024 count=4096 error=HttpStatusException http=403"));
        assertTrue(report.contains("artwork=WAIT_TIMEOUT"));
        assertTrue(report.contains("errorType=SecurityException"));
        for (String secret : new String[] {"content://", "https://", "raw-signature", "987654321",
                "hidden-token", "hidden-bearer", "Cookie", "authorization", "raw-message", "account-entry"}) {
            assertFalse(secret, report.contains(secret));
        }
    }

    @Test
    public void reportShowsProviderLifecycleAndSampledReadWithoutUris() {
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY, 1L,
                "state=opened mode=proxy content://private/secret");
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ, 2L,
                "onRead offset=4096 requested=1024 count=1024 http=206");
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.PROVIDER_READY, 0L,
                "state=released mode=proxy");
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("state=opened mode=proxy"));
        assertTrue(report.contains("onRead offset=4096 requested=1024 count=1024 http=206"));
        assertTrue(report.contains("state=released mode=proxy"));
        assertFalse(report.contains("content://"));
    }

    @Test
    public void safeArtworkReasonTagsSurviveCopyWithoutLeakingIdentifiers() {
        for (String reason : new String[] {"NO_ACTIVE_QUEUE", "ENTRY_NOT_CURRENT",
                "SESSION_OR_REQUEST_MISMATCH", "CACHE_HIT", "COOLDOWN", "LATE_READY"}) {
            PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.ARTWORK_DELIVERY, 1L,
                    "artwork=" + reason + " url=content://private/secret cookie=hidden");
            assertTrue(PlaybackDiagnostics.report().contains("artwork=" + reason));
        }
        String report = PlaybackDiagnostics.report();
        assertFalse(report.contains("content://"));
        assertFalse(report.contains("hidden"));
    }

    @Test
    public void hostAndProviderEvidencePreservesOnlyTypedImportanceAndOutputFields() {
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.HOST_OUTPUT_OBSERVED, 0L,
                "queueMatches=true controllerPlaying=true outputActive=false buffering=false "
                        + "playbackAvailable=true positionMs=12345 processImportance=125 "
                        + "unknown=secret raw=content://private/source");
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ, 2L,
                "fd=fd-1 phase=end onRead offset=0 requested=1024 count=1024 processImportance=400");
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ, 0L,
                "processImportance=999999999 hidden=secret processImportance=private");
        String report = PlaybackDiagnostics.report();
        assertTrue(report.contains("queueMatches=true controllerPlaying=true outputActive=false buffering=false "
                + "playbackAvailable=true positionMs=12345 processImportance=125"));
        assertTrue(report.contains("count=1024 processImportance=400"));
        assertFalse(report.contains("secret"));
        assertFalse(report.contains("content://"));
        assertFalse(report.contains("processImportance=999999999"));
        assertFalse(report.contains("processImportance=private"));
    }

    @Test
    public void ringIsBoundedAndNewestEvidenceIsRetained() {
        for (int index = 0; index < 200; index++) {
            PlaybackDiagnostics.success("request-" + index, null,
                    PlaybackDiagnostics.Stage.CAPABILITIES_CHECKED, 0L, "index=" + index);
        }
        String report = PlaybackDiagnostics.report();
        assertEquals(192, PlaybackDiagnostics.eventCount());
        assertTrue(report.contains("request=request-200"));
        assertFalse(report.contains("request=request-0 entry="));
    }
}
