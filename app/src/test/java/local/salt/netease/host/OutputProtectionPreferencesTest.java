package local.salt.netease.host;

import static org.junit.Assert.*;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OutputProtectionPreferencesTest {
    @Test public void offByDefaultAndIndependentOfSidebarExperiment() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("output_stall_experiment", Context.MODE_PRIVATE).edit().clear().commit();
        assertFalse(OutputProtectionPreferences.requested(context));
        assertTrue(OutputProtectionPreferences.setRequested(context, true));
        assertTrue(OutputProtectionPreferences.requested(context));
        assertTrue(OutputProtectionPreferences.setRequested(context, false));
        assertFalse(OutputProtectionPreferences.requested(context));
        assertNotEquals(NativeSidebarPreferences.READ_METHOD, OutputProtectionPreferences.READ_METHOD);
    }
}
