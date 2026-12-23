package local.salt.netease;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Device-local pointer injection; avoids MIUI shell input-event filtering. */
@RunWith(AndroidJUnit4.class)
public final class BottomTapInstrumentationTest {
    @Test
    public void testTapMineChangesSelectedDestination() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent intent = new Intent("local.salt.netease.ui.BridgeActivity")
                .setClassName("local.salt.netease", "local.salt.netease.ui.BridgeActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("destination", "Discover");
        instrumentation.getTargetContext().startActivity(intent);
        Thread.sleep(3_000L);

        long downTime = SystemClock.uptimeMillis();
        instrumentation.sendPointerSync(MotionEvent.obtain(
                downTime, downTime, MotionEvent.ACTION_DOWN, 960.0f, 2520.0f, 0));
        instrumentation.sendPointerSync(MotionEvent.obtain(
                downTime, downTime + 80L, MotionEvent.ACTION_UP, 960.0f, 2520.0f, 0));
        Thread.sleep(1_000L);

        List<AccessibilityNodeInfo> nodes = instrumentation.getUiAutomation()
                .getRootInActiveWindow().findAccessibilityNodeInfosByText("我的");
        boolean selected = false;
        for (AccessibilityNodeInfo node : nodes) {
            selected |= node.isSelected();
        }
        org.junit.Assert.assertTrue("Mine was not selected after device-local pointer tap", selected);
    }
}
