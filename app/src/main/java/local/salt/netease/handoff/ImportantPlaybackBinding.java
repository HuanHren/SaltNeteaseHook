package local.salt.netease.handoff;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import java.util.function.Consumer;

/** One additional Android priority-only binding while the existing bridge is feeding playback.
 * No new service, no foreground notification, no IPC registration and no battery setting changes. */
final class ImportantPlaybackBinding implements ActivePlaybackPriority.Binding {
    private final Context context;
    private final Consumer<String> log;
    private ServiceConnection active;

    ImportantPlaybackBinding(Context context, Consumer<String> log) {
        this.context = context;
        this.log = log;
    }

    @Override public synchronized boolean acquire() {
        if (active != null) return true;
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                if (isCurrent(this)) log.accept("Active playback priority connected");
                // This binding is deliberately not an additional HostCommand registration.
            }

            @Override public void onServiceDisconnected(ComponentName name) {
                if (isCurrent(this)) log.accept("Active playback priority temporarily disconnected");
                // The successful binding is still owned by Android; never bind in a loop.
            }

            @Override public void onBindingDied(ComponentName name) { releaseIfCurrent(this); }
            @Override public void onNullBinding(ComponentName name) { releaseIfCurrent(this); }
        };
        active = connection;
        try {
            Intent intent = new Intent().setClassName(HandoffContract.MODULE_PACKAGE,
                    HandoffService.class.getName());
            boolean bound = context.bindService(intent, connection,
                    Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
            if (!bound) active = null;
            log.accept("Active playback priority bind=" + bound);
            return bound;
        } catch (RuntimeException error) {
            active = null;
            log.accept("Active playback priority unavailable: " + error.getClass().getSimpleName());
            return false;
        }
    }

    private synchronized boolean isCurrent(ServiceConnection connection) {
        return active == connection;
    }

    private synchronized void releaseIfCurrent(ServiceConnection connection) {
        if (active == connection) release();
    }

    @Override public synchronized void release() {
        ServiceConnection connection = active;
        active = null;
        if (connection == null) return;
        try {
            context.unbindService(connection);
            log.accept("Active playback priority released");
        } catch (RuntimeException error) {
            log.accept("Active playback priority unbind: " + error.getClass().getSimpleName());
        }
    }
}
