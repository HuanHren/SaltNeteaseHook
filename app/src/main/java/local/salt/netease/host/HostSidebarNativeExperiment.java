package local.salt.netease.host;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.media.AudioManager;
import android.widget.Toast;

import java.io.FileInputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.WeakHashMap;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import local.salt.netease.handoff.HandoffContract;
import local.salt.netease.HostUi;

import static local.salt.netease.host.SidebarAbiReflection.requireField;
import static local.salt.netease.host.SidebarAbiReflection.requireMethod;

/**
 * Exact-APK native entry. Never replaces a native row; only a completed sequence
 * with a live Activity callback hides the fallback. Only a new qualifying composition acquires a keyed
 * group. Remember that group for replays/skip/restart semantics until the process exits.
 */
public final class HostSidebarNativeExperiment {
    private static final long VERSION = 2026122401L;
    private static final String EXACT_APK_SHA256 =
            "c2353bb3ba39495aaa7061607b12a314a5885e73a715fccde1af60d059566a46";
    private static final String SCOPE_TOKEN = "local.salt.netease.sidebar.native.scope";
    // Distinct keyed wrapper, never reuse the native row's restart-group key.
    static final int GROUP_KEY = 0x4e434d42;
    static final String GROUP_DATA_KEY = "local.salt.netease.native.sidebar.entry/v1";
    static final String TITLE = "网易云音乐";
    private static final SidebarInsertionGuard<Object> GUARD = new SidebarInsertionGuard<>();
    private static final SidebarStartup STARTUP = new SidebarStartup();
    private static final Set<String> LOGGED = new HashSet<>();
    private static final ThreadLocal<SidebarInsertionGuard.Scope<Object>> SCOPES = new ThreadLocal<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> active = new WeakReference<>(null);
    private static boolean attempted;
    private static boolean rendering;
    private static boolean failed;
    private static boolean nativeInstalled;
    private static Application verifierApp;
    private static boolean interactionObservationAvailable;
    private static boolean refreshScheduled;
    private static final SidebarColdRecovery<Activity> COLD = new SidebarColdRecovery<>();

    public static void interactionObservationAvailable() {
        interactionObservationAvailable = true;
    }

    public static void onUserInteraction(Activity activity) {
        if (mainThread()) COLD.interacted(activity);
    }

    /** Called only after the existing authenticated HandoffService registration succeeds. */
    public static void onBridgeReady() {
        if (!mainThread()) return;
        COLD.bridgeReady();
        maybeRetryVerification();
    }

    private static void maybeRetryVerification() {
        if (!nativeInstalled && verifierApp != null && COLD.takeRetry()) {
            logOnce("CONFIG_RETRY_AFTER_BRIDGE_READY");
            startVerifier(verifierApp);
        }
    }

    private static void transientVerificationUnavailable(String reason) {
        logOnce(reason);
        COLD.transientUnavailable();
        maybeRetryVerification();
    }

    private static void terminalVerificationUnavailable(String reason) {
        COLD.terminal();
        logOnce(reason);
    }

    /** A late, verified hook may have missed the first Compose tree. Recreate the normal
     * Activity at most once, only while fresh, untouched, foreground and audio idle.
     * Never force-stop, change playback, or manipulate an already-remembered slot tree. */
    private static void scheduleVerifiedRefresh() {
        Activity candidate = active.get();
        if (refreshScheduled || !interactionObservationAvailable || !usable(candidate)
                || !COLD.canRefresh(candidate, SystemClock.elapsedRealtime())) return;
        refreshScheduled = true;
        MAIN.postDelayed(() -> {
            if (candidate != active.get() || !usable(candidate)
                    || !candidate.hasWindowFocus()
                    || !COLD.canRefresh(candidate, SystemClock.elapsedRealtime())) {
                logOnce("LATE_REFRESH_SKIPPED");
                return;
            }
            Thread idleProbe = new Thread(() -> {
                boolean idle = false;
                try {
                    AudioManager audio = (AudioManager) candidate.getApplicationContext()
                            .getSystemService(android.content.Context.AUDIO_SERVICE);
                    idle = audio != null && !audio.isMusicActive();
                } catch (Throwable ignored) {}
                final boolean confirmedIdle = idle;
                MAIN.post(() -> {
                    boolean safe = confirmedIdle && usable(candidate) && candidate == active.get()
                            && candidate.hasWindowFocus() && !candidate.isChangingConfigurations();
                    if (!COLD.takeRefresh(candidate, SystemClock.elapsedRealtime(), safe)) {
                        logOnce("LATE_REFRESH_SKIPPED");
                        return;
                    }
                    try {
                        logOnce("LATE_VERIFIED_ACTIVITY_REFRESH");
                        candidate.recreate();
                    } catch (Throwable error) {
                        logOnce("LATE_REFRESH_FAILED:" + error.getClass().getSimpleName());
                    }
                });
            }, "SaltNeteaseSidebarIdleProbe");
            idleProbe.start();
        }, 150L);
    }
    private static final SidebarEntryVisibility<Activity> VISIBILITY = new SidebarEntryVisibility<>();
    private static final WeakHashMap<Object, WeakReference<Activity>> CALLBACK_OWNERS = new WeakHashMap<>();

    public static boolean hasConfirmedEntry(Activity activity) {
        return mainThread() && nativeInstalled && !failed && usable(activity)
                && VISIBILITY.isConfirmed(activity);
    }

    private static void refreshEntry(Activity activity) {
        if (activity != null) MAIN.post(() -> HostUi.refreshFloatingEntry(activity));
    }

    private static void failEntry() {
        failed = true;
        VISIBILITY.reset();
        refreshEntry(active.get());
    }

    /** Called only by the independent, read-only observer. Logs fixed enums only.
     * Before-install reports prove the native hook could have missed a parent body;
     * AFTER/REMEMBERED without BEFORE does not prove when it was first created. */
    static void noteObservedParent(boolean inserting) {
        if (!mainThread()) return;
        try {
            if (!nativeInstalled && inserting) COLD.missed(active.get());
            logOnce("PARENT_OBSERVED_" + (nativeInstalled ? "AFTER_INSTALL_" : "BEFORE_INSTALL_")
                    + (inserting ? "INSERTING" : "REMEMBERED"));
        } catch (Throwable ignored) {
            // A diagnostic failure must not affect either observation or composition.
        }
    }

    static void noteObservedSequence() {
        if (!mainThread()) return;
        try {
            logOnce(nativeInstalled ? "NATIVE_ROWS_OBSERVED_AFTER_INSTALL"
                    : "NATIVE_ROWS_OBSERVED_BEFORE_INSTALL");
        } catch (Throwable ignored) {}
    }

    private HostSidebarNativeExperiment() {}

    /** Read the module's private option and hash the actual APK on a worker, never during
     * composition. It is frozen for this process; turning the option off needs restart. */
    public static void prepare(Application app, SaltHostContract contract) {
        if (attempted || !mainThread() || contract != SaltHostContract.forVersion(VERSION)) return;
        logOnce("PREPARE_STARTED");
        verifierApp = app;
        attempted = true;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle state) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) {
                if (a == active.get() && nativeInstalled) scheduleVerifiedRefresh();
            }
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
            @Override public void onActivityStopped(Activity a) { onStopped(a); }
            @Override public void onActivityDestroyed(Activity a) { VISIBILITY.clear(a); onStopped(a); }
        });
        startVerifier(app);
    }

    private static void startVerifier(Application app) {
        ClassLoader loader = app.getClassLoader();
        String apk = app.getApplicationInfo().sourceDir;
        String[] splits = app.getApplicationInfo().splitSourceDirs;
        Thread worker = new Thread(() -> {
            Bundle config;
            try {
                config = HostOptionRead.read(() -> app.getContentResolver().call(
                        Uri.parse("content://" + HandoffContract.MANIFEST_AUTHORITY),
                        NativeSidebarPreferences.READ_METHOD, null, null),
                        () -> MAIN.post(() -> logOnce("CONFIG_RETRY")));
                if (config == null) {
                    MAIN.post(() -> transientVerificationUnavailable("CONFIG_UNAVAILABLE:NO_RESULT"));
                    return;
                }
                if (!config.containsKey(NativeSidebarPreferences.REQUESTED_KEY)) {
                    MAIN.post(() -> terminalVerificationUnavailable("CONFIG_INVALID"));
                    return;
                }
                if (!config.getBoolean(NativeSidebarPreferences.REQUESTED_KEY, false)) {
                    MAIN.post(() -> terminalVerificationUnavailable("DISABLED"));
                    return;
                }
            } catch (IllegalArgumentException unavailable) {
                MAIN.post(() -> transientVerificationUnavailable("CONFIG_UNAVAILABLE:IllegalArgumentException"));
                return;
            } catch (Throwable error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                MAIN.post(() -> terminalVerificationUnavailable("CONFIG_UNAVAILABLE:" + error.getClass().getSimpleName()));
                return;
            }
            try {
                if ((splits != null && splits.length > 0) || !EXACT_APK_SHA256.equals(sha256(apk))) {
                    MAIN.post(() -> terminalVerificationUnavailable("APK_MISMATCH"));
                    return;
                }
                STARTUP.verified(() -> {
                    install(app, loader);
                    if (nativeInstalled) {
                        COLD.verified();
                        scheduleVerifiedRefresh();
                    } else {
                        COLD.terminal();
                    }
                }, MAIN::post);
            } catch (Throwable error) {
                MAIN.post(() -> terminalVerificationUnavailable("APK_UNAVAILABLE:" + error.getClass().getSimpleName()));
            }
        }, "SaltNeteaseSidebarVerify");
        worker.start();
    }

    /** No main-thread wait; consume only results which are already ready. */
    public static void beforeCreate(Activity activity, SaltHostContract contract) {
        if (!mainThread() || contract != SaltHostContract.forVersion(VERSION)) return;
        active = new WeakReference<>(activity);
        COLD.created(activity, SystemClock.elapsedRealtime());
        logOnce("BEFORE_ACTIVITY_CREATE");
        prepare(activity.getApplication(), contract);
        STARTUP.onMainActivity();
    }

    public static void onStarted(Activity activity) {
        if (!mainThread()) return;
        active = new WeakReference<>(activity);
        if (attempted) STARTUP.onMainActivity();
        if (nativeInstalled) scheduleVerifiedRefresh();
        refreshEntry(activity);
    }

    public static void onStopped(Activity activity) {
        if (mainThread() && active.get() == activity) active.clear();
        // Do not clear GUARD here: a remembered Compose tree may survive stop/start.
    }

    private static void install(Application app, ClassLoader loader) {
        XC_MethodHook.Unhook parentHook = null;
        XC_MethodHook.Unhook rowHook = null;
        try {
            final Class<?> parent = load(loader, "androidx.media3.mc2");
            final Class<?> composer = load(loader, "androidx.media3.uc0");
            final Class<?> row = load(loader, "androidx.media3.v23");
            final Class<?> callback = load(loader, "androidx.media3.kb0");
            final Class<?> rowCallback = load(loader, "androidx.media3.ct");
            final Class<?> parentScope = load(loader, "androidx.media3.\u0850");
            final Class<?> parentInterface = load(loader, "androidx.media3.ac0");
            final Class<?> unit = load(loader, "androidx.media3.t96");
            final Field parentKind = requireField(parent, "\u0560", int.class, false);
            final Field callbackKind = requireField(rowCallback, "\u0560", int.class, false);
            final Field compositeKey = requireField(composer, "\u07a0", long.class, false);
            final Field inserting = requireField(composer, "\u079f", boolean.class, false);
            final Field nodeExpected = requireField(composer, "\u0783", boolean.class, false);
            final Field unitField = requireField(unit, "\u037f", unit, true);
            final Object hostUnit = unitField.get(null);
            final Method parentMethod = requireMethod(parent, "\u0528", Object.class, false,
                    Object.class, Object.class, Object.class);
            final Method rowMethod = requireMethod(row, "\u052c", void.class, true, callback, int.class,
                    String.class, int.class, long.class, composer, int.class, int.class);
            final Method startGroup = requireMethod(composer, "\u07a2", void.class, false, int.class, Object.class);
            final Method endGroup = requireMethod(composer, "\u0781", void.class, false, boolean.class);
            if (!callback.isInterface() || !parentInterface.isInterface()
                    || !parentInterface.isAssignableFrom(parent) || !callback.isAssignableFrom(rowCallback)
                    || callback.getMethod("invoke").getReturnType() != Object.class || hostUnit == null
                    || !"ic_song".equals(app.getResources().getResourceEntryName(SidebarInsertionGuard.SONG_ICON))) {
                logOnce("ABI_MISMATCH");
                return;
            }

            rowHook = XposedBridge.hookMethod(rowMethod, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (failed || rendering || !mainThread()) return;
                    SidebarInsertionGuard.Scope<Object> scope = SCOPES.get();
                    if (scope == null || !scope.target) return;
                    boolean mutationMayHaveStarted = false;
                    try {
                        Object[] args = param.args;
                        if (args == null || args.length != 8 || args[0] == null
                                || args[0].getClass() != rowCallback || !composer.isInstance(args[5])) {
                            failBeforeMutation(param, scope, "UNEXPECTED_ROW");
                            return;
                        }
                        Object currentComposer = args[5];
                        int kind = callbackKind.getInt(args[0]);
                        int icon = (Integer) args[1];
                        Activity currentActivity = active.get();
                        boolean activityUsable = usable(currentActivity);
                        boolean titleMatches = activityUsable
                                && currentActivity.getString(0x7f1205c2).equals(args[2]);
                        boolean stillInserting = inserting.getBoolean(currentComposer);
                        boolean canActivate = activityUsable && titleMatches;
                        SidebarInsertionGuard.Result result = GUARD.row(scope, currentComposer,
                                compositeKey.getLong(currentComposer), kind, icon, (Integer) args[3],
                                (Integer) args[6], (Integer) args[7], !param.hasThrowable(),
                                nodeExpected.getBoolean(currentComposer), stillInserting,
                                canActivate);
                        if (result == SidebarInsertionGuard.Result.MISMATCH) {
                            // No mutation at this point. Stop until a restart; retaining the
                            // floating entry is safer than attempting more unverified calls.
                            failBeforeMutation(param, scope, "ROW_MISMATCH");
                            return;
                        }
                        if (result == SidebarInsertionGuard.Result.WAIT_INITIAL) {
                            logOnce("WAIT_INITIAL_COMPOSITION");
                            for (SidebarInsertionGuard.WaitReason reason : GUARD.waitReasons(
                                    scope, stillInserting, activityUsable, titleMatches)) {
                                logOnce("WAIT_" + reason.name());
                            }
                            return;
                        }
                        if (result != SidebarInsertionGuard.Result.INITIAL_INSERT
                                && result != SidebarInsertionGuard.Result.REPLAY) return;
                        boolean fresh = result == SidebarInsertionGuard.Result.INITIAL_INSERT;
                        Object action = fresh ? callback(loader, callback, hostUnit, currentActivity)
                                : scope.replayCallback();
                        if (action == null) throw new IllegalStateException("Missing native-row callback");
                        long tint = (Long) args[4]; // preserve host-native icon color packing
                        rendering = true;
                        mutationMayHaveStarted = true;
                        SidebarGroupEmitter.emit(
                                () -> startGroup.invoke(currentComposer, GROUP_KEY, GROUP_DATA_KEY),
                                () -> rowMethod.invoke(null, action, SidebarInsertionGuard.SONG_ICON,
                                        TITLE, 0, tint, currentComposer, SidebarInsertionGuard.CHANGED_MASK,
                                        SidebarInsertionGuard.DEFAULT_MASK),
                                () -> endGroup.invoke(currentComposer, false));
                        if (compositeKey.getLong(currentComposer) != scope.parentKey
                                || nodeExpected.getBoolean(currentComposer)) {
                            throw new IllegalStateException("Native group did not return to parent boundary");
                        }
                        if (fresh && !GUARD.commitInitial(scope, action)) {
                            throw new IllegalStateException("Native group commit rejected");
                        }
                        if (fresh) CALLBACK_OWNERS.put(action, new WeakReference<>(currentActivity));
                        logOnce(fresh ? "ROW_CALL_INSERTED" : "ROW_CALL_REPLAYED");
                    } catch (Throwable error) {
                        failEntry();
                        Throwable cause = error instanceof InvocationTargetException
                                && error.getCause() != null ? error.getCause() : error;
                        logOnce("ROW_ABORTED:" + cause.getClass().getSimpleName());
                        // Xposed otherwise restores the original result if a hook throws.
                        // After possible slot mutation, propagate the error into the real
                        // composition. A restart with the explicit option disabled rolls back.
                        if (mutationMayHaveStarted || scope.replayCallback() != null
                                || scope.position >= 4 && scope.initialCommitted) param.setThrowable(cause);
                    } finally {
                        rendering = false;
                    }
                }
            });
            parentHook = XposedBridge.hookMethod(parentMethod, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (failed || !mainThread()) return;
                    try {
                        Object[] args = param.args;
                        Object currentComposer = args != null && args.length == 3
                                && parentScope.isInstance(args[0]) && composer.isInstance(args[1])
                                && args[2] instanceof Integer ? args[1] : null;
                        int selector = parentKind.getInt(param.thisObject);
                        SidebarInsertionGuard.Scope<Object> token = GUARD.begin(SCOPES.get(), selector,
                                currentComposer, currentComposer == null ? 0 : compositeKey.getLong(currentComposer),
                                currentComposer != null && inserting.getBoolean(currentComposer));
                        SCOPES.set(token);
                        param.setObjectExtra(SCOPE_TOKEN, token);
                    } catch (Throwable error) {
                        failEntry();
                        SCOPES.remove();
                        logOnce("PARENT_ABORTED:" + error.getClass().getSimpleName());
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object value = param.getObjectExtra(SCOPE_TOKEN);
                    if (!(value instanceof SidebarInsertionGuard.Scope)) return;
                    @SuppressWarnings("unchecked")
                    SidebarInsertionGuard.Scope<Object> token = (SidebarInsertionGuard.Scope<Object>) value;
                    if (SCOPES.get() != token) {
                        SCOPES.remove();
                        failEntry();
                        logOnce("PARENT_SCOPE_MISMATCH");
                        return;
                    }
                    if (token.previous == null) SCOPES.remove(); else SCOPES.set(token.previous);
                    if (GUARD.complete(token, !param.hasThrowable())) {
                        logOnce(token.mounted() ? "NATIVE_SEQUENCE_COMPLETE" : "ORIGINAL_SEQUENCE_ONLY");
                        Activity owner = active.get();
                        WeakReference<Activity> mounted = token.mounted()
                                ? CALLBACK_OWNERS.get(token.mountedCallback()) : null;
                        if (usable(owner) && mounted != null && mounted.get() == owner) {
                            VISIBILITY.confirm(owner);
                        } else {
                            VISIBILITY.clear(owner);
                        }
                        refreshEntry(owner);
                    }
                    else if (token.target && token.position != 0) {
                        VISIBILITY.clear(active.get());
                        refreshEntry(active.get());
                        logOnce("NATIVE_SEQUENCE_INCOMPLETE");
                        if (!param.hasThrowable() && token.mounted()) {
                            failEntry();
                            param.setThrowable(new IllegalStateException("Native sidebar sequence did not finish"));
                        }
                    }
                    // position zero is the normal parent skip branch; emit no row then.
                    if (token.target && token.position == 0 && !param.hasThrowable()) {
                        logOnce("TARGET_PARENT_NO_ROWS");
                    }
                }
            });
            nativeInstalled = true;
            logOnce("OPT_IN_INSTALLED");
        } catch (Throwable error) {
            if (parentHook != null) parentHook.unhook();
            if (rowHook != null) rowHook.unhook();
            logOnce("ABI_UNAVAILABLE:" + error.getClass().getSimpleName());
        }
    }

    private static void failBeforeMutation(XC_MethodHook.MethodHookParam param,
                                           SidebarInsertionGuard.Scope<Object> scope, String reason) {
        failEntry();
        logOnce(reason);
        // A previously mounted group must not disappear silently on a replay.
        if (scope.mounted()) {
            if (!param.hasThrowable()) {
                param.setThrowable(new IllegalStateException("Native sidebar replay mismatch"));
            }
        }
    }

    private static Object callback(ClassLoader loader, Class<?> callback, Object unit, Activity activity) {
        WeakReference<Activity> owner = new WeakReference<>(activity);
        return Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "invoke":
                    if (args != null && args.length != 0) throw new IllegalArgumentException("Not Function0");
                    MAIN.post(() -> {
                        Activity a = owner.get();
                        if (!usable(a) || a != active.get()) return;
                        try {
                            a.startActivity(new Intent().setClassName(HandoffContract.MODULE_PACKAGE,
                                    "local.salt.netease.ui.BridgeActivity"));
                        } catch (RuntimeException error) {
                            VISIBILITY.openFailed(a);
                            refreshEntry(a);
                            logOnce("OPEN_FAILED:" + error.getClass().getSimpleName());
                            Toast.makeText(a, "无法打开网易云桥界面，请使用浮动入口", Toast.LENGTH_SHORT).show();
                        }
                    });
                    return unit;
                case "equals": return args != null && args.length == 1 && proxy == args[0];
                case "hashCode": return System.identityHashCode(proxy);
                case "toString": return "NativeSidebarBridgeAction";
                default: throw new UnsupportedOperationException("Unverified host callback method");
            }
        });
    }

    private static boolean usable(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }
    private static boolean mainThread() { return Looper.myLooper() == Looper.getMainLooper(); }
    private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }
    private static String sha256(String path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(path)) {
            byte[] bytes = new byte[65536];
            int count;
            while ((count = input.read(bytes)) != -1) digest.update(bytes, 0, count);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) {
            int n = b & 255;
            hex.append(Character.forDigit(n >>> 4, 16)).append(Character.forDigit(n & 15, 16));
        }
        return hex.toString();
    }
    private static void logOnce(String state) {
        if (LOGGED.add(state)) {
            try { XposedBridge.log("SaltNeteaseHook: SIDEBAR_NATIVE state=" + state); }
            catch (Throwable ignored) {}
        }
    }
}
