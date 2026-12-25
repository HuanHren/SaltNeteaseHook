package local.salt.netease.handoff;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import de.robv.android.xposed.XposedBridge;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import local.salt.netease.host.SaltPlayer1300Adapter;
import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.QueueSnapshot;

/** Host-process registration point. Manifest IO runs only on Binder worker threads. */
public final class HostBridgeConnector implements ServiceConnection {
    private static final String TAG = "SaltNeteaseHandoff";
    private static HostBridgeConnector instance;

    private final Context context;
    private final ActivePlaybackPriority playbackPriority;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ReconnectBackoff reconnectBackoff = new ReconnectBackoff();
    private IBinder.DeathRecipient serviceDeathRecipient;
    private final ServiceBindingState<IBinder> connection = new ServiceBindingState<>();
    private final Runnable retryBind = new Runnable() {
        @Override
        public void run() {
            synchronized (HostBridgeConnector.this) {
                retryScheduled = false;
                bind();
            }
        }
    };

    private SaltPlayer1300Adapter adapter;
    private HostCommand command;
    private volatile IHandoffService service;
    private boolean retryScheduled;
    private boolean closed;

    private HostBridgeConnector(Context context) {
        this.context = context.getApplicationContext();
        this.playbackPriority = new ActivePlaybackPriority(
                new ImportantPlaybackBinding(this.context, HostBridgeConnector::logInfo));
        this.adapter = new SaltPlayer1300Adapter(this.context);
        this.command = new HostCommand(adapter);
    }

    public static synchronized void connect(Context context) {
        if (instance == null) {
            instance = new HostBridgeConnector(context);
        }
        instance.rearm();
    }

    private synchronized void rearm() {
        reconnectBackoff.reset();
        if (service == null && connection.canBind()) bind();
    }

    private synchronized void bind() {
        if (closed || service != null || !connection.canBind()) {
            return;
        }
        Intent intent = new Intent().setClassName(HandoffContract.MODULE_PACKAGE,
                HandoffService.class.getName());
        try {
            boolean bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
            connection.markBound(bound);
            logInfo("HandoffService bind requested=" + bound);
            if (!bound) {
                scheduleRebind();
            }
        } catch (Exception error) {
            connection.markBound(false);
            logInfo("HandoffService bind failed: " + error.getClass().getSimpleName());
            logError(error);
            scheduleRebind();
        }
    }

    private void scheduleRebind() {
        if (closed || retryScheduled || service != null) {
            return;
        }
        long delay = reconnectBackoff.nextDelay();
        if (delay < 0L) {
            logInfo("HandoffService reconnect paused; waiting for host lifecycle");
            return;
        }
        retryScheduled = true;
        logInfo("HandoffService reconnect scheduled in " + delay + " ms");
        mainHandler.postDelayed(retryBind, delay);
    }

    private void cancelRebind() {
        retryScheduled = false;
        mainHandler.removeCallbacks(retryBind);
    }

    public static synchronized void disconnect() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    @Override
    public synchronized void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed || connection.canBind() || connection.current() == binder) return;
        // A replacement may arrive without the earlier Binder-death callback.
        clearConnected(connection.current());
        if (!connection.connect(binder)) return;
        final IBinder.DeathRecipient recipient = () ->
                mainHandler.post(() -> onServiceBinderDied(binder));
        try {
            service = IHandoffService.Stub.asInterface(binder);
            serviceDeathRecipient = recipient;
            binder.linkToDeath(recipient, 0);
            service.registerHost(command);
            cancelRebind();
            reconnectBackoff.reset();
            logInfo("HandoffService host registered");
        } catch (Exception error) {
            logInfo("Host registration failed: " + error.getClass().getSimpleName());
            logError(error);
            handleTerminalDisconnect();
        }
    }

    @Override
    public synchronized void onServiceDisconnected(ComponentName name) {
        // The framework binding is still active and will reconnect on its own.
        clearConnected(connection.current());
    }

    @Override
    public synchronized void onBindingDied(ComponentName name) {
        handleTerminalDisconnect();
    }

    @Override
    public synchronized void onNullBinding(ComponentName name) {
        handleTerminalDisconnect();
    }

    private synchronized void onServiceBinderDied(IBinder deadBinder) {
        if (!closed) clearConnected(deadBinder);
    }

    private void clearConnected(IBinder expected) {
        if (!connection.disconnect(expected)) return;
        unlinkServiceDeath(expected);
        service = null;
        playbackPriority.releaseOwner(command);
        adapter.close(); // Does not stop native playback or replay a queue.
        adapter = new SaltPlayer1300Adapter(context);
        command = new HostCommand(adapter);
    }

    private void handleTerminalDisconnect() {
        if (closed) return;
        clearConnected(connection.current());
        unbindQuietly();
        scheduleRebind();
    }

    private synchronized void close() {
        closed = true;
        cancelRebind();
        IBinder binder = connection.current();
        unlinkServiceDeath(binder);
        playbackPriority.releaseOwner(command);
        adapter.close();
        service = null;
        unbindQuietly();
    }

    private void unlinkServiceDeath(IBinder binder) {
        IBinder.DeathRecipient recipient = serviceDeathRecipient;
        serviceDeathRecipient = null;
        if (binder != null && recipient != null) {
            try { binder.unlinkToDeath(recipient, 0); } catch (Exception ignored) {}
        }
    }

    private void unbindQuietly() {
        if (!connection.takeBinding()) return;
        try { context.unbindService(this); } catch (Exception ignored) {}
    }

    private static void logInfo(String message) {
        try {
            XposedBridge.log("SaltNeteaseHook: " + message);
        } catch (Throwable ignored) {
            // Local JVM tests do not include the Xposed runtime; Android Log remains useful there.
            Log.i(TAG, message);
        }
    }

    private static void logError(Throwable error) {
        // Transport exceptions may carry URI/query credentials. Log only the class,
        // consistently with the module-side handoff logging, never stack/cause/message.
        String type = error.getClass().getSimpleName();
        try {
            XposedBridge.log("SaltNeteaseHook: Host bridge error: " + type);
        } catch (Throwable ignored) {
            Log.w(TAG, "Host bridge error: " + type);
        }
    }

    private synchronized void beginPriority(HostCommand owner, QueueSnapshot snapshot) {
        if (!closed && command == owner && service != null) {
            playbackPriority.begin(owner, snapshot);
        }
    }

    private final class HostCommand extends IHostCommand.Stub {
        private final SaltPlayer1300Adapter adapter;
        HostCommand(SaltPlayer1300Adapter adapter) { this.adapter = adapter; }
        @Override
        public int capabilities() {
            HostCapabilities capabilities = adapter.getCapabilities();
            int value = 0;
            if (capabilities.hasQueueSubmission()) value |= HandoffContract.CAP_QUEUE;
            if (capabilities.hasExplicitStartIndex()) value |= HandoffContract.CAP_START_INDEX;
            if (capabilities.hasQueueObservation()) value |= HandoffContract.CAP_QUEUE_OBSERVER;
            if (capabilities.hasPlaybackObservation()) value |= HandoffContract.CAP_PLAYBACK_OBSERVER;
            return value;
        }

        @Override
        public void submit(String manifestUri, IHostCallback callback) {
            QueueSnapshot snapshot = readManifest(manifestUri);
            mainHandler.post(() -> beginPriority(this, snapshot));
            adapter.submit(snapshot, new CallbackBridge(this, callback));
        }

        @Override
        public void cancel(String requestId) {
            mainHandler.post(() -> playbackPriority.cancel(this, requestId));
            adapter.cancel(requestId);
        }

        @Override
        public void toggle() {
            adapter.toggle();
        }

        @Override
        public void next() {
            adapter.next();
        }

        @Override
        public void previous() {
            adapter.previous();
        }

        @Override
        public void pause() {
            adapter.pause();
        }

        @Override
        public void setQueueMode(int mode) {
            adapter.setQueueMode(mode);
        }

        @Override
        public void close() {
            mainHandler.post(() -> playbackPriority.releaseOwner(this));
            adapter.close();
        }
    }

    private QueueSnapshot readManifest(String uri) {
        try (InputStream input = context.getContentResolver().openInputStream(android.net.Uri.parse(uri));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) {
                throw new IOException("Queue manifest cannot be opened");
            }
            byte[] buffer = new byte[16 * 1024];
            int count;
            int total = 0;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > 32 * 1024 * 1024) {
                    throw new IOException("Queue manifest is too large");
                }
                output.write(buffer, 0, count);
            }
            return QueueManifestCodec.read(output.toString(StandardCharsets.UTF_8.name()));
        } catch (Exception error) {
            throw new IllegalStateException("Unable to read queue manifest", error);
        }
    }

    private final class CallbackBridge implements local.salt.netease.playback.HostAdapter.Callback {
        private final HostCommand owner;
        private final IHostCallback callback;

        CallbackBridge(HostCommand owner, IHostCallback callback) {
            this.owner = owner;
            this.callback = callback;
        }

        @Override
        public void onReceipt(PlaybackReceipt receipt) {
            playbackPriority.observe(owner, receipt);
            try {
                callback.onReceipt(receipt.getRequestId(), receipt.getQueueId(), receipt.getRevision(),
                        receipt.getEntryId(), receipt.getSequence(), receipt.getState().ordinal(),
                        receipt.getPositionMs(), receipt.getReason());
            } catch (Exception ignored) {
                // A dead client cannot change host playback state.
            }
        }
    }
}
