package local.salt.netease;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;
import local.salt.netease.host.HostObservationRegistry;
import local.salt.netease.host.HostServiceKeeper;
import local.salt.netease.host.Salt1300Contract;
import local.salt.netease.host.SaltPlayer1300Adapter;
import local.salt.netease.diagnostics.PlaybackDiagnostics;
import local.salt.netease.handoff.HostBridgeConnector;

/** Installs the online-music entry into Salt Player's verified main activity. */
public final class SaltNeteaseHook implements IXposedHookLoadPackage {
    static final String TARGET_PACKAGE = "com.salt.music";
    static final String MAIN_ACTIVITY = "com.salt.music.ui.MainActivity";
    private static final long TARGET_VERSION_CODE = 2026122201L;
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
        try {
            XposedHelpers.findAndHookMethod(MAIN_ACTIVITY, loadPackageParam.classLoader,
                    "onStart", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
                    initializeForSupportedHost(activity);
                }
            });
            XposedHelpers.findAndHookMethod(MAIN_ACTIVITY, loadPackageParam.classLoader,
                    "onDestroy", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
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
            XposedBridge.log(TAG + ": installed for Salt Player 13.0.0 (2026122201)");
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + ": initialization failed");
            XposedBridge.log(throwable);
        }
    }

    private static synchronized void initializeForSupportedHost(Activity activity) {
        if (initialized || unsupported) {
            if (initialized) {
                HostUi.attach(activity);
                HostBridgeConnector.connect(activity);
                runRequestedLocalProbe(activity);
            }
            return;
        }
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(
                    TARGET_PACKAGE, 0);
            long versionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            if (versionCode != TARGET_VERSION_CODE) {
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
                    "versionCode=" + versionCode);
            ClassLoader classLoader = activity.getClassLoader();
            HostObservationRegistry.beginHostInitialization(true);
            installObserverHooks(classLoader);
            initialized = true;
            HostUi.attach(activity);
            HostServiceKeeper.connect(activity);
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

    private static void installObserverHooks(ClassLoader classLoader) {
        boolean queue = installHook("queue publication", () -> XposedHelpers.findAndHookMethod(
                Salt1300Contract.QUEUE_CLASS, classLoader, Salt1300Contract.QUEUE_PUBLICATION,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        SaltPlayer1300Adapter.onHostQueueChanged();
                    }
                }));
        HostObservationRegistry.setQueueObservation(queue);
        boolean playback = installHook("playback publication", () -> XposedHelpers.findAndHookMethod(
                Salt1300Contract.CONTROLLER_CLASS, classLoader,
                Salt1300Contract.PLAYBACK_PUBLICATION, boolean.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        SaltPlayer1300Adapter.onHostPlaybackChanged();
                    }
                }));
        boolean mediaSession = installHook("media session publication", () -> XposedHelpers.findAndHookMethod(
                Salt1300Contract.MEDIA_SESSION_CLASS, classLoader,
                Salt1300Contract.MEDIA_SESSION_PUBLICATION,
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
