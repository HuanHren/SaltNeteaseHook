package local.salt.netease.audio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded access-ordered metadata cache; values remain valid after their byte blobs are gone. */
public final class LruMetadataCache<K, V> {
    private final int maxEntries;
    private final LinkedHashMap<K, V> values = new LinkedHashMap<>(16, 0.75f, true);

    public LruMetadataCache(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.maxEntries = maxEntries;
    }

    public synchronized V get(K key) {
        return values.get(key);
    }

    public synchronized void put(K key, V value) {
        values.put(key, value);
        while (values.size() > maxEntries) {
            K eldest = values.keySet().iterator().next();
            values.remove(eldest);
        }
    }

    public synchronized void remove(K key) {
        values.remove(key);
    }

    public synchronized List<K> removeAccount(String accountId) {
        List<K> removed = new ArrayList<>();
        java.util.Iterator<Map.Entry<K, V>> iterator = values.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<K, V> entry = iterator.next();
            K key = entry.getKey();
            if (key instanceof AudioGrantKey
                    && ((AudioGrantKey) key).getAccountId().equals(accountId)) {
                removed.add(key);
                iterator.remove();
            }
        }
        return removed;
    }

    public synchronized int size() {
        return values.size();
    }

    public synchronized void clear() {
        values.clear();
    }
}
