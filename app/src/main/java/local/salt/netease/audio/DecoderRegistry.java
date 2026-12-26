package local.salt.netease.audio;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** One process-local speculative owner. A new queue never inherits a previous queue's opens. */
public final class DecoderRegistry {
    public static final String METHOD = "observeCurrentDecoderV1";
    static final DecoderRegistry INSTANCE = new DecoderRegistry();
    private final Map<String, Open> descriptors = new HashMap<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), r -> new Thread(r, "SaltReadAhead"));
    private QueueSnapshot queue;
    private volatile Open owner;
    private final java.util.concurrent.ScheduledThreadPoolExecutor watchdog =
            new java.util.concurrent.ScheduledThreadPoolExecutor(1, r -> {
                Thread t = new Thread(r, "SaltDecoderLease");
                t.setDaemon(true);
                return t;
            });
    private java.util.concurrent.ScheduledFuture<?> check;
    private volatile long expires;
    private final java.util.function.LongSupplier elapsed;

    DecoderRegistry() { this(() -> android.os.SystemClock.elapsedRealtime()); }

    DecoderRegistry(java.util.function.LongSupplier elapsed) {
        this.elapsed = elapsed;
        watchdog.setRemoveOnCancelPolicy(true);
    }

    private String entry;
    private long sequence;
    private AdaptiveBufferBudget.Pressure pressure = AdaptiveBufferBudget.Pressure.NORMAL;

    static final class Open {
        final String source, id;
        final RangedAudioReader reader;
        final BooleanSupplier authorized;
        volatile CurrentDescriptorReadAhead scheduler;
        String boundEntry; // a single live proxy can never promote itself to the next duplicate

        Open(String source, String id, RangedAudioReader reader, BooleanSupplier authorized) {
            this.source = source;
            this.id = id;
            this.reader = reader;
            this.authorized = authorized;
        }
    }

    public static void stage(QueueSnapshot snapshot) { INSTANCE.replace(snapshot); }

    synchronized void replace(QueueSnapshot snapshot) {
        stop();
        descriptors.clear();
        queue = snapshot;
        sequence = 0;
    }

    synchronized void register(String key, Open open) {
        if (key == null || queue == null || open.reader == null) return;
        if (descriptors.containsKey(key)) {
            if (descriptors.get(key) == owner) stop();
            descriptors.put(key, null); // ambiguous until next queue, never choose by URI
        } else if (descriptors.size() < 64) {
            descriptors.put(key, open);
        }
    }

    synchronized void release(Open open) {
        if (open == null) return;
        if (owner == open) stop();
        descriptors.values().remove(open);
    }

    synchronized String observe(String request, String queueId, String entryId,
                                String key, long seq, boolean reset) {
        if (queue == null || !queue.getRequestId().equals(request)
                || !queue.getQueueId().equals(queueId) || seq <= sequence) return null;
        sequence = seq;
        Open open = key == null ? null : descriptors.get(key);
        QueueEntry song = entryId == null ? null : queue.findEntry(entryId);
        if (open == null || song == null || !open.source.equals(song.getAudioUri())
                || (open.boundEntry != null && !open.boundEntry.equals(entryId))
                || !open.authorized.getAsBoolean() || pressure == AdaptiveBufferBudget.Pressure.CRITICAL) {
            stop();
            return null;
        }
        long now = elapsed.getAsLong();
        if (owner != null && now >= expires) stop();
        expires = now + 8000L;
        if (reset || open != owner || !entryId.equals(entry)) {
            stop();
            open.boundEntry = entryId;
            owner = open;
            entry = entryId;
            configure(open);
            open.scheduler = new CurrentDescriptorReadAhead(open.reader, worker,
                    () -> owner == open && elapsed.getAsLong() < expires && open.authorized.getAsBoolean());
        }
        if (check == null) check = watchdog.scheduleWithFixedDelay(this::checkAccount, 500, 500, TimeUnit.MILLISECONDS);
        return open.id;
    }

    private void configure(Open open) {
        AdaptiveBufferBudget.Decision budget = open.reader.configure(pressure);
        PlaybackDiagnostics.success(null, null, PlaybackDiagnostics.Stage.AUDIO_RANGE_READ, 0,
                "fd=" + open.id + " budgetBytes=" + budget.targetAheadBytes
                        + " estimatedMs=" + budget.estimatedCoverageMillis
                        + " limited=" + budget.targetLimited);
    }

    synchronized void pressure(AdaptiveBufferBudget.Pressure next) {
        if (pressure == next) return;
        pressure = next;
        if (next == AdaptiveBufferBudget.Pressure.CRITICAL) stop();
        else if (owner != null) configure(owner);
    }

    synchronized void checkAccount() {
        if (owner != null && (elapsed.getAsLong() >= expires || !owner.authorized.getAsBoolean())) stop();
    }

    void completed(Open open, long offset, int count) {
        if (open == null || count <= 0 || owner != open) return;
        CurrentDescriptorReadAhead ahead = open.scheduler;
        if (ahead != null) ahead.onReadCompleted(offset, count);
    }

    private void stop() {
        Open previous = owner;
        owner = null;
        entry = null;
        if (previous != null) {
            CurrentDescriptorReadAhead ahead = previous.scheduler;
            previous.scheduler = null;
            if (ahead != null) ahead.close();
            worker.getQueue().clear();
            if (check != null) check.cancel(false);
            check = null;
        }
    }
}
