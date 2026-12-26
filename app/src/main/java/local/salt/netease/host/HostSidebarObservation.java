package local.salt.netease.host;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.EnumSet;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Experimental read-only observer, not a native menu entry implementation. */
public final class HostSidebarObservation {
    private static final long VERSION = 2026122401L;
    private static final String TOKEN = "local.salt.netease.sidebar.observation";
    private static final String DISCRIMINATOR = "\u0560";
    private static final SidebarObservationMatcher MATCHER = new SidebarObservationMatcher();
    private static final EnumSet<SidebarObservationMatcher.Result> LOGGED =
            EnumSet.noneOf(SidebarObservationMatcher.Result.class);
    private static boolean installed;
    private static boolean attempted;
    private static WeakReference<Activity> active = new WeakReference<>(null);

    private HostSidebarObservation() {}

    public static void install(Activity activity, ClassLoader loader, SaltHostContract contract) {
        if (attempted || !mainThread() || contract != SaltHostContract.forVersion(VERSION)) return;
        attempted = true;
        XC_MethodHook.Unhook parentHook = null;
        XC_MethodHook.Unhook rowHook = null;
        try {
            Class<?> parent = load(loader, "androidx.media3.mc2");
            Class<?> composer = load(loader, "androidx.media3.uc0");
            Class<?> row = load(loader, "androidx.media3.v23");
            Class<?> callback = load(loader, "androidx.media3.kb0");
            Class<?> route = load(loader, "androidx.media3.vb0");
            Class<?> parentInterface = load(loader, "androidx.media3.ac0");
            Class<?> parentScope = load(loader, "androidx.media3.\u0850");
            Class<?> rowCallback = load(loader, "androidx.media3.ct");
            Field parentKind = discriminator(parent);
            Field callbackKind = discriminator(rowCallback);
            // Optional diagnostics, not a required observer ABI gate.
            Field insertionFieldCandidate = null;
            try {
                insertionFieldCandidate = SidebarAbiReflection.requireField(
                        composer, "\u079f", boolean.class, false);
            } catch (Throwable ignored) {}
            final Field insertionField = insertionFieldCandidate;
            Method parentMethod = parent.getDeclaredMethod("\u0528", Object.class, Object.class, Object.class);
            Method rowMethod = row.getDeclaredMethod("\u052c", callback, int.class, String.class,
                    int.class, long.class, composer, int.class, int.class);
            if (!parentInterface.isInterface() || !callback.isInterface() || !route.isInterface()
                    || !parentInterface.isAssignableFrom(parent)
                    || !callback.isAssignableFrom(rowCallback)
                    || !finalPublic(parentMethod.getModifiers()) || Modifier.isStatic(parentMethod.getModifiers())
                    || parentMethod.getReturnType() != Object.class
                    || !finalPublic(rowMethod.getModifiers()) || !Modifier.isStatic(rowMethod.getModifiers())
                    || rowMethod.getReturnType() != void.class
                    || !Modifier.isPublic(parent.getDeclaredConstructor(route, callback, int.class).getModifiers())
                    || !Modifier.isPublic(rowCallback.getDeclaredConstructor(route, callback, int.class).getModifiers())) {
                log("state=ABI_MISMATCH");
                return;
            }
            // Match independently verified methods, not all overloads or a guessed method name.
            // Neither callback modifies hook parameters, host return values, slots, or navigation.
            rowHook = XposedBridge.hookMethod(rowMethod, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!isActive() || MATCHER.current() == null) return;
                    try {
                        Object[] args = param.args;
                        if (args == null || args.length != 8 || args[0] == null
                                || args[0].getClass() != rowCallback || !(args[1] instanceof Integer)) return;
                        MATCHER.row(args[5], callbackKind.getInt(args[0]), (Integer) args[1], !param.hasThrowable());
                    } catch (Throwable ignored) {
                        // Never forward the throwable or its message; malformed observations are discarded.
                        MATCHER.clear();
                    }
                }
            });
            parentHook = XposedBridge.hookMethod(parentMethod, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!isActive()) return;
                    try {
                        Object[] args = param.args;
                        int selector = parentKind.getInt(param.thisObject);
                        Object matchingComposer = args != null && args.length == 3
                                && parentScope.isInstance(args[0]) && composer.isInstance(args[1])
                                && args[2] instanceof Integer ? args[1] : null;
                        // Report only whether the known target parent was already
                        // observed before native installation, never IDs or key values.
                        if (selector == 1 && matchingComposer != null && insertionField != null) {
                            try {
                                HostSidebarNativeExperiment.noteObservedParent(
                                        insertionField.getBoolean(matchingComposer));
                            } catch (Throwable ignored) {}
                        }
                        // A non-target nested parent masks any enclosing selector1 scope.
                        SidebarObservationMatcher.Scope token = MATCHER.begin(selector, matchingComposer);
                        param.setObjectExtra(TOKEN, token);
                    } catch (Throwable ignored) { MATCHER.clear(); }
                }
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object token = param.getObjectExtra(TOKEN);
                        if (!(token instanceof SidebarObservationMatcher.Scope)) return;
                        SidebarObservationMatcher.Result result = MATCHER.end(
                                (SidebarObservationMatcher.Scope) token, !param.hasThrowable());
                        if (isActive() && result == SidebarObservationMatcher.Result.MATCHED) {
                            HostSidebarNativeExperiment.noteObservedSequence();
                        }
                        if (isActive() && result != null && LOGGED.add(result)) {
                            // At most one message per result per Activity start; no composer IDs or text.
                            log("state=" + result.name());
                        }
                    } catch (Throwable ignored) { MATCHER.clear(); }
                }
            });
            activity.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, Bundle state) {}
                @Override public void onActivityStarted(Activity a) {}
                @Override public void onActivityResumed(Activity a) {}
                @Override public void onActivityPaused(Activity a) {}
                @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
                @Override public void onActivityStopped(Activity a) { onStopped(a); }
                @Override public void onActivityDestroyed(Activity a) { onStopped(a); }
            });
            installed = true;
            log("state=INSTALLED_READ_ONLY");
        } catch (Throwable unavailable) {
            unhook(parentHook);
            unhook(rowHook);
            log("state=UNAVAILABLE");
        }
    }

    /** Observe early bodies even if no started Activity can yet accept a new row. */
    public static void onCreating(Activity activity) {
        if (!installed || !mainThread() || active.get() == activity) return;
        active = new WeakReference<>(activity);
        MATCHER.clear();
        LOGGED.clear();
        log("state=CREATING");
    }

    public static void onStarted(Activity activity) {
        if (!installed || !mainThread()) return;
        if (active.get() != activity) {
            active = new WeakReference<>(activity);
            MATCHER.clear();
            LOGGED.clear();
        }
        log("state=STARTED");
    }

    public static void onStopped(Activity activity) {
        if (!mainThread() || active.get() != activity) return;
        active.clear();
        MATCHER.clear();
        LOGGED.clear();
        log("state=STOPPED");
    }

    private static boolean mainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static boolean isActive() {
        return installed && mainThread() && active.get() != null;
    }

    private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Field discriminator(Class<?> owner) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(DISCRIMINATOR);
        if (field.getType() != int.class || !finalPublic(field.getModifiers())
                || Modifier.isStatic(field.getModifiers())) throw new NoSuchFieldException();
        return field;
    }

    private static boolean finalPublic(int modifiers) {
        return Modifier.isPublic(modifiers) && Modifier.isFinal(modifiers);
    }

    private static void unhook(XC_MethodHook.Unhook hook) {
        if (hook != null) {
            try { hook.unhook(); } catch (Throwable ignored) {}
        }
    }

    private static void log(String state) {
        try { XposedBridge.log("SaltNeteaseHook: SIDEBAR_OBSERVED " + state); }
        catch (Throwable ignored) {}
    }
}
