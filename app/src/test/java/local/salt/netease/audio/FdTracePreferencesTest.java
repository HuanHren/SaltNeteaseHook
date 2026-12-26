package local.salt.netease.audio;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FdTracePreferencesTest {
    @Test public void defaultOffAndDisableRotatesEphemeralKey() {
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(FdTracePreferences.setRequested(context, false));
        assertFalse(FdTracePreferences.requested(context));
        assertNull(FdTracePreferences.readConfig(context).getByteArray(FdTracePreferences.KEY));
        assertTrue(FdTracePreferences.setRequested(context, true));
        byte[] first = FdTracePreferences.readConfig(context).getByteArray(FdTracePreferences.KEY);
        assertNotNull(first);
        assertEquals(32, first.length);
        assertArrayEquals(first, FdTracePreferences.readConfig(context).getByteArray(FdTracePreferences.KEY));
        assertTrue(FdTracePreferences.setRequested(context, false));
        assertNull(FdTracePreferences.readConfig(context).getByteArray(FdTracePreferences.KEY));
        assertTrue(FdTracePreferences.setRequested(context, true));
        assertFalse(java.util.Arrays.equals(first, FdTracePreferences.readConfig(context).getByteArray(FdTracePreferences.KEY)));
        assertTrue(FdTracePreferences.setRequested(context, false));
    }
}
