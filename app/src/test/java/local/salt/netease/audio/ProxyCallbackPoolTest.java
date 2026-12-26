package local.salt.netease.audio;

import android.os.Handler;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ProxyCallbackPoolTest {
    @Test public void adjacentDescriptorsGetDifferentLanesAndPoolRemainsBounded() {
        ProxyCallbackPool pool = new ProxyCallbackPool();
        try {
            Handler first = pool.next();
            Handler second = pool.next();
            assertNotSame(first.getLooper(), second.getLooper());
            for (int i = 0; i < 30; i++) {
                assertSame(i % 2 == 0 ? first : second, pool.next());
            }
        } finally {
            pool.close();
        }
        try {
            pool.next();
            fail("Closed callback pool must not create new threads");
        } catch (IllegalStateException expected) { }
        pool.close();
    }
}
