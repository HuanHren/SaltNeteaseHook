package local.salt.netease;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import local.salt.netease.host.HostObservationRegistry;
import local.salt.netease.host.HostSidebarObservation;
import local.salt.netease.host.HostSidebarNativeExperiment;
import local.salt.netease.host.HostFdTraceExperiment;
import local.salt.netease.host.HostMetadataHooks;
import local.salt.netease.host.HostServiceKeeper;
import local.salt.netease.host.SaltHostContract;
import local.salt.netease.host.SaltPlayer1300Adapter;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import local.salt.netease.handoff.HostBridgeConnector;

/** Installs the online-music entry into Salt Player's verified main activity. */
public final class SaltNeteaseHook implements IXposedHookLoadPackage {
    static final String TARGET_PACKAGE = "com.salt.music";
    static final String MAIN_ACTIVITY = "com.salt.music.ui.MainActivity";
    private static final String TAG = "SaltNeteaseHook";
    private static boolean initialized;
    private static boolean unsupported;

    @Override
    public void handleLoadPackage(LoadPackageParam loadPackageParam) {
        if (!TARGET_PACKAGE.equals(loadPackageParam.packageName)
                || !TARGET_PACKAGE.equals(loadPackageParam.processName)) {
            return;
        }
        PlaybackDiagnostics.configureProcess(TARGET_PACKAGE);
        PlaybackDiagnostics.success(null, null,
                PlaybackDiagnostics.Stage.MODULE_LOADED, 0L, "entry=handleLoadPackage");
        // Independent of the player adapter and floating entry. Either early hook can be
        // unavailable without preventing the original onStart initialization below.
        installHook("sidebar application preparation", () -> XposedHelpers.findAndHookMethod(
                "com.salt.music.App", loadPackageParam.classLoader, "onCreate", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Application app = (Application) param.thisObject;
                        try {
                            HostSidebarNativeExperiment.prepare(app,
                                    SaltHostContract.forVersion(hostVersionCode(app)));
                        } catch (Throwable ignored) {
                            XposedBridge.log(TAG + ": SIDEBAR_NATIVE state=EARLY_PREPARE_UNAVAILABLE");
                        }
                    }
                }));
        installHook("sidebar activity preparation", () -> XposedHelpers.findAndHookMethod(
                MAIN_ACTIVITY, loadPackageParam.classLoader, "onCreate", Bundle.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Activity activity = (Activity) param.thisObject;
                        try {
                            SaltHostContract contract = SaltHostContract.forVersion(hostVersionCode(activity));
                            HostSidebarObservation.install(activity, activity.getClassLoader(), contract);
                            HostSidebarObservation.onCreating(activity);
                            HostSidebarNativeExperiment.beforeCreate(activity, contract);
                        } catch (Throwable ignored) {
                            XposedBridge.log(TAG + ": SIDEBAR_NATIVE state=EARLY_ACTIVITY_UNAVAILABLE");
                        }
                    }
                }));
        // Detect manual interaction without intercepting gestures or altering the host UI.
        // If unavailable, late refresh stays disabled and the floating entrance remains.
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onUserInteraction", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.thisObject;
                    if (MAIN_ACTIVITY.equals(a.getClass().getName())) {
                        HostSidebarNativeExperiment.onUserInteraction(a);
                    }
                }
            });
            HostSidebarNativeExperiment.interactionObservationAvailable();
        } catch (Throwable ignored) {
            XposedBridge.log(TAG + ": SIDEBAR_NATIVE state=INTERACTION_OBSERVATION_UNAVAILABLE");
        }
        try {
            XposedHelpers.findAndHookMethod(MAIN_ACTIVITY, loadPackageParam.classLoader,
                    "onStart", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
                    initializeForSupportedHost(activity);
                    HostSidebarObservation.onStarted(activity);
                    HostSidebarNativeExperiment.onStarted(activity);
                }
            });
            XposedHelpers.findAndHookMethod(MAIN_ACTIVITY, loadPackageParam.classLoader,
                    "onDestroy", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
                    HostSidebarObservation.onStopped(activity);
                    HostSidebarNativeExperiment.onStopped(activity);
                    HostUi.detach(activity);
                }
                 });
            XposedHelpers.findAndHookMethod(MAIN_ACTIVITY, loadPackageParam.classLoader,
                    "onNewIntent", Intent.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
                    initializeForSupportedHost(activity);
                }
            });
            XposedBridge.log(TAG + ": lifecycle hooks installed; host ABI checked on start");
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + ": initialization failed");
            XposedBridge.log(throwable);
        }
    }

    private static long hostVersionCode(Context context) throws PackageManager.NameNotFoundException {
        PackageInfo info = context.getPackageManager().getPackageInfo(TARGET_PACKAGE, 0);
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static synchronized void initializeForSupportedHost(Activity activity) {
        if (initialized || unsupported) {
            if (initialized) {
                HostUi.attach(activity);
                // Bounded retries may have been exhausted while the Activity was away.
                // Re-arm only on the ordinary supported host lifecycle, not a background timer.
                HostServiceKeeper.rearmExisting();
                HostBridgeConnector.connect(activity);
                runRequestedLocalProbe(activity);
            }
            return;
        }
        try {
            long versionCode = hostVersionCode(activity);
            SaltHostContract contract = SaltHostContract.forVersion(versionCode);
            if (contract == null) {
                unsupported = true;
                HostObservationRegistry.beginHostInitialization(false);
                PlaybackDiagnostics.record(null, null,
                        PlaybackDiagnostics.Stage.HOST_VERSION_CHECKED,
                        PlaybackDiagnostics.Outcome.FAILED, 0L,
                        "versionCode=" + versionCode, null);
                XposedBridge.log(TAG + ": unsupported Salt Player version");
                return;
            }
            PlaybackDiagnostics.success(null, null,
                    PlaybackDiagnostics.Stage.HOST_VERSION_CHECKED, 0L,
                    "versionCode=" + versionCode + " profile=" + contract.versionName);
            ClassLoader classLoader = activity.getClassLoader();
            HostObservationRegistry.beginHostInitialization(contract);
            installObserverHooks(classLoader, contract);
            HostMetadataHooks.install(activity, classLoader, contract);
            HostSidebarObservation.install(activity, classLoader, contract);
            // A failure to prepare the opt-in experiment must never block the floating entry.
            try {
                HostSidebarNativeExperiment.prepare(activity.getApplication(), contract);
            } catch (Throwable error) {
                XposedBridge.log(TAG + ": SIDEBAR_NATIVE state=PREPARE_UNAVAILABLE:"
                        + error.getClass().getSimpleName());
            }
            try {
                HostFdTraceExperiment.prepare(activity, classLoader, contract);
            } catch (Throwable ignored) {
                XposedBridge.log(TAG + ": FD_TRACE setup unavailable");
            }
            initialized = true;
            HostUi.attach(activity);
            HostBridgeConnector.connect(activity);
            runRequestedLocalProbe(activity);
        } catch (PackageManager.NameNotFoundException error) {
            unsupported = true;
            HostObservationRegistry.beginHostInitialization(false);
            XposedBridge.log(TAG + ": Salt Player package information unavailable");
        } catch (Throwable error) {
            XposedBridge.log(TAG + ": host initialization failed");
            XposedBridge.log(error);
        }
    }

    private static void runRequestedLocalProbe(Activity activity) {
        if (!LocalQueueProbe.isEnabled()) {
            return;
        }
        Intent intent = activity.getIntent();
        int kind = intent.getIntExtra("local.salt.netease.LOCAL_QUEUE_PROBE", -1);
        if (kind >= 0) {
            intent.removeExtra("local.salt.netease.LOCAL_QUEUE_PROBE");
            HostUi.runLocalProbe(activity, kind);
        }
        String control = intent.getStringExtra("local.salt.netease.HOST_CONTROL");
        if (control != null) {
            intent.removeExtra("local.salt.netease.HOST_CONTROL");
            HostUi.runControl(activity, control);
        }
    }

    private static void installObserverHooks(ClassLoader classLoader, SaltHostContract contract) {
        boolean queue = installHook("queue publication", () -> XposedHelpers.findAndHookMethod(
                contract.QUEUE_CLASS, classLoader, contract.QUEUE_PUBLICATION,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        SaltPlayer1300Adapter.onHostQueueChanged();
                    }
                }));
        HostObservationRegistry.setQueueObservation(queue);
        boolean playback = installHook("playback publication", () -> XposedHelpers.findAndHookMethod(
                contract.CONTROLLER_CLASS, classLoader,
                contract.PLAYBACK_PUBLICATION, boolean.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        SaltPlayer1300Adapter.onHostPlaybackChanged();
                    }
                }));
        boolean mediaSession = installHook("media session publication", () -> XposedHelpers.findAndHookMethod(
                contract.MEDIA_SESSION_CLASS, classLoader,
                contract.MEDIA_SESSION_PUBLICATION,
                "android.support.v4.media.session.PlaybackStateCompat", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        SaltPlayer1300Adapter.onHostPlaybackChanged();
                    }
                }));
        HostObservationRegistry.setPlaybackObservation(playback || mediaSession);
        installHook("service creation", () -> XposedHelpers.findAndHookMethod(
                TARGET_PACKAGE + ".service.MusicService", classLoader, "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        HostObservationRegistry.setServiceReady(true);
                        SaltPlayer1300Adapter.onHostServiceStarted();
                    }
                }));
        boolean service = installHook("service readiness", () -> XposedHelpers.findAndHookMethod(
                TARGET_PACKAGE + ".service.MusicService", classLoader, "onStartCommand",
                Intent.class, int.class, int.class, new XC_MethodHook() {
                     @Override
                     protected void afterHookedMethod(MethodHookParam param) {
                        HostObservationRegistry.setServiceReady(true);
                        SaltPlayer1300Adapter.onHostServiceStarted();
                     }
                 }));
        HostObservationRegistry.setServiceObservation(service);
        installHook("service teardown", () -> XposedHelpers.findAndHookMethod(
                TARGET_PACKAGE + ".service.MusicService", classLoader, "onDestroy",
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        HostObservationRegistry.setServiceReady(false);
                    }
                }));
    }

    private static boolean installHook(String name, HookInstaller installer) {
        try {
            installer.install();
            return true;
        } catch (Throwable error) {
            XposedBridge.log(TAG + ": observer unavailable: " + name);
            XposedBridge.log(error);
            return false;
        }
    }

    private interface HookInstaller {
        void install();
    }
}
