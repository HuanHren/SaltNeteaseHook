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
public class NativeSidebarPreferencesTest {
    @Test public void defaultsOffExplicitlyEnablesAndCanDisableWithoutHost() {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("native_sidebar_experiment", Context.MODE_PRIVATE).edit().clear().commit();
        assertFalse(NativeSidebarPreferences.requested(context));
        assertTrue(NativeSidebarPreferences.setRequested(context, true));
        assertTrue(NativeSidebarPreferences.requested(context));
        assertTrue(NativeSidebarPreferences.setRequested(context, false));
        assertFalse(NativeSidebarPreferences.requested(context));
    }
}
