package local.salt.netease.handoff;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ImportantPlaybackBindingTest {
    private static final class FakeContext extends ContextWrapper {
        int count, unbinds, flags;
        boolean allowed = true;
        ServiceConnection last;
        Intent intent;
        FakeContext() { super(RuntimeEnvironment.getApplication()); }
        @Override public boolean bindService(Intent service, ServiceConnection connection, int flags) {
            this.intent = service;
            this.flags = flags;
            last = connection;
            count++;
            return allowed;
        }
        @Override public void unbindService(ServiceConnection connection) {
            assertSame(last, connection);
            unbinds++;
        }
    }

    @Test public void priorityBindingIsExplicitIdempotentAndReleasedOnce() {
        FakeContext context = new FakeContext();
        ImportantPlaybackBinding binding = new ImportantPlaybackBinding(context, detail -> {});
        assertTrue(binding.acquire());
        assertTrue(binding.acquire());
        assertEquals(1, context.count);
        assertEquals(Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT, context.flags);
        assertEquals(new ComponentName(HandoffContract.MODULE_PACKAGE, HandoffService.class.getName()),
                context.intent.getComponent());
        context.last.onServiceDisconnected(context.intent.getComponent());
        assertEquals(1, context.count);
        assertEquals(0, context.unbinds);
        binding.release();
        binding.release();
        assertEquals(1, context.unbinds);
    }

    @Test public void deniedAndTerminalBindingsDoNotRetryOnTheirOwn() {
        FakeContext context = new FakeContext();
        ImportantPlaybackBinding binding = new ImportantPlaybackBinding(context, detail -> {});
        context.allowed = false;
        assertFalse(binding.acquire());
        binding.release();
        assertEquals(0, context.unbinds);
        context.allowed = true;
        assertTrue(binding.acquire());
        context.last.onBindingDied(context.intent.getComponent());
        assertEquals(2, context.count);
        assertEquals(1, context.unbinds);
        binding.release();
        assertEquals(1, context.unbinds);
    }
}
