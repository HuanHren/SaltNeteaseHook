package local.salt.netease.host;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import de.robv.android.xposed.XposedBridge;
import local.salt.netease.handoff.HandoffContract;
import local.salt.netease.handoff.ServiceBindingState;

/**
 * Keeps Salt's non-exported MusicService bound from inside the host process. The module UI cannot
 * bind this service directly, but the injected host bridge can and must outlive MainActivity.
 */
public final class HostServiceKeeper implements ServiceConnection {
    private static final String MUSIC_SERVICE = "com.salt.music.service.MusicService";
    private static final long RETRY_DELAY_MS = 500L;
    private static final long MAX_RETRY_DELAY_MS = 5_000L;
    private static final int MAX_RETRY_ATTEMPTS = 12;
    private static HostServiceKeeper instance;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable retryBind = new Runnable() {
        @Override
        public void run() {
            synchronized (HostServiceKeeper.this) {
                retryScheduled = false;
                bind();
            }
        }
    };

    private final ServiceBindingState<IBinder> connection = new ServiceBindingState<>();
    private IBinder.DeathRecipient deathRecipient;
    private boolean retryScheduled;
    private boolean closed;
    private int retryAttempts;

    private HostServiceKeeper(Context context) {
        Context application = context.getApplicationContext();
        this.context = application == null ? context : application;
    }

    public static synchronized void connect(Context context) {
        if (context == null) {
            return;
        }
        if (instance == null) {
            instance = new HostServiceKeeper(context);
        }
        instance.rearm();
    }

    /** Existing explicit online playback request may re-arm on ordinary lifecycle.
     * Merely opening Salt Player must not create a new MusicService binding. */
    public static synchronized void rearmExisting() {
        if (instance != null) instance.rearm();
    }

    /** Re-arms a stopped/rejected binding without restarting an already busy controller. */
    public static void request(Context context) {
        connect(context);
    }

    public static synchronized void disconnect() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    private synchronized void rearm() {
        if (closed) return;
        retryAttempts = 0;
        bind();
    }

    private synchronized void bind() {
        if (closed || !connection.canBind()) {
            return;
        }
        cancelRetry();
        Intent intent = new Intent().setClassName(HandoffContract.HOST_PACKAGE, MUSIC_SERVICE);
        try {
            boolean bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
            connection.markBound(bound);
            log("MusicService keepalive bind requested=" + bound);
            if (!bound) {
                scheduleRetry();
            }
        } catch (Throwable error) {
            connection.markBound(false);
            log("MusicService keepalive bind failed=" + error.getClass().getSimpleName());
            scheduleRetry();
        }
    }

    @Override
    public synchronized void onServiceConnected(ComponentName name, IBinder binder) {
        if (closed || connection.canBind() || connection.current() == binder) return;
        clearConnected(connection.current());
        if (!connection.connect(binder)) return;
        IBinder.DeathRecipient recipient = () -> mainHandler.post(() -> onBinderDied(binder));
        deathRecipient = recipient;
        try {
            binder.linkToDeath(recipient, 0);
        } catch (Exception failure) {
            reconnect();
            return;
        }
        retryAttempts = 0;
        cancelRetry();
        HostObservationRegistry.setServiceReady(true);
        log("MusicService keepalive connected");
        SaltPlayer1300Adapter.onHostServiceStarted();
    }

    @Override
    public synchronized void onServiceDisconnected(ComponentName name) {
        clearConnected(connection.current());
        // Temporary disconnect: continue waiting on the framework-owned binding.
    }

    @Override
    public synchronized void onBindingDied(ComponentName name) {
        reconnect();
    }

    @Override
    public synchronized void onNullBinding(ComponentName name) {
        reconnect();
    }

    private synchronized void onBinderDied(IBinder binder) {
        if (!closed) clearConnected(binder);
    }

    private void clearConnected(IBinder binder) {
        if (!connection.disconnect(binder)) return;
        unlinkDeath(binder);
        HostObservationRegistry.setServiceReady(false);
    }

    private void unlinkDeath(IBinder binder) {
        IBinder.DeathRecipient recipient = deathRecipient;
        deathRecipient = null;
        if (binder != null && recipient != null) {
            try { binder.unlinkToDeath(recipient, 0); } catch (Throwable ignored) {}
        }
    }

    private void reconnect() {
        if (closed) return;
        clearConnected(connection.current());
        unbindQuietly();
        scheduleRetry();
    }

    private void scheduleRetry() {
        if (closed || retryScheduled || !connection.canBind()) {
            return;
        }
        if (retryAttempts >= MAX_RETRY_ATTEMPTS) {
            log("MusicService keepalive reconnect paused; waiting for a lifecycle/request");
            return;
        }
        long delay = Math.min(MAX_RETRY_DELAY_MS,
                RETRY_DELAY_MS << Math.min(retryAttempts, 3));
        retryAttempts++;
        retryScheduled = true;
        mainHandler.postDelayed(retryBind, delay);
    }

    private void cancelRetry() {
        retryScheduled = false;
        mainHandler.removeCallbacks(retryBind);
    }

    private synchronized void close() {
        closed = true;
        cancelRetry();
        unlinkDeath(connection.current());
        unbindQuietly();
        HostObservationRegistry.setServiceReady(false);
    }

    private void unbindQuietly() {
        if (!connection.takeBinding()) return;
        try { context.unbindService(this); } catch (Throwable ignored) {}
    }

    private static void log(String message) {
        try {
            XposedBridge.log("SaltNeteaseHook: " + message);
        } catch (Throwable ignored) {
            // Local JVM tests do not provide the Xposed runtime.
        }
    }
}
