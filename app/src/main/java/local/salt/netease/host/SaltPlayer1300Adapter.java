package local.salt.netease.host;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Bundle;
import android.net.Uri;
import local.salt.netease.handoff.HandoffContract;
import android.os.Looper;
import android.os.SystemClock;
import android.media.AudioManager;
import android.media.AudioDeviceInfo;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import local.salt.netease.playback.HostAdapter;
import local.salt.netease.playback.HostCapabilities;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;
import local.salt.netease.diagnostics.PlaybackDiagnostics;

/** Android/Xposed boundary; request recovery and receipt rules live in HostRecoveryController. */
public class SaltPlayer1300Adapter implements HostAdapter {
    private static final String TARGET_PACKAGE = "com.salt.music";
    private static final String MUSIC_SERVICE = "com.salt.music.service.MusicService";
    private static final CopyOnWriteArrayList<SaltPlayer1300Adapter> ACTIVE_ADAPTERS =
            new CopyOnWriteArrayList<>();

    private final Context context;
    private final Handler mainHandler;
    private final RealHost host;
    private final HostRecoveryController recovery;
    private volatile boolean closed;
    private volatile int requestGeneration;
    private int outputProbeGeneration = -1;
    private int outputProbeAttempts;
    private boolean outputProbePending;
    private int decoderPoll = -1;

    public SaltPlayer1300Adapter(Context context) {
        Context applicationContext = context.getApplicationContext();
        this.context = applicationContext == null ? context : applicationContext;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.host = new RealHost(this.context, context.getClassLoader());
        this.recovery = new HostRecoveryController(host);
        ACTIVE_ADAPTERS.addIfAbsent(this);
        loadOutputProtectionPreference();
        PlaybackDiagnostics.success(null, null,
                PlaybackDiagnostics.Stage.HOST_ADAPTER_INITIALIZED, 0L,
                "adapter=SaltPlayer1300Adapter");
    }

    /** One ordinary configuration read for the exact observed host ABI; never
     * block its main playback thread on the bridge process. A failed read is disabled. */
    private void loadOutputProtectionPreference() {
        if (host.contract == null || host.contract.versionCode != 2026122401L) return;
        Thread worker = new Thread(() -> {
            try {
                Bundle config = context.getContentResolver().call(
                        Uri.parse("content://" + HandoffContract.MANIFEST_AUTHORITY),
                        OutputProtectionPreferences.READ_METHOD, null, null);
                boolean enabled = config != null &&
                        config.getBoolean(OutputProtectionPreferences.REQUESTED_KEY, false);
                mainHandler.post(() -> {
                    if (!closed && HostObservationRegistry.getContract() == host.contract) {
                        recovery.setOutputProtectionEnabled(enabled);
                    }
                });
            } catch (RuntimeException unavailable) {
                // Default disabled; configuration availability is not playback evidence.
            }
        }, "SaltNeteaseOutputProtectionConfig");
        worker.start();
    }

    @Override
    public HostCapabilities getCapabilities() {
        return recovery.getCapabilities();
    }

    @Override
    public void submit(QueueSnapshot snapshot, Callback callback) {
        int generation = ++requestGeneration;
        post(adapter -> adapter.recovery.submit(snapshot, callback));
        pollReadiness(generation, 0);
    }

    @Override
    public void cancel(String requestId) {
        requestGeneration++;
        HostMetadataBindings.clear();
        post(adapter -> adapter.recovery.cancel(requestId));
    }

    @Override
    public void toggle() {
        control("com.salt.music.play_or_pause");
    }

    @Override
    public void next() {
        control("com.salt.music.next");
    }

    @Override
    public void previous() {
        control("com.salt.music.previous");
    }

    @Override
    public void pause() {
        try {
            host.pause();
        } catch (Throwable error) {
            throw new IllegalStateException("无法暂停椒盐原生播放", error);
        }
    }

    public void setQueueMode(int mode) {
        try {
            host.setQueueMode(mode);
        } catch (Throwable error) {
            XposedBridge.log("SaltNeteaseHook: queue mode change failed");
            XposedBridge.log(error);
        }
    }

    @Override
    public void close() {
        closed = true;
        requestGeneration++;
        ACTIVE_ADAPTERS.remove(this);
        HostMetadataBindings.clear();
        mainHandler.post(recovery::close);
    }

    public static void onHostQueueChanged() {
        postActive(adapter -> adapter.recovery.onHostQueueChanged());
    }

    public static void onHostPlaybackChanged() {
        postActive(adapter -> adapter.recovery.onHostPlaybackChanged());
    }

    public static void onHostServiceStarted() {
        postActive(adapter -> adapter.recovery.onHostServiceStarted());
    }

    protected final void startLegacyUri(String uri) {
        if (HostObservationRegistry.getContract() == null) {
            throw new IllegalStateException("椒盐宿主版本不受支持");
        }
        validateUri(uri);
        Intent intent = new Intent();
        intent.setClassName(TARGET_PACKAGE, MUSIC_SERVICE);
        intent.setAction("com.salt.music.play_by_uri");
        intent.putExtra("extra_uri", uri);
        ComponentName component = context.startService(intent);
        if (component == null) {
            throw new IllegalStateException("椒盐音乐播放服务未能启动");
        }
    }

    private void control(String action) {
        try {
            host.startService(action);
        } catch (Throwable error) {
            // Controls are best-effort; a dead/restarted host must not break online browsing.
            XposedBridge.log("SaltNeteaseHook: host control unavailable");
        }
    }

    private void post(AdapterAction action) {
        if (closed) {
            return;
        }
        mainHandler.post(() -> {
            if (!closed) {
                try {
                    action.run(this);
                    maybeScheduleOutputProbe();
                } catch (Throwable error) {
                    XposedBridge.log("SaltNeteaseHook: host request failed safely");
                }
            }
        });
    }

    /** Observe (never redispatch) a few times after an output mismatch. */
    private void maybeScheduleOutputProbe() {
        int generation = requestGeneration;
        if (host.decoderCurrent && !closed) scheduleDecoderProbe(generation);
        if (outputProbeGeneration != generation) {
            outputProbeGeneration = generation;
            outputProbeAttempts = 0;
            outputProbePending = false;
        }
        if (!recovery.isOutputUnconfirmed()) {
            outputProbeAttempts = 0;
            return;
        }
        // Only an expressly enabled experimental guard observes long enough for
        // its four-second threshold; still a finite, request-bound probe.
        int maxAttempts = recovery.isOutputProtectionEnabled() ? 6 : 3;
        if (outputProbePending || outputProbeAttempts >= maxAttempts || closed) return;
        outputProbePending = true;
        mainHandler.postDelayed(() -> {
            if (closed || generation != requestGeneration) return;
            outputProbePending = false;
            outputProbeAttempts++;
            recovery.observeOutputIfUnconfirmed();
            maybeScheduleOutputProbe();
        }, 750L);
    }

    private void scheduleDecoderProbe(int generation) {
        if (closed || generation != requestGeneration || decoderPoll == generation) return;
        decoderPoll = generation;
        mainHandler.postDelayed(() -> {
            if (closed || generation != requestGeneration) return;
            decoderPoll = -1;
            // A transient revoked lease must not stop re-observing the same confirmed track.
            // The controller returns false on pause, stale entry, replacement, or timeout.
            if (recovery.renewCurrentDecoder()) scheduleDecoderProbe(generation);
        }, 2500L);
    }

    private static void postActive(AdapterAction action) {
        for (SaltPlayer1300Adapter adapter : ACTIVE_ADAPTERS) {
            adapter.post(action);
        }
    }

    private void pollReadiness(int generation, int attempt) {
        if (closed || generation != requestGeneration || attempt >= 25) {
            return;
        }
        mainHandler.postDelayed(() -> {
            if (closed || generation != requestGeneration) {
                return;
            }
            recovery.onHostServiceStarted();
            maybeScheduleOutputProbe();
            pollReadiness(generation, attempt + 1);
        }, 200L);
    }

    private static void validateUri(String uri) {
        if (uri == null || !(uri.startsWith("https://") || uri.startsWith("file://")
                || uri.startsWith("content://"))) {
            throw new IllegalArgumentException("仅支持 HTTPS、本地文件或内容 Uri");
        }
    }

    private interface AdapterAction {
        void run(SaltPlayer1300Adapter adapter);
    }

    /** The only adapter location which invokes obfuscated controller/song/service entry points. */
    private static final class RealHost implements HostRecoveryController.Host {
        private final Context context;
        private final ClassLoader classLoader;
        private final Salt1300HostStateReader stateReader;
        private final SaltHostContract contract;
        private final Object initializationLock = new Object();

        private volatile Class<?> controllerClass;
        private Class<?> hostSongClass;
        private Method submitMethod;
        private Throwable contractError;
        private String loggedContractError;
        private String lastReadiness;
        private String lastOutputLogKey;
        private HostDirectDiagnostics.Binding directDiagnostics;
        private boolean directDiagnosticsResolved;
        private long lastOutputLogMs;

        RealHost(Context context, ClassLoader classLoader) {
            this.context = context;
            this.classLoader = classLoader;
            this.contract = HostObservationRegistry.getContract();
            this.stateReader = new Salt1300HostStateReader(classLoader, contract);
        }

        @Override
        public HostCapabilities getCapabilities() {
            if (contract == null || HostObservationRegistry.getContract() != contract) {
                return HostObservationRegistry.capabilities(false);
            }
            initializeContract();
            return HostObservationRegistry.capabilities(contractError == null);
        }

        @Override
        public Object getReadinessToken() throws Exception {
            requireContract();
            boolean serviceReady = HostObservationRegistry.isServiceReady();
            Object initialized = XposedHelpers.callStaticMethod(
                    controllerClass, contract.CONTROLLER_READY);
            Object controller = XposedHelpers.getStaticObjectField(
                    controllerClass, contract.CONTROLLER_INSTANCE);
            Object queueFlow = XposedHelpers.getStaticObjectField(
                    controllerClass, contract.QUEUE_FLOW);
            Object queueValue = queueFlow == null ? null
                    : XposedHelpers.callMethod(queueFlow, "getValue");
            String readiness = "service=" + serviceReady + " transitionIdle=" + initialized
                    + " controller=" + (controller != null) + " queue=" + (queueValue != null);
            if (!readiness.equals(lastReadiness)) {
                lastReadiness = readiness;
                XposedBridge.log("SaltNeteaseHook: readiness " + readiness);
            }
            if (!serviceReady || !Boolean.TRUE.equals(initialized)) {
                return null;
            }
            if (controller == null || queueValue == null) {
                return null;
            }
            return controller;
        }

        @Override
        public void requestReadiness() throws Exception {
            XposedBridge.log("SaltNeteaseHook: waiting for bound MusicService/controller readiness");
            HostServiceKeeper.request(context);
        }

        @Override
        public void submit(QueueSnapshot snapshot) throws Exception {
            requireContract();
            Object controller = XposedHelpers.getStaticObjectField(
                    controllerClass, contract.CONTROLLER_INSTANCE);
            if (controller == null) {
                throw new IllegalStateException("Salt controller is not ready");
            }
            List<Object> hostSongs = new ArrayList<>(snapshot.getEntries().size());
            long now = System.currentTimeMillis();
            int position = 0;
            for (QueueEntry entry : snapshot.getEntries()) {
                HostSongSpec spec = HostSongSpec.from(entry, position++, now);
                Object[] arguments = spec.toConstructorArguments();
                long started = System.nanoTime();
                hostSongs.add(hostSongClass.getConstructor(HostSongSpec.CONSTRUCTOR_TYPES)
                        .newInstance(arguments));
                PlaybackDiagnostics.success(snapshot.getRequestId(), entry.getEntryId(),
                        PlaybackDiagnostics.Stage.HOST_SONG_CREATED,
                        (System.nanoTime() - started) / 1_000_000L,
                        "size=" + entry.getSize() + " durationMs=" + entry.getSong().getDurationMs());
            }
            HostMetadataBindings.bind(snapshot, hostSongs);
            try {
                submitMethod.invoke(null, controller, hostSongs, snapshot.getStartIndex(), 0L, 0L, 16);
            } catch (Exception error) {
                HostMetadataBindings.clear();
                throw error;
            }
        }

        @Override
        public HostStateSnapshot readState() throws Exception {
            requireContract();
            return stateReader.read();
        }

        @Override
        public void pause() throws Exception {
            requireContract();
            XposedHelpers.callStaticMethod(controllerClass, contract.PAUSE);
        }

        void setQueueMode(int mode) throws Exception {
            requireContract();
            Class<?> modeClass = XposedHelpers.findClass(
                    contract.PLAYBACK_MODE_CLASS, classLoader);
            String name = mode == 1 ? "REPEAT_ONE" : mode == 2 ? "RANDOM" : "CIRCLE";
            Object value = null;
            // R8 renames enum fields; Enum.name() retains the actual semantic label.
            for (Object candidate : modeClass.getEnumConstants()) {
                if (name.equals(((Enum<?>) candidate).name())) {
                    value = candidate;
                    break;
                }
            }
            if (value == null) throw new IllegalStateException("椒盐播放模式不可用");
            XposedHelpers.callStaticMethod(controllerClass, contract.CHANGE_PLAYBACK_MODE,
                    new Class<?>[]{modeClass}, value);
        }

        @Override
        public String getDiagnosticHint() {
            if (contract == null || HostObservationRegistry.getContract() != contract) {
                return "宿主版本开关未启用";
            }
            initializeContract();
            if (contractError == null) {
                return "";
            }
            String message = contractError.getMessage();
            return contractError.getClass().getSimpleName()
                    + (message == null ? "" : ":" + message);
        }

        @Override
        public void onHostError(String stage, Throwable error) {
            // Throwable messages can contain a signed audio URL. Log type only here.
            XposedBridge.log("SaltNeteaseHook: host stage failed=" + stage
                    + " errorType=" + error.getClass().getSimpleName());
        }

        @Override
        public void onHostReceipt(local.salt.netease.playback.PlaybackReceipt receipt) {
            XposedBridge.log("SaltNeteaseHook: receipt=" + receipt.getState());
        }

        private boolean decoderCurrent;

        @Override public void onDecoder(QueueSnapshot queue, QueueEntry entry) {
            if (contract == null || contract.versionCode != 2026122401L) return;
            decoderCurrent = entry != null && entry.getAudioUri() != null
                    && entry.getAudioUri().startsWith("content://local.salt.netease.audio/");
            HostFdTraceExperiment.observeDecoder(decoderCurrent ? queue : null, decoderCurrent ? entry : null);
        }

        @Override
        public void onDescriptorCurrent(QueueSnapshot snapshot, QueueEntry entry,
                                        boolean playing, boolean buffering) {
            HostFdTraceExperiment.current(entry == null ? null : entry.getAudioUri(),
                    snapshot == null ? null : snapshot.getQueueId(),
                    entry == null ? null : entry.getEntryId(), playing, buffering);
        }

        @Override
        public void onHostState(HostStateSnapshot state, boolean queueMatches) {
            String key = " queueMatches=" + queueMatches + " controllerPlaying=" + state.controllerPlaying
                    + " outputActive=" + state.outputActive + " buffering=" + state.buffering
                    + " playbackAvailable=" + state.playbackAvailable;
            long now = SystemClock.elapsedRealtime();
            if (key.equals(lastOutputLogKey) && now - lastOutputLogMs < 2000L) return;
            lastOutputLogKey = key;
            lastOutputLogMs = now;
            String detail = "host queue count=" + state.normalSongIds.size() + key
                    + " positionMs=" + state.positionMs + " processImportance="
                    + local.salt.netease.diagnostics.ProcessImportance.current();
            if (contract != null && contract.versionCode == 2026122401L
                    && HostObservationRegistry.getContract() == contract) {
                if (!directDiagnosticsResolved) {
                    directDiagnosticsResolved = true;
                    directDiagnostics = HostDirectDiagnostics.forContract(contract, classLoader);
                }
                detail += " " + (directDiagnostics != null ? directDiagnostics.observe()
                        : HostDirectDiagnostics.unknown());
            }
            // Public Android observations are independent of the host output flag.
            // isMusicActive is system-wide, and connected route types are not proof of
            // the active route or of audible PCM. Never change volume or audio focus.
            try {
                AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (manager != null) {
                    java.util.Set<Integer> outputTypes = new java.util.TreeSet<>();
                    for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                        outputTypes.add(device.getType());
                    }
                    detail += " systemMusicActive=" + manager.isMusicActive()
                            + " musicVolume=" + manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                            + "/" + manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            + " musicMuted=" + manager.isStreamMute(AudioManager.STREAM_MUSIC)
                            + " connectedOutputTypes=" + outputTypes;
                }
            } catch (Throwable unavailable) {
                detail += " systemAudioObservation=unavailable";
            }
            XposedBridge.log("SaltNeteaseHook: " + detail);
            PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.HOST_OUTPUT_OBSERVED,
                    PlaybackDiagnostics.Outcome.SUCCESS, 0L, detail, null);
        }

        void startService(String action) {
            if (contract == null || HostObservationRegistry.getContract() != contract) {
                throw new IllegalStateException("椒盐宿主版本不受支持");
            }
            Intent intent = new Intent();
            intent.setClassName(TARGET_PACKAGE, MUSIC_SERVICE);
            intent.setAction(action);
            ComponentName component = context.startService(intent);
            if (component == null) {
                throw new IllegalStateException("椒盐音乐播放服务未能启动");
            }
        }

        private void requireContract() throws Exception {
            if (contract == null || HostObservationRegistry.getContract() != contract) {
                throw new IllegalStateException("椒盐宿主版本不受支持");
            }
            initializeContract();
            if (contractError != null) {
                throw new IllegalStateException("椒盐播放控制不可用", contractError);
            }
        }

        private void initializeContract() {
            if (controllerClass != null) {
                return;
            }
            synchronized (initializationLock) {
                if (controllerClass != null) {
                    return;
                }
                try {
                    Class<?> candidate = XposedHelpers.findClass(
                            contract.CONTROLLER_CLASS, classLoader);
                    hostSongClass = XposedHelpers.findClass(
                            contract.HOST_SONG_CLASS, classLoader);
                    hostSongClass.getConstructor(HostSongSpec.CONSTRUCTOR_TYPES);
                    submitMethod = candidate.getMethod(contract.SUBMIT_QUEUE,
                            candidate, List.class, int.class, long.class, long.class,
                            int.class);
                    if (!java.lang.reflect.Modifier.isStatic(submitMethod.getModifiers())
                            || submitMethod.getReturnType() != void.class) {
                        throw new NoSuchMethodException("invalid host queue submission signature");
                    }
                    stateReader.validateQueueContract(candidate);
                    contractError = null;
                    controllerClass = candidate;
                } catch (Throwable error) {
                    controllerClass = null;
                    hostSongClass = null;
                    submitMethod = null;
                    contractError = error;
                    String signature = error.getClass().getName() + ":" + error.getMessage();
                    if (!signature.equals(loggedContractError)) {
                        loggedContractError = signature;
                        XposedBridge.log("SaltNeteaseHook: host contract initialization failed: "
                                + signature);
                        XposedBridge.log(error);
                    }
                }
            }
        }
    }
}
