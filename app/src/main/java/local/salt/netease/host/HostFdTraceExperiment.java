package local.salt.netease.host;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;
import local.salt.netease.audio.FdTracePreferences;
import local.salt.netease.audio.FdTraceSession;
import local.salt.netease.handoff.HandoffContract;

/** Exact-APK, opt-in observer only. No URI rewriting, handle retention, retries or playback mutations. */
public final class HostFdTraceExperiment {
    private static final long VERSION = 2026122401L;
    private static final String APK_HASH = "c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46";
    private static final AtomicLong sequence = new AtomicLong();
    private static final ThreadLocal<Scope> scope = new ThreadLocal<>();
    private static volatile FdTraceSession trace;
    private static volatile Current current;
    private static final AtomicLong eventCount = new AtomicLong();
    private static volatile long deadlineMs;
    private static final long MAX_DURATION_MS = 15 * 60 * 1000L;
    private static final long MAX_EVENTS = 512;
    private static boolean attempted;
    private static final String EXTRA = "local.salt.netease.fdtrace.scope";
    private HostFdTraceExperiment() {}

    public static synchronized void prepare(Activity activity, ClassLoader loader, SaltHostContract contract) {
        if (attempted || contract != SaltHostContract.forVersion(VERSION)) return;
        attempted = true;
        Context context = activity.getApplicationContext();
        String apk = activity.getApplicationInfo().sourceDir;
        new Thread(() -> {
            try {
                Bundle cfg = HostOptionRead.read(() -> context.getContentResolver().call(
                        Uri.parse("content://" + HandoffContract.MANIFEST_AUTHORITY),
                        FdTracePreferences.READ_METHOD, null, null),
                        () -> XposedBridge.log("SaltNetease FD_TRACE status=CONFIG_RETRY"));
                byte[] key = cfg == null ? null : cfg.getByteArray(FdTracePreferences.KEY);
                if (key == null || key.length != 32) {
                    XposedBridge.log("SaltNetease FD_TRACE status=" +
                            (cfg == null ? "UNAVAILABLE" : "DISABLED_OR_EXPIRED"));
                    return;
                }
                if (!APK_HASH.equals(sha256(apk))) {
                    XposedBridge.log("SaltNetease FD_TRACE status=APK_MISMATCH");
                    return;
                }
                install(loader, new FdTraceSession(key));
            } catch (Throwable error) {
                XposedBridge.log("SaltNetease FD_TRACE status=UNAVAILABLE");
            }
        }, "SaltFdTraceVerification").start();
    }

    private static void install(ClassLoader loader, FdTraceSession session) throws Exception {
        Class<?> ml4 = Class.forName("androidx.media3.ml4", false, loader);
        Class<?> ce6 = Class.forName("androidx.media3.ce6", false, loader);
        Class<?> cl2 = Class.forName("androidx.media3.cl2", false, loader);
        Class<?> rk4 = Class.forName("androidx.media3.rk4", false, loader);
        Class<?> hf2 = Class.forName("androidx.media3.hf2", false, loader);
        Method nativeOpen = require(ml4, "\u0588", rk4, false, Context.class, Uri.class,
                float.class, ce6, cl2);
        Method platformOpen = require(ml4, "\u0793", void.class, false, Context.class, Uri.class,
                Integer.class, float.class, long.class, long.class, String.class, ce6, cl2);
        Method nativeStream = require(ml4, "\u079b", int.class, true, ParcelFileDescriptor.class, int.class);
        Method platformSeek = require(ml4, "\u0860", void.class, false, long.class);
        Method nativeSeek = require(ml4, "\u0861", void.class, false, long.class);
        Method reset = require(ml4, "\u078c", boolean.class, false, hf2, boolean.class, int.class, boolean.class);
        ArrayList<XC_MethodHook.Unhook> hooks = new ArrayList<>();
        try {
            hooks.add(XposedBridge.hookMethod(nativeOpen, boundary("native_open")));
            hooks.add(XposedBridge.hookMethod(platformOpen, boundary("platform_open")));
            hooks.add(XposedBridge.hookMethod(nativeStream, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Scope active = scope.get();
                    if (trace == null || active == null || active.alias == null) return;
                    Object result = param.getResult();
                    note("native_stream", active.alias, active.id, param.hasThrowable() ? "throw"
                            : result instanceof Integer && (Integer) result != 0 ? "nonzero" : "zero");
                }
            }));
            hooks.add(XposedBridge.hookMethod(platformSeek, currentBoundary("platform_seek")));
            hooks.add(XposedBridge.hookMethod(nativeSeek, currentBoundary("native_seek")));
            hooks.add(XposedBridge.hookMethod(reset, currentBoundary("reset")));
            // Publish only after all verified observer hooks are installed.
            deadlineMs = SystemClock.elapsedRealtime() + MAX_DURATION_MS;
            trace = session;
            XposedBridge.log("SaltNetease FD_TRACE status=INSTALLED");
        } catch (Throwable failure) {
            trace = null;
            for (XC_MethodHook.Unhook hook : hooks) {
                try { hook.unhook(); } catch (Throwable ignored) {}
            }
            XposedBridge.log("SaltNetease FD_TRACE status=HOOK_UNAVAILABLE");
        }
    }

    private static XC_MethodHook boundary(String step) {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                FdTraceSession t = trace;
                if (t == null) return;
                try {
                    String alias = param.args[1] instanceof Uri ? t.alias(param.args[1].toString()) : null;
                    Scope s = new Scope(alias, sequence.incrementAndGet(), scope.get());
                    // Scope with null alias shadows outer invocation for non-bridge sources.
                    param.setObjectExtra(EXTRA, s);
                    scope.set(s);
                    if (alias != null) note(step, alias, s.id, "begin");
                } catch (RuntimeException ignored) { /* observer only */ }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Scope s = (Scope) param.getObjectExtra(EXTRA);
                if (s == null) return;
                if (s.previous == null) scope.remove(); else scope.set(s.previous);
                if (s.alias != null) note(step, s.alias, s.id, param.hasThrowable() ? "throw" : "return");
            }
        };
    }

    private static XC_MethodHook currentBoundary(String step) {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Current last = current;
                if (trace == null || last == null) return;
                // Last observed current source; not a particular descriptor or seek success.
                note(step, last.alias, sequence.incrementAndGet(), "last_current", last.binding);
            }
        };
    }

    /** Only called after host queue + active and published entry agree. URI never retained. */
    static synchronized void current(String uri, String queue, String entry, boolean playing, boolean buffering) {
        FdTraceSession t = trace;
        if (t == null) return;
        String alias = t.alias(uri);
        String binding = t.bindingAlias(queue, entry);
        String condition = buffering ? "buffering" : playing ? "playing" : "not_playing";
        Current next = alias == null || binding == null ? null : new Current(alias, binding, condition);
        Current prior = current;
        if (prior != null && next != null && prior.alias.equals(next.alias)
                && prior.binding.equals(next.binding) && prior.condition.equals(next.condition)) return;
        current = next;
        if (next == null && prior != null) note("current_lost", prior.alias, sequence.incrementAndGet(), "observed", prior.binding);
        if (next != null) note("current_source", next.alias, sequence.incrementAndGet(), condition, next.binding);
    }

    private static void note(String step, String alias, long id, String phase) {
        note(step, alias, id, phase, null);
    }
    private static void note(String step, String alias, long id, String phase, String binding) {
        if (alias == null || trace == null) return;
        long now = SystemClock.elapsedRealtime();
        if (now >= deadlineMs || eventCount.incrementAndGet() > MAX_EVENTS) {
            trace = null;
            current = null;
            return;
        }
        // all fields originate from fixed enums, internal counters or HMAC aliases.
        XposedBridge.log("SaltNetease FD_TRACE step=" + step + " source=" + alias
                + " call=" + id + " phase=" + phase + " monoMs=" + now
                + (binding == null ? "" : " binding=" + binding));
    }
    private static final class Current {
        final String alias, binding, condition;
        Current(String alias, String binding, String condition) {
            this.alias = alias; this.binding = binding; this.condition = condition;
        }
    }
    private static final class Scope {
        final String alias; final long id; final Scope previous;
        Scope(String alias, long id, Scope previous) { this.alias = alias; this.id = id; this.previous = previous; }
    }
    private static Method require(Class<?> owner, String name, Class<?> result, boolean isStatic, Class<?>... params)
            throws NoSuchMethodException {
        Method m = owner.getDeclaredMethod(name, params);
        if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers()) != isStatic
                || m.getReturnType() != result) throw new NoSuchMethodException(name);
        return m;
    }
    private static String sha256(String file) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            byte[] bytes = new byte[32768];
            for (int n; (n = in.read(bytes)) > 0;) digest.update(bytes, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(Character.forDigit((b >>> 4) & 15, 16));
            hex.append(Character.forDigit(b & 15, 16));
        }
        return hex.toString();
    }
}
