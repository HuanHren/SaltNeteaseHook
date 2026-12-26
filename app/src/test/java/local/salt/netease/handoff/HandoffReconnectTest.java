package local.salt.netease.handoff;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Looper;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import local.salt.netease.model.Song;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.playback.PlaybackState;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class HandoffReconnectTest {
    private final List<RemoteHostAdapter> adapters = new ArrayList<>();

    @After
    public void tearDown() {
        for (RemoteHostAdapter adapter : adapters) {
            adapter.close();
        }
        HostBridgeConnector.disconnect();
    }

    @Test
    public void remoteAdapterRetriesFalseBindAndDeliversPendingSnapshot() throws Exception {
        TestContext context = new TestContext(false, false, true);
        RemoteHostAdapter adapter = new RemoteHostAdapter(context);
        adapters.add(adapter);
        QueueSnapshot snapshot = snapshot();
        adapter.submit(snapshot, receipt -> {
        });

        // Constructor and submit each observe a rejected bind. The pending request is retained.
        assertEquals(2, context.bindAttempts);
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertEquals(3, context.bindAttempts);

        FakeHandoffService service = new FakeHandoffService();
        adapter.onServiceConnected(component(context), service);
        assertNotNull(service.submittedManifest);
        QueueSnapshot delivered = QueueManifestProvider.read(
                android.net.Uri.parse(service.submittedManifest));
        assertEquals(snapshot.getRequestId(), delivered.getRequestId());
        assertEquals(1, delivered.getEntries().size());
    }

    @Test
    public void connectedServiceWithoutHostEventuallyDeliversPendingSnapshot() throws Exception {
        TestContext context = new TestContext(true);
        RemoteHostAdapter adapter = new RemoteHostAdapter(context);
        adapters.add(adapter);
        FakeHandoffService service = new FakeHandoffService();
        service.rejectWithoutHost = 1;
        adapter.onServiceConnected(component(context), service);
        List<PlaybackState> states = new ArrayList<>();
        QueueSnapshot snapshot = snapshot();

        adapter.submit(snapshot, receipt -> states.add(receipt.getState()));
        assertNull(service.submittedManifest);
        assertTrue(states.isEmpty());

        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertNotNull(service.submittedManifest);
        assertEquals(snapshot.getRequestId(), QueueManifestProvider.read(
                android.net.Uri.parse(service.submittedManifest)).getRequestId());
        assertTrue(states.isEmpty());
    }

    @Test
    public void hostConnectorRegistersAgainAfterModuleServiceRestart() throws Exception {
        TestContext context = new TestContext(true, false, true);
        HostBridgeConnector.connect(context);
        FakeHandoffService beforeRestart = new FakeHandoffService();
        ServiceConnection connection = context.connections.get(0);
        connection.onServiceConnected(component(context), beforeRestart);
        assertNotNull(beforeRestart.registeredHost);

        // Android owns the initial binding while the service process is restarting.
        connection.onServiceDisconnected(component(context));
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertEquals(1, context.bindAttempts);
        assertEquals(0, context.unbindAttempts);

        FakeHandoffService afterRestart = new FakeHandoffService();
        connection.onServiceConnected(component(context), afterRestart);
        assertNotNull(afterRestart.registeredHost);
        IHostCommand registered = afterRestart.registeredHost;
        connection.onServiceConnected(component(context), afterRestart); // duplicate callback
        assertSame(registered, afterRestart.registeredHost);
        assertEquals(1, afterRestart.registrationCount);
        beforeRestart.registeredHost.close(); // old command is bound to its own retired adapter

        // Permanent invalidation: release the old binding once and use bounded retry.
        connection.onBindingDied(component(context));
        // The first delayed attempt is deliberately rejected by TestContext; the second
        // delayed task is posted from the first. Advance both documented backoff intervals.
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(
                ReconnectBackoff.INITIAL_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(2, context.bindAttempts);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(
                ReconnectBackoff.INITIAL_DELAY_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(3, context.bindAttempts);
        assertEquals(1, context.unbindAttempts);
        FakeHandoffService replacement = new FakeHandoffService();
        connection.onServiceConnected(component(context), replacement);
        assertNotNull(replacement.registeredHost);
        assertEquals(Arrays.asList(Context.BIND_AUTO_CREATE, Context.BIND_AUTO_CREATE,
                Context.BIND_AUTO_CREATE), context.bindingFlags);
    }

    @Test
    public void remoteTemporaryDisconnectDoesNotBindAgainOrReplayAcceptedQueue() throws Exception {
        TestContext context = new TestContext(true);
        RemoteHostAdapter adapter = new RemoteHostAdapter(context);
        adapters.add(adapter);
        FakeHandoffService initial = new FakeHandoffService();
        adapter.onServiceConnected(component(context), initial);
        adapter.submit(snapshot(), receipt -> {});
        assertNotNull(initial.submittedManifest);
        adapter.onServiceDisconnected(component(context));
        Shadows.shadowOf(Looper.getMainLooper()).runToEndOfTasks();
        assertEquals(1, context.bindAttempts);
        FakeHandoffService replacement = new FakeHandoffService();
        adapter.onServiceConnected(component(context), replacement);
        assertNull(replacement.submittedManifest);
        assertEquals(0, context.unbindAttempts);
    }

    private static ComponentName component(Context context) {
        return new ComponentName(context, HandoffService.class);
    }

    private static QueueSnapshot snapshot() throws Exception {
        QueueEntry entry = QueueEntry.resolved("entry", new Song(7L, "Song", "Artist", "Album",
                "", 1_000L, 0, true), "file:///fixture.mp3", 100L, null);
        PlaybackRequest request = new PlaybackRequest("request", "queue", 1L, 1L, "test",
                Collections.singletonList(entry), 0);
        return QueueSnapshot.prepare(request, Collections.singletonList(entry));
    }

    private static final class TestContext extends ContextWrapper {
        private final List<Boolean> bindResults;
        private final List<ServiceConnection> connections = new ArrayList<>();
        private final List<Integer> bindingFlags = new ArrayList<>();
        private int bindAttempts;
        private int unbindAttempts;

        TestContext(Boolean... bindResults) {
            super(RuntimeEnvironment.getApplication());
            this.bindResults = Arrays.asList(bindResults);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public boolean bindService(Intent service, ServiceConnection connection, int flags) {
            connections.add(connection);
            bindingFlags.add(flags);
            int index = Math.min(bindAttempts, bindResults.size() - 1);
            bindAttempts++;
            return bindResults.get(index);
        }

        @Override
        public void unbindService(ServiceConnection connection) {
            unbindAttempts++;
            // The test drives connection callbacks explicitly, as Android does across processes.
        }
    }

    private static final class FakeHandoffService extends IHandoffService.Stub {
        private IHostCommand registeredHost;
        private String submittedManifest;
        private int rejectWithoutHost;
        private int registrationCount;

        @Override
        public void registerHost(IHostCommand command) {
            registrationCount++;
            registeredHost = command;
        }

        @Override
        public void unregisterHost(IHostCommand command) {
            registeredHost = null;
        }

        @Override
        public int capabilities() {
            return 0;
        }

        @Override
        public void submit(String manifestUri, IHostCallback callback) {
            if (rejectWithoutHost > 0) {
                rejectWithoutHost--;
                throw new IllegalStateException(HandoffContract.HOST_NOT_CONNECTED);
            }
            submittedManifest = manifestUri;
        }

        @Override
        public void cancel(String requestId) {
        }

        @Override
        public void toggle() {
        }

        @Override
        public void next() {
        }

        @Override
        public void previous() {
        }

        @Override
        public void pause() {
        }

        @Override
        public void setQueueMode(int mode) {
        }

        @Override
        public void close() {
        }
    }
}
