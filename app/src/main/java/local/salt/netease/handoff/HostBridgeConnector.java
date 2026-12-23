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
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ReconnectBackoff reconnectBackoff = new ReconnectBackoff();
    private final IBinder.DeathRecipient serviceDeathRecipient = this::onServiceBinderDied;
    private final Runnable retryBind = new Runnable() {
        @Override
        public void run() {
            retryScheduled = false;
            bind();
        }
    };

    private SaltPlayer1300Adapter adapter;
    private IHandoffService service;
    /** True from a successful bindService until disconnect/unbind, including while connected. */
    private boolean binding;
    private boolean retryScheduled;
    private boolean closed;

    private HostBridgeConnector(Context context) {
        this.context = context.getApplicationContext();
        this.adapter = new SaltPlayer1300Adapter(this.context);
    }

    public static synchronized void connect(Context context) {
        if (instance == null) {
            instance = new HostBridgeConnector(context);
        }
        instance.reconnectBackoff.reset();
        if (instance.service == null && !instance.binding) {
            instance.bind();
        }
    }

    private void bind() {
        if (closed || service != null || binding) {
            return;
        }
        Intent intent = new Intent().setClassName(HandoffContract.MODULE_PACKAGE,
                HandoffService.class.getName());
        try {
            binding = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
            logInfo("HandoffService bind requested=" + binding);
            if (!binding) {
                scheduleRebind();
            }
        } catch (Exception error) {
            binding = false;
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
    public void onServiceConnected(ComponentName name, IBinder binder) {
        try {
            service = IHandoffService.Stub.asInterface(binder);
            binder.linkToDeath(serviceDeathRecipient, 0);
            service.registerHost(new HostCommand());
            cancelRebind();
            reconnectBackoff.reset();
            logInfo("HandoffService host registered");
        } catch (Exception error) {
            unlinkServiceDeath();
            service = null;
            logInfo("Host registration failed: " + error.getClass().getSimpleName());
            logError(error);
            unbindQuietly();
            scheduleRebind();
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        handleDisconnect(false);
    }

    @Override
    public void onBindingDied(ComponentName name) {
        handleDisconnect(true);
    }

    @Override
    public void onNullBinding(ComponentName name) {
        handleDisconnect(true);
    }

    private void onServiceBinderDied() {
        mainHandler.post(() -> handleDisconnect(true));
    }

    private void handleDisconnect(boolean unbind) {
        if (closed) {
            return;
        }
        unlinkServiceDeath();
        service = null;
        if (unbind) {
            unbindQuietly();
        } else {
            // Android has already torn down this connection; do not unbind it a second time.
            binding = false;
        }
        adapter.close();
        adapter = new SaltPlayer1300Adapter(context);
        bind();
    }

    private void close() {
        closed = true;
        cancelRebind();
        unlinkServiceDeath();
        adapter.close();
        service = null;
        unbindQuietly();
    }

    private void unlinkServiceDeath() {
        if (service == null) {
            return;
        }
        try {
            service.asBinder().unlinkToDeath(serviceDeathRecipient, 0);
        } catch (Exception ignored) {
        }
    }

    private void unbindQuietly() {
        if (!binding) {
            return;
        }
        binding = false;
        try {
            context.unbindService(this);
        } catch (Exception ignored) {
        }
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
        try {
            XposedBridge.log(error);
        } catch (Throwable ignored) {
            Log.w(TAG, "Host bridge error: " + error.getClass().getSimpleName());
        }
    }

    private final class HostCommand extends IHostCommand.Stub {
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
            adapter.submit(snapshot, new CallbackBridge(callback));
        }

        @Override
        public void cancel(String requestId) {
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

    private static final class CallbackBridge implements local.salt.netease.playback.HostAdapter.Callback {
        private final IHostCallback callback;

        CallbackBridge(IHostCallback callback) {
            this.callback = callback;
        }

        @Override
        public void onReceipt(PlaybackReceipt receipt) {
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
