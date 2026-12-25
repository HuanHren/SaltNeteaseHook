package local.salt.netease.handoff;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import local.salt.netease.playback.HostAdapter;
import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueSnapshot;

/** UI-process HostAdapter proxy. Disconnection never fabricates a queue or playback receipt. */
public final class RemoteHostAdapter implements HostAdapter, ServiceConnection {
    private static final String TAG = "SaltNeteaseHandoff";

    private final Context context;
    private IBinder.DeathRecipient deathRecipient;
    private final ServiceBindingState<IBinder> connection = new ServiceBindingState<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ReconnectBackoff reconnectBackoff = new ReconnectBackoff();
    private final ReconnectBackoff submissionBackoff = new ReconnectBackoff();
    private final Runnable retrySubmit = new Runnable() {
        @Override
        public void run() {
            synchronized (RemoteHostAdapter.this) {
                submissionRetryScheduled = false;
                forward();
            }
        }
    };
    private final Runnable retryBind = new Runnable() {
        @Override
        public void run() {
            synchronized (RemoteHostAdapter.this) {
                retryScheduled = false;
                bind();
            }
        }
    };

    private volatile IHandoffService service;
    private QueueSnapshot pendingSnapshot;
    private Callback pendingCallback;

    private boolean retryScheduled;
    private boolean submissionRetryScheduled;
    private boolean closed;

    public RemoteHostAdapter(Context context) {
        this.context = context.getApplicationContext();
        bind();
    }

    private synchronized void bind() {
        if (closed || service != null || !connection.canBind()) {
            return;
        }
        try {
            boolean bound = context.bindService(new Intent(context, HandoffService.class), this,
                    Context.BIND_AUTO_CREATE);
            connection.markBound(bound);
            if (!bound) {
                scheduleRebind();
            }
        } catch (Exception error) {
            connection.markBound(false);
            scheduleRebind();
        }
    }

    private void scheduleRebind() {
        if (closed || retryScheduled || service != null) {
            return;
        }
        long delay = reconnectBackoff.nextDelay();
        if (delay < 0L) {
            Log.w(TAG, "Module service reconnect paused; waiting for a new request");
            return;
        }
        retryScheduled = true;
        Log.w(TAG, "Module service bind failed; retrying in " + delay + " ms");
        mainHandler.postDelayed(retryBind, delay);
    }

    private void cancelRebind() {
        retryScheduled = false;
        mainHandler.removeCallbacks(retryBind);
    }

    @Override
    public HostCapabilities getCapabilities() {
        try {
            if (service == null) {
                return new HostCapabilities(false, false, false, false);
            }
            int value = service.capabilities();
            return new HostCapabilities((value & HandoffContract.CAP_QUEUE) != 0,
                    (value & HandoffContract.CAP_START_INDEX) != 0,
                    (value & HandoffContract.CAP_QUEUE_OBSERVER) != 0,
                    (value & HandoffContract.CAP_PLAYBACK_OBSERVER) != 0);
        } catch (Exception error) {
            return new HostCapabilities(false, false, false, false);
        }
    }

    @Override
    public synchronized void submit(QueueSnapshot snapshot, Callback callback) {
        reconnectBackoff.reset();
        submissionBackoff.reset();
        cancelSubmissionRetry();
        if (pendingSnapshot != null && pendingCallback != null) {
            pendingCallback.onReceipt(PlaybackReceipt.forSnapshot(pendingSnapshot, null, 1L,
                    PlaybackState.CANCELLED, 0L, "已被新的队列请求取代"));
        }
        pendingSnapshot = snapshot;
        pendingCallback = callback;
        forward();
    }

    private synchronized void forward() {
        if (closed) {
            return;
        }
        if (service == null) {
            bind();
            return;
        }
        if (pendingSnapshot == null || pendingCallback == null) {
            return;
        }
        QueueSnapshot snapshot = pendingSnapshot;
        Callback callback = pendingCallback;
        pendingSnapshot = null;
        pendingCallback = null;
        try {
            service.submit(QueueManifestProvider.put(snapshot).toString(),
                    new CallbackBridge(callback));
            submissionBackoff.reset();
        } catch (Exception error) {
            Log.w(TAG, "Queue submission failed: " + error.getClass().getSimpleName());
            if (isHostNotConnected(error)) {
                pendingSnapshot = snapshot;
                pendingCallback = callback;
                scheduleSubmissionRetry();
            } else {
                callback.onReceipt(PlaybackReceipt.forSnapshot(snapshot, null, 1L,
                        PlaybackState.FAILED, 0L, "宿主服务暂不可用"));
                if (error instanceof RemoteException) {
                    clearServiceAndRebind();
                }
            }
        }
    }

    private boolean isHostNotConnected(Exception error) {
        return error instanceof IllegalStateException
                && HandoffContract.HOST_NOT_CONNECTED.equals(error.getMessage());
    }

    private void scheduleSubmissionRetry() {
        if (closed || submissionRetryScheduled || pendingSnapshot == null
                || pendingCallback == null) {
            return;
        }
        long delay = submissionBackoff.nextDelay();
        if (delay < 0L) {
            QueueSnapshot snapshot = pendingSnapshot;
            Callback callback = pendingCallback;
            pendingSnapshot = null;
            pendingCallback = null;
            callback.onReceipt(PlaybackReceipt.forSnapshot(snapshot, null, 1L, PlaybackState.FAILED,
                    0L, "椒盐宿主连接超时，请重新打开椒盐后重试"));
            return;
        }
        submissionRetryScheduled = true;
        mainHandler.postDelayed(retrySubmit, delay);
    }

    private void cancelSubmissionRetry() {
        submissionRetryScheduled = false;
        mainHandler.removeCallbacks(retrySubmit);
    }

    @Override
    public synchronized void cancel(String requestId) {
        cancelSubmissionRetry();
        pendingSnapshot = null;
        pendingCallback = null;
        try {
            if (service != null) {
                service.cancel(requestId);
            }
        } catch (Exception ignored) {
            // Cancellation is idempotent and must not block a newer request.
        }
    }

    @Override
    public void toggle() {
        try {
            if (service != null) service.toggle();
            else bind();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void next() {
        try {
            if (service != null) service.next();
            else bind();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void previous() {
        try {
            if (service != null) service.previous();
            else bind();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void pause() {
        try {
            if (service != null) service.pause();
            else bind();
        } catch (Exception ignored) {
        }
    }

    public void setQueueMode(int mode) {
        try {
            if (service != null) service.setQueueMode(mode);
            else bind();
        } catch (Exception ignored) {
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        cancelRebind();
        cancelSubmissionRetry();
        pendingSnapshot = null;
        pendingCallback = null;
        try {
            if (service != null) {
                unlinkServiceDeath(connection.current());
                service.close();
            }
        } catch (Exception ignored) {
        }
        service = null;
        unbindQuietly();
    }

    @Override
    public synchronized void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed || connection.canBind() || connection.current() == binder) return;
        clearConnected(connection.current());
        if (!connection.connect(binder)) return;
        service = IHandoffService.Stub.asInterface(binder);
        final IBinder.DeathRecipient recipient = () ->
                mainHandler.post(() -> onBinderDied(binder));
        deathRecipient = recipient;
        try {
            binder.linkToDeath(recipient, 0);
        } catch (Exception error) {
            clearServiceAndRebind();
            return;
        }
        cancelRebind();
        reconnectBackoff.reset();
        forward(); // Only an explicitly pending user request, never replay an old queue.
    }

    @Override
    public synchronized void onServiceDisconnected(ComponentName name) {
        clearConnected(connection.current());
        // Android retains the binding and reconnects without a second bindService call.
    }

    @Override
    public synchronized void onBindingDied(ComponentName name) {
        clearServiceAndRebind();
    }

    @Override
    public synchronized void onNullBinding(ComponentName name) {
        clearServiceAndRebind();
    }

    private synchronized void onBinderDied(IBinder binder) {
        if (!closed) clearConnected(binder);
    }

    private void clearConnected(IBinder expected) {
        if (!connection.disconnect(expected)) return;
        unlinkServiceDeath(expected);
        service = null;
    }

    private void clearServiceAndRebind() {
        if (closed) return;
        clearConnected(connection.current());
        unbindQuietly();
        scheduleRebind();
    }

    private void unlinkServiceDeath(IBinder binder) {
        IBinder.DeathRecipient recipient = deathRecipient;
        deathRecipient = null;
        if (binder != null && recipient != null) {
            try { binder.unlinkToDeath(recipient, 0); } catch (Exception ignored) {}
        }
    }

    private void unbindQuietly() {
        if (!connection.takeBinding()) return;
        try { context.unbindService(this); } catch (Exception ignored) {}
    }

    private static final class CallbackBridge extends IHostCallback.Stub {
        private final Callback callback;

        CallbackBridge(Callback callback) {
            this.callback = callback;
        }

        @Override
        public void onReceipt(String requestId, String queueId, long revision, String entryId,
                              long sequence, int state, long positionMs, String reason) {
            PlaybackState[] values = PlaybackState.values();
            if (state < 0 || state >= values.length) {
                return;
            }
            callback.onReceipt(new PlaybackReceipt(requestId, queueId, revision, entryId, sequence,
                    values[state], positionMs, reason));
        }
    }
}
