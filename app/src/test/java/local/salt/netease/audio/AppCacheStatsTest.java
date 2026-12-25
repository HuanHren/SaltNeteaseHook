package local.salt.netease.audio;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.assertEquals;

public class AppCacheStatsTest {
    @Test public void actualSystemCacheIsNotTheAuthorizedAudioSubset() {
        assertEquals(140_000_000L, AppCacheStats.read(() -> 140_000_000L));
    }

    @Test public void deniedOrUnavailableSystemCacheIsUnknownNotZero() {
        assertEquals(-1L, AppCacheStats.read(() -> { throw new SecurityException(); }));
        assertEquals(-1L, AppCacheStats.read(() -> { throw new IOException(); }));
        assertEquals(-1L, AppCacheStats.read(() -> -11L));
        assertEquals(0L, AppCacheStats.read(() -> 0L));
    }

    @Test public void independentSnapshotKeepsSystemCacheAndAudioSubsetSeparate() {
        ManagedCacheStatus status = new ManagedCacheStatus(ManagedCacheDirectory.Location.INTERNAL,
                ManagedCacheDirectory.Location.INTERNAL, "/cache/authorized_audio", "/cache/authorized_audio",
                null, 0L, 0L, false, null, 140_000_000L);
        assertEquals(0L, status.currentBytes);
        assertEquals(0L, status.otherBytes);
        assertEquals(140_000_000L, status.systemCacheBytes);
    }
}
