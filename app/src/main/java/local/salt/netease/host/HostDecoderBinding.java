package local.salt.netease.host;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.io.FileDescriptor;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import local.salt.netease.audio.DecoderRegistry;
import local.salt.netease.audio.ProxyIdentity;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** Exact 13.1 ABI only. No audio opens, FD duplication, raw paths in logs, or host commands. */
final class HostDecoderBinding {
    private final Field nativePlayer, platformPlayer, rawHandle, custom, alternate, source, singleton;
    private final Method engine;
    private final Context context;
    private final local.salt.netease.audio.FdTraceSession aliases;
    private final ThreadPoolExecutor ipc = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), r -> new Thread(r, "SaltDecoderEvidence"),
            new ThreadPoolExecutor.DiscardOldestPolicy());
    private final ArrayList<Candidate> candidates = new ArrayList<>();
    private String lastRequest, lastQueue, lastKey, lastEntry;
    private long sequence, sentMs;
    private String confirmedId;

    HostDecoderBinding(Context context, Class<?> ml, Class<?> rk) throws Exception {
        this.context = context;
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        aliases = new local.salt.netease.audio.FdTraceSession(key);
        nativePlayer = field(ml, "\u0782", rk.getName(), true);
        platformPlayer = field(ml, "\u0781", MediaPlayer.class.getName(), true);
        singleton = field(ml, "\u052d", ml.getName(), true);
        engine = ml.getDeclaredMethod("\u0787");
        if (!engine.getReturnType().getName().equals("androidx.media3.hf2")
                || Modifier.isStatic(engine.getModifiers()) || !Modifier.isPublic(engine.getModifiers()))
            throw new NoSuchMethodException();
        rawHandle = field(rk, "\u037f", "int", false);
        custom = field(rk, "\u052e", "androidx.media3.ch5", false);
        alternate = field(rk, "\u052b", "androidx.media3.je6", false);
        source = field(rk, "\u052d", Uri.class.getName(), false);
    }

    private static Field field(Class<?> owner, String name, String type, boolean shared) throws Exception {
        Field f = owner.getDeclaredField(name);
        if (Modifier.isStatic(f.getModifiers()) != shared || !Modifier.isPublic(f.getModifiers())
                || !type.equals(f.getType().getName())) throw new NoSuchFieldException();
        return f;
    }

    static final class Capture {
        final Uri uri;
        final boolean platform;
        int handle;
        String key;
        FileDescriptor fd;
        Object player;
        Capture(Uri uri, boolean platform) { this.uri = uri; this.platform = platform; }
    }

    void hookPlatform(ArrayList<XC_MethodHook.Unhook> hooks, java.util.function.Supplier<Capture> scope)
            throws Exception {
        // Match the very same Java FileDescriptor, only inside Salt's verified setup scope.
        hooks.add(XposedBridge.hookMethod(AssetFileDescriptor.class.getMethod("getFileDescriptor"),
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        Capture c = scope.get();
                        if (c == null || !c.platform || c.uri == null || p.hasThrowable()) return;
                        c.fd = (FileDescriptor) p.getResult();
                        c.key = ProxyIdentity.of(((AssetFileDescriptor)p.thisObject).getParcelFileDescriptor());
                    }
                }));
        hooks.add(XposedBridge.hookMethod(MediaPlayer.class.getMethod("setDataSource",
                FileDescriptor.class, long.class, long.class), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { forget(p.thisObject); }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Capture c = scope.get();
                if (c == null || !c.platform || c.uri == null) return;
                c.player = !p.hasThrowable() && c.fd != null && c.fd == p.args[0] ? p.thisObject : null;
            }
        }));
        for (String method : new String[]{"reset", "release"}) {
            hooks.add(XposedBridge.hookMethod(MediaPlayer.class.getMethod(method), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) { forget(p.thisObject); }
            }));
        }
    }

    synchronized void finish(Capture capture, Object result) {
        if (capture.uri == null || capture.key == null) return;
        try {
            Object player = capture.platform ? capture.player : result;
            if (player == null) return;
            if (capture.platform) {
                if (player != platformPlayer.get(null)) return;
            } else if (capture.handle == 0 || rawHandle.getInt(player) != capture.handle
                    || alternate.get(player) != null || custom.get(player) != null
                    || !capture.uri.equals(source.get(player))) return;
            forget(player);
            if (candidates.size() >= 8) candidates.remove(0);
            String alias = aliases.alias(capture.uri.toString());
            if (alias != null) candidates.add(new Candidate(player, capture.key, alias));
        } catch (ReflectiveOperationException | RuntimeException ignored) { /* demand only */ }
    }

    private synchronized void forget(Object player) {
        candidates.removeIf(candidate -> {
            Object value = candidate.player.get();
            if (value != null && value != player) return false;
            if (candidate.key.equals(lastKey)) stop();
            return true;
        });
    }

    synchronized void stop() {
        if (lastRequest != null) publish(lastRequest, lastQueue, null, null, true);
        lastRequest = lastQueue = lastKey = lastEntry = null;
    }

    synchronized void observe(QueueSnapshot queue, QueueEntry entry) {
        if (entry == null || queue == null) { stop(); return; }
        try {
            Object mode = engine.invoke(singleton.get(null));
            if (!(mode instanceof Enum<?>)) { stop(); return; }
            boolean direct = "DIRECT".equals(((Enum<?>) mode).name());
            Object active = (direct ? platformPlayer : nativePlayer).get(null);
            if (active != null) {
                for (Candidate c : candidates) {
                    if (c.player.get() != active || !c.alias.equals(aliases.alias(entry.getAudioUri()))) continue;
                    long now = SystemClock.elapsedRealtime();
                    boolean changed = !c.key.equals(lastKey) || !entry.getEntryId().equals(lastEntry)
                            || !queue.getRequestId().equals(lastRequest) || !queue.getQueueId().equals(lastQueue);
                    if (!changed && now - sentMs < 1500L) return;
                    lastRequest = queue.getRequestId();
                    lastQueue = queue.getQueueId();
                    lastKey = c.key;
                    lastEntry = entry.getEntryId();
                    sentMs = now;
                    publish(lastRequest, lastQueue, lastEntry, lastKey, changed);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) { /* revoke */ }
        stop();
    }

    private void publish(String request, String queue, String entry, String proxy, boolean reset) {
        if (reset) confirmedId = null;
        long seq = ++sequence;
        long time = SystemClock.elapsedRealtime();
        ipc.execute(() -> {
            try {
                Bundle data = new Bundle();
                data.putString("request", request);
                data.putString("queue", queue);
                data.putString("entry", entry);
                data.putString("proxy", proxy);
                data.putLong("seq", seq);
                data.putLong("elapsed", time);
                data.putBoolean("reset", reset);
                Bundle reply = context.getContentResolver().call(Uri.parse("content://local.salt.netease.audio"),
                        DecoderRegistry.METHOD, null, data);
                String fd = reply == null ? null : reply.getString("id");
                synchronized (this) {
                    if (seq == sequence && fd != null && !fd.equals(confirmedId)
                            && fd.matches("fd-[0-9]{1,19}")) {
                        confirmedId = fd;
                        HostFdTraceExperiment.confirmed(fd, queue, entry);
                    }
                }
            } catch (RuntimeException ignored) { /* provider lease expires independently */ }
        });
    }

    private static final class Candidate {
        final WeakReference<Object> player;
        final String key, alias;
        Candidate(Object player, String key, String alias) {
            this.player = new WeakReference<>(player);
            this.key = key;
            this.alias = alias;
        }
    }
}
