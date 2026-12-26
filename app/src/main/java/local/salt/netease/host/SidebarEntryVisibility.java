package local.salt.netease.host;

import java.lang.ref.WeakReference;

/** Main-thread, exact Activity identity; an old Compose tree cannot hide a new fallback. */
final class SidebarEntryVisibility<T> {
    private WeakReference<T> confirmed = new WeakReference<>(null);
    private WeakReference<T> openFailed = new WeakReference<>(null);

    boolean isConfirmed(T owner) {
        return owner != null && confirmed.get() == owner;
    }

    void confirm(T owner) {
        if (owner != null && openFailed.get() != owner) confirmed = new WeakReference<>(owner);
    }

    void clear(T owner) {
        if (isConfirmed(owner)) reset();
    }

    void openFailed(T owner) {
        if (owner != null) openFailed = new WeakReference<>(owner);
        clear(owner);
    }

    void reset() { confirmed.clear(); }
}