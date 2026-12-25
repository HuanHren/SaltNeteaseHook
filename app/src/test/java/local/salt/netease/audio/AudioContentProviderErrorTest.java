package local.salt.netease.audio;

import static org.junit.Assert.*;

import java.io.FileNotFoundException;
import java.io.IOException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AudioContentProviderErrorTest {
    @Test
    public void providerOpenAndInspectionErrorsNeverExposeUrlOrOriginalCause() {
        String privateDetail = "https://fixture.invalid/audio?token=synthetic-cookie";
        IOException original = new IOException(privateDetail, new HttpStatusException(403, privateDetail));
        FileNotFoundException open = AudioContentProvider.safeOpenFailure(original);
        IllegalStateException query = AudioContentProvider.safeInspectionFailure(original);
        assertNull(open.getCause());
        assertNull(query.getCause());
        assertTrue(open.getMessage().contains("HTTP 403"));
        assertTrue(query.getMessage().contains("HTTP 403"));
        assertFalse(open.getMessage().contains(privateDetail));
        assertFalse(query.getMessage().contains(privateDetail));
        assertFalse(open.getMessage().contains("synthetic-cookie"));
        assertFalse(query.getMessage().contains("synthetic-cookie"));
    }
}
