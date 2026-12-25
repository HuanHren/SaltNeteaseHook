package local.salt.netease.host;

import static org.junit.Assert.*;
import org.junit.Test;

public class SaltHostContractTest {
    @Test public void selectsOnlyExactSupportedVersionCodes() {
        assertNotNull(SaltHostContract.forVersion(2026122201L));
        assertNotNull(SaltHostContract.forVersion(2026122401L));
        assertNull(SaltHostContract.forVersion(2026122402L));
        assertNull(SaltHostContract.forVersion(0L));
    }
    @Test public void newVersionUsesRawDexIdentifiersNotOldProfile() {
        SaltHostContract old = SaltHostContract.forVersion(2026122201L);
        SaltHostContract newer = SaltHostContract.forVersion(2026122401L);
        assertEquals("androidx.media3.uk3", old.QUEUE_CLASS);
        assertEquals("androidx.media3.ao3", newer.QUEUE_CLASS);
        assertEquals("androidx.media3.mo3", newer.QUEUE_STATE_CLASS);
        assertEquals("androidx.media3.do3", newer.QUEUE_ITEM_CLASS);
        assertEquals("androidx.media3.in3", newer.QUEUE_MODE_CLASS);
        assertEquals("androidx.media3.ri2", newer.MEDIA_SESSION_CLASS);
        assertEquals("androidx.media3.ml4", newer.OUTPUT_CLASS);
        assertEquals("androidx.media3.xi2", newer.MEDIA_ACTIVITY_CLASS);
        assertEquals("androidx.media3.yi2", newer.MEDIA_SNAPSHOT_CLASS);
        assertEquals("androidx.media3.zv2", newer.PLAYBACK_MODE_CLASS);
        assertEquals("androidx.media3.\u0a8f", newer.SNAPSHOT_PARAMETER_CLASS);
        assertEquals("\u088d", newer.PLAYBACK_PUBLICATION);
        assertEquals("\u0863", newer.MEDIA_SESSION_PUBLICATION);
        assertEquals("\u0792", newer.OUTPUT_ACTIVE);
        assertEquals("\u0865", newer.SUBMIT_QUEUE);
        assertEquals("\u0528", newer.MEDIA_POSITION);
        assertTrue(newer.PLAYBACK_PUBLICATION.length()==1);
    }
    @Test public void nativeMetadataAbiIsExactAndNeverGuessedOnOldHost() {
        SaltHostContract old = SaltHostContract.forVersion(2026122201L);
        SaltHostContract newer = SaltHostContract.forVersion(2026122401L);
        assertFalse(old.hasNativeMetadataAbi());
        assertNull(old.METADATA_LYRIC_CLASS);
        assertTrue(newer.hasNativeMetadataAbi());
        assertEquals("com.salt.music.service.SongPicture", newer.METADATA_COVER_CLASS);
        assertEquals("decodeSongCover", newer.METADATA_COVER_DECODE);
        assertEquals("androidx.media3.hz0", newer.METADATA_LYRIC_CLASS);
        assertEquals("\u0529", newer.METADATA_LYRIC_READ);
        assertEquals("\u0528", newer.METADATA_LYRIC_PARSE);
        assertEquals("\u052a", newer.METADATA_LYRIC_DOCUMENT_FIELD);
        assertEquals("\u0528", newer.METADATA_LYRIC_LINES_FIELD);
    }
    @Test public void unsupportedHostNeverRetainsPreviousProfile() {
        HostObservationRegistry.beginHostInitialization(SaltHostContract.forVersion(2026122401L));
        try {
            assertEquals(2026122401L, HostObservationRegistry.getContract().versionCode);
            HostObservationRegistry.beginHostInitialization(SaltHostContract.forVersion(2026122402L));
            assertNull(HostObservationRegistry.getContract());
            assertFalse(HostObservationRegistry.isVersionSupported());
        } finally { HostObservationRegistry.beginHostInitialization(false); }
    }
}
