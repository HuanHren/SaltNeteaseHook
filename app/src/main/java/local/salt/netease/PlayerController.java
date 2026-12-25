package local.salt.netease;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import local.salt.netease.model.AudioSource;
import local.salt.netease.model.Song;
import local.salt.netease.net.NeteaseApi;
import local.salt.netease.playback.PlaybackReceipt;
import local.salt.netease.playback.PlaybackRequest;
import local.salt.netease.playback.PlaybackState;
import local.salt.netease.playback.QueueAudioResolver;
import local.salt.netease.playback.QueueCoordinator;
import local.salt.netease.playback.QueueEntry;
import local.salt.netease.playback.QueueSnapshot;

/** Native-only playback coordinator. No module player, decoder, focus or notification is created. */
final class PlayerController {
    enum PlaybackMode {
        NATIVE_DIRECT,
        NATIVE_CACHE
    }

    interface Listener {
        void onTrackChanged(Song song);

        void onPlaybackState(String state, boolean playing);
    }

    private static final String PREFERENCES = "netease_playback_config";
    private static final String PREF_MODE = "mode";
    private static final String PREF_QUALITY = "quality";
    private static final String[] QUALITY_LEVELS = {
            "standard", "higher", "exhigh", "lossless", "hires",
            "sky", "jymaster", "jyeffect", "dolby"
    };
    private static PlayerController instance;

    static synchronized PlayerController get(Context context) {
        if (instance == null) {
            instance = new PlayerController(context.getApplicationContext());
        }
        return instance;
    }

    private final NeteaseApi api;
    private final NativePlaybackBridge nativeBridge;
    private final AudioCache audioCache;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService nativeQueueWorker = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService nativeQueueScheduler =
            Executors.newSingleThreadScheduledExecutor();
    private final List<Song> queue = new ArrayList<>();
    private final QueueCoordinator queueCoordinator;

    private Listener listener;
    private Song current;
    private PlaybackMode mode;
    private String quality;
    private AudioSource actualSource;
    private int index = -1;
    private long requestGeneration;
    private boolean nativeActive;
    private boolean nativePlaying;
    private String latestState = "未播放";
    private boolean latestPlaying;
    private boolean fmLoading;

    private PlayerController(Context context) {
        api = NeteaseApi.get(context);
        nativeBridge = new NativePlaybackBridge(context);
        audioCache = AudioCache.get(context);
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        mode = readMode();
        quality = readQuality();
        queueCoordinator = new QueueCoordinator(nativeBridge, nativeQueueWorker, main::post,
                nativeQueueScheduler, api::getSessionEpoch, this::onQueueState);
    }

    void setListener(Listener listener) {
        this.listener = listener;
        if (listener != null) {
            listener.onTrackChanged(current);
            listener.onPlaybackState(latestState, latestPlaying);
        }
    }

    String getModeLabel() {
        return mode == PlaybackMode.NATIVE_CACHE ? "椒盐增强·缓存" : "椒盐 DIRECT";
    }

    String cycleMode() {
        mode = mode == PlaybackMode.NATIVE_CACHE
                ? PlaybackMode.NATIVE_DIRECT : PlaybackMode.NATIVE_CACHE;
        preferences.edit().putString(PREF_MODE, mode.name()).apply();
        if (current != null && index >= 0 && index < queue.size()) {
            requestCurrent();
        }
        return getModeLabel();
    }

    String getQualityLabel() {
        return getQualityLabelFor(quality);
    }

    String[] getQualityOptions() {
        return QUALITY_LEVELS.clone();
    }

    String getQuality() {
        return quality;
    }

    String getQualityLabelFor(String level) {
        switch (level) {
            case "standard": return "标准 128K";
            case "higher": return "较高 192K";
            case "exhigh": return "极高 320K";
            case "lossless": return "无损";
            case "hires": return "Hi-Res";
            case "sky": return "高清臻音";
            case "jymaster": return "超清母带";
            case "jyeffect": return "沉浸环绕声";
            case "dolby": return "杜比全景声";
            default: return level;
        }
    }

    String getQualityStatus() {
        if (actualSource == null) {
            return "请求：" + getQualityLabel();
        }
        String actual = actualSource.getLevel() == null || actualSource.getLevel().trim().isEmpty()
                ? "未知" : actualSource.getLevel();
        return "请求：" + getQualityLabel() + " · 实际：" + actual + "/"
                + actualSource.getFormat() + "/" + actualSource.getBitrate() + "bps";
    }

    String setQuality(String next) {
        for (int i = 0; i < QUALITY_LEVELS.length; i++) {
            if (QUALITY_LEVELS[i].equals(next)) {
                quality = next;
                break;
            }
        }
        preferences.edit().putString(PREF_QUALITY, quality).apply();
        if (current != null && index >= 0 && index < queue.size()) {
            requestCurrent();
        } else {
            publishState("请求音质：" + getQualityLabel(), false);
        }
        return getQualityLabel();
    }

    void clearCache() {
        nativeQueueWorker.execute(() -> {
            try {
                long released = audioCache.clear();
                main.post(() -> publishState("已清理缓存 " + formatBytes(released), latestPlaying));
            } catch (Exception error) {
                main.post(() -> publishState("清理缓存失败：" + safeMessage(error), false));
            }
        });
    }

    void play(List<Song> songs, int position) {
        if (songs == null || songs.isEmpty() || position < 0 || position >= songs.size()) {
            return;
        }
        fmLoading = false;
        queue.clear();
        queue.addAll(songs);
        index = position;
        requestCurrent();
    }

    void playFm(List<Song> songs) {
        play(songs, 0);
    }

    void toggle() {
        if (current == null) {
            if (!queue.isEmpty()) {
                index = Math.max(0, Math.min(index, queue.size() - 1));
                requestCurrent();
            }
            return;
        }
        if (nativeActive) {
            try {
                nativeBridge.toggle();
            } catch (Exception error) {
                publishState(safeMessage(error), false);
            }
        }
    }

    void next() {
        if (nativeActive) {
            nativeBridge.next();
        }
    }

    void previous() {
        if (nativeActive) {
            nativeBridge.previous();
        }
    }

    void stop() {
        requestGeneration++;
        queueCoordinator.reset();
        pauseNative();
        current = null;
        actualSource = null;
        fmLoading = false;
        index = -1;
        queue.clear();
        if (listener != null) {
            listener.onTrackChanged(null);
        }
        publishState("已停止", false);
    }

    private void requestCurrent() {
        if (index < 0 || index >= queue.size()) {
            return;
        }
        PlaybackRequest request = PlaybackRequest.create(queue, index, api.getSessionEpoch(),
                mode.name() + ":" + quality);
        QueueAudioResolver resolver = mode == PlaybackMode.NATIVE_CACHE
                ? this::resolveCachedAudio : this::resolveDirectAudio;
        startNativeRequest(request, resolver);
    }

    void playResolvedQueue(PlaybackRequest request) {
        if (request == null) {
            return;
        }
        startNativeRequest(request, song -> QueueAudioResolver.Result.unavailable());
    }

    private void startNativeRequest(PlaybackRequest request, QueueAudioResolver resolver) {
        if (request.getEntries().isEmpty() || request.getStartIndex() < 0
                || request.getStartIndex() >= request.getEntries().size()) {
            publishState("起播位置无效", false);
            return;
        }
        if (queueCoordinator.isDuplicate(request)) {
            return;
        }
        requestGeneration++;
        pauseNative();
        queue.clear();
        for (QueueEntry entry : request.getEntries()) {
            queue.add(entry.getSong());
        }
        index = request.getStartIndex();
        current = queue.get(index);
        actualSource = null;
        nativeActive = false;
        nativePlaying = false;
        if (listener != null) {
            listener.onTrackChanged(current);
        }
        publishState("正在准备椒盐队列…", false);
        queueCoordinator.submit(request, resolver);
    }

    private QueueAudioResolver.Result resolveDirectAudio(Song song) throws Exception {
        AudioSource source = api.songSource(song.getId(), quality);
        if (source == null || source.getUrl() == null || source.getUrl().trim().isEmpty()) {
            return QueueAudioResolver.Result.unavailable();
        }
        return QueueAudioResolver.Result.available(source.getUrl(), 0L, source);
    }

    private QueueAudioResolver.Result resolveCachedAudio(Song song) throws Exception {
        AudioSource source = api.songSource(song.getId(), quality);
        if (source == null || source.getUrl() == null || source.getUrl().trim().isEmpty()) {
            return QueueAudioResolver.Result.unavailable();
        }
        File file = audioCache.obtain(song, source.getUrl(), source.getRequestedLevel(),
                source.getFormat(), api.playbackHeaders(), null);
        return QueueAudioResolver.Result.available(Uri.fromFile(file).toString(), file.length(),
                source);
    }

    private void onQueueState(PlaybackReceipt receipt, QueueSnapshot snapshot) {
        if (receipt == null) {
            return;
        }
        if (snapshot != null && receipt.getEntryId() != null) {
            QueueEntry entry = snapshot.findEntry(receipt.getEntryId());
            if (entry != null) {
                current = entry.getSong();
                actualSource = entry.getAudioSource();
                int originalIndex = queueCoordinator.getOriginalIndex(receipt.getEntryId());
                if (originalIndex >= 0 && originalIndex < queue.size()) {
                    index = originalIndex;
                }
                if (listener != null) {
                    listener.onTrackChanged(current);
                }
            }
        }
        String message;
        boolean playing = false;
        switch (receipt.getState()) {
            case PREPARING:
                message = "正在准备椒盐队列…";
                break;
            case RESOLVING:
                message = "正在解析授权音源…";
                break;
            case DISPATCHING:
                message = "正在提交椒盐队列…";
                break;
            case DISPATCHED:
                message = "已发送，等待椒盐确认";
                break;
            case HOST_ACCEPTED:
                message = "椒盐已接收请求，等待队列确认";
                break;
            case QUEUE_CONFIRMED:
                nativeActive = true;
                int count = snapshot == null ? 0 : snapshot.getEntries().size();
                int skipped = snapshot == null ? 0 : snapshot.getSkippedCount();
                message = "椒盐已接收 " + count + " 首"
                        + (skipped > 0 ? " · 跳过 " + skipped + " 首不可用" : "");
                break;
            case PLAYBACK_CONFIRMED:
                message = "椒盐已确认当前曲目";
                break;
            case PLAYING:
                nativeActive = true;
                nativePlaying = true;
                playing = true;
                message = mode == PlaybackMode.NATIVE_CACHE
                        ? "椒盐原生增强播放中" : "椒盐 DIRECT 播放中";
                break;
            case PAUSED:
                nativeActive = true;
                nativePlaying = false;
                message = "椒盐原生已暂停";
                break;
            case OUTPUT_UNCONFIRMED:
                nativeActive = true;
                nativePlaying = true; // native toggle still pauses the running controller
                message = receipt.getReason().isEmpty() ? "椒盐音频输出未确认" : receipt.getReason();
                break;
            case BUFFERING:
                nativeActive = true;
                nativePlaying = false;
                message = "椒盐缓冲中…";
                break;
            case COMPLETED:
                nativePlaying = false;
                message = "播放完成";
                break;
            case CANCELLED:
                nativeActive = false;
                nativePlaying = false;
                message = "已取消";
                break;
            case TIMEOUT:
                message = "尚未收到椒盐队列确认";
                break;
            case FAILED:
                nativeActive = false;
                nativePlaying = false;
                message = "椒盐队列失败：" + receipt.getReason();
                break;
            case IDLE:
            default:
                nativePlaying = false;
                message = "未播放";
                break;
        }
        publishState(message, playing);
    }

    private void pauseNative() {
        if (!nativeActive) {
            return;
        }
        try {
            nativeBridge.pause();
        } catch (Exception ignored) {
            // A newer queue request replaces the previous native queue when ready.
        }
        nativeActive = false;
        nativePlaying = false;
    }

    private void publishState(String state, boolean playing) {
        latestState = state;
        latestPlaying = playing;
        if (listener != null) {
            listener.onPlaybackState(state, playing);
        }
    }

    private PlaybackMode readMode() {
        String value = preferences.getString(PREF_MODE, PlaybackMode.NATIVE_DIRECT.name());
        try {
            return PlaybackMode.valueOf(value);
        } catch (IllegalArgumentException error) {
            return PlaybackMode.NATIVE_DIRECT;
        }
    }

    private String readQuality() {
        String value = preferences.getString(PREF_QUALITY, "exhigh");
        for (String candidate : QUALITY_LEVELS) {
            if (candidate.equals(value)) {
                return candidate;
            }
        }
        return "exhigh";
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = {"KiB", "MiB", "GiB"};
        int unit = -1;
        do {
            value /= 1024.0;
            unit++;
        } while (value >= 1024.0 && unit < units.length - 1);
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
                ? error.getClass().getSimpleName() : message;
    }
}
