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

    private boolean binding;
    private boolean connected;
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
        instance.closed = false;
        instance.retryAttempts = 0;
        instance.bind();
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

    private synchronized void bind() {
        if (closed || binding || connected) {
            return;
        }
        cancelRetry();
        Intent intent = new Intent().setClassName(HandoffContract.HOST_PACKAGE, MUSIC_SERVICE);
        try {
            binding = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
            log("MusicService keepalive bind requested=" + binding);
            if (!binding) {
                scheduleRetry();
            }
        } catch (Throwable error) {
            binding = false;
            log("MusicService keepalive bind failed=" + error.getClass().getSimpleName());
            scheduleRetry();
        }
    }

    @Override
    public synchronized void onServiceConnected(ComponentName name, IBinder service) {
        if (closed) {
            return;
        }
        connected = true;
        retryAttempts = 0;
        cancelRetry();
        HostObservationRegistry.setServiceReady(true);
        log("MusicService keepalive connected");
        SaltPlayer1300Adapter.onHostServiceStarted();
    }

    @Override
    public synchronized void onServiceDisconnected(ComponentName name) {
        connected = false;
        binding = false;
        HostObservationRegistry.setServiceReady(false);
        scheduleRetry();
    }

    @Override
    public synchronized void onBindingDied(ComponentName name) {
        reconnect();
    }

    @Override
    public synchronized void onNullBinding(ComponentName name) {
        reconnect();
    }

    private void reconnect() {
        connected = false;
        HostObservationRegistry.setServiceReady(false);
        unbindQuietly();
        scheduleRetry();
    }

    private void scheduleRetry() {
        if (closed || retryScheduled || connected) {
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

    private void close() {
        closed = true;
        cancelRetry();
        connected = false;
        unbindQuietly();
        HostObservationRegistry.setServiceReady(false);
    }

    private void unbindQuietly() {
        if (!binding) {
            return;
        }
        binding = false;
        try {
            context.unbindService(this);
        } catch (Throwable ignored) {
            // Android may already have torn down the connection.
        }
    }

    private static void log(String message) {
        try {
            XposedBridge.log("SaltNeteaseHook: " + message);
        } catch (Throwable ignored) {
            // Local JVM tests do not provide the Xposed runtime.
        }
    }
}
