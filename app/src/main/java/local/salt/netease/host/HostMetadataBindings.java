package local.salt.netease.host;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/**
 * Process-local queue ownership. Kept independently of Android and Xposed, so
 * normal handoff cleanup does not link any injected-hook classes.
 */
final class HostMetadataBindings {
    private static final Map<Object, Binding> OWNED = new IdentityHashMap<>();
    private static boolean installed;

    private HostMetadataBindings() {}

    static synchronized void setInstalled(boolean available) {
        installed = available;
        if (!available) OWNED.clear();
    }

    static synchronized void bind(QueueSnapshot snapshot, List<Object> hostSongs) {
        OWNED.clear();
        if (!installed || snapshot.getEntries().size() != hostSongs.size()) return;
        for (int i = 0; i < hostSongs.size(); i++) {
            QueueEntry entry = snapshot.getEntries().get(i);
            OWNED.put(hostSongs.get(i), new Binding(snapshot, entry));
        }
    }

    static synchronized void clear() { OWNED.clear(); }

    static synchronized Binding owned(Object song) { return OWNED.get(song); }

    static final class Binding {
        final QueueSnapshot snapshot;
        final QueueEntry entry;

        Binding(QueueSnapshot snapshot, QueueEntry entry) {
            this.snapshot = snapshot;
            this.entry = entry;
        }
    }
}
