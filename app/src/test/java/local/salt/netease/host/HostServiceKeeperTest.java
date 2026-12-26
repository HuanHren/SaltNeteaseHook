package local.salt.netease.host;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HostServiceKeeperTest {
    @Before
    public void setUp() {
        HostObservationRegistry.beginHostInitialization(true);
    }

    @After
    public void tearDown() {
        HostServiceKeeper.disconnect();
    }

    @Test
    public void ordinaryActivityLifecycleDoesNotCreateANewMusicServiceBinding() {
        TestContext context = new TestContext();
        HostServiceKeeper.rearmExisting();
        assertEquals(0, context.bindAttempts);
        HostServiceKeeper.request(context);
        assertEquals(1, context.bindAttempts);
        HostServiceKeeper.rearmExisting();
        assertEquals(1, context.bindAttempts);
        HostServiceKeeper.disconnect();
        HostServiceKeeper.rearmExisting();
        assertEquals(1, context.bindAttempts);
    }

    @Test
    public void hostBindingSurvivesUiLossAndReconnectsWithoutStartService() {
        TestContext context = new TestContext();
        HostServiceKeeper.connect(context);

        assertEquals(1, context.bindAttempts);
        assertEquals(new ComponentName("com.salt.music", "com.salt.music.service.MusicService"),
                context.intents.get(0).getComponent());
        ServiceConnection connection = context.connections.get(0);
        ComponentName service = context.intents.get(0).getComponent();
        connection.onServiceConnected(service, new Binder());
        assertTrue(HostObservationRegistry.isServiceReady());

        HostServiceKeeper.request(context);
        assertEquals(1, context.bindAttempts);

        connection.onServiceDisconnected(service);
        assertFalse(HostObservationRegistry.isServiceReady());
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertEquals(1, context.bindAttempts);
        assertEquals(0, context.unbindAttempts);
        connection.onServiceConnected(service, new Binder());
        assertTrue(HostObservationRegistry.isServiceReady());

        connection.onBindingDied(service);
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertEquals(2, context.bindAttempts);
        assertEquals(1, context.unbindAttempts);
        context.connections.get(1).onServiceConnected(service, new Binder());
        assertTrue(HostObservationRegistry.isServiceReady());
        HostServiceKeeper.disconnect();
        assertEquals(2, context.unbindAttempts);
        assertFalse(HostObservationRegistry.isServiceReady());
    }

    private static final class TestContext extends ContextWrapper {
        final List<ServiceConnection> connections = new ArrayList<>();
        final List<Intent> intents = new ArrayList<>();
        int bindAttempts;
        int unbindAttempts;

        TestContext() {
            super(RuntimeEnvironment.getApplication());
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection connection, int flags) {
            bindAttempts++;
            intents.add(service);
            connections.add(connection);
            return true;
        }

        @Override
        public void unbindService(ServiceConnection connection) {
            unbindAttempts++;
        }
    }
}
