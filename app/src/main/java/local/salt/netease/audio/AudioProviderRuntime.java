package local.salt.netease.audio;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import local.salt.netease.net.NeteaseApi;

/** Process-lifetime owner for resolver, cache, executor and the proxy callback thread. */
public final class AudioProviderRuntime implements AutoCloseable {
    private static final String TAG = "SaltNeteaseAudio";

    public static final String AUTHORITY = "local.salt.netease.audio";
    private static final String PREFS = "authorized_audio_provider";
    private static volatile AudioProviderRuntime instance;

    private final Context context;
    private final ExecutorService ioExecutor;
    private final HandlerThread callbackThread;
    private final AudioBlobStore store;
    private final CacheStorageSettings cacheSettings;
    private final ManagedCacheDirectory.Selection activeStorage;
    private final CacheAccessGate cacheAccess = new CacheAccessGate();
    private final HttpTransport transport;
    private final AudioDownloader downloader;
    private final CachingAudioSourceResolver resolver;
    private final byte[] uriSecret;
    private volatile AudioGrant lastGrant;
    private volatile boolean closed;

    public static AudioProviderRuntime get(Context context) {
        if (instance == null) {
            synchronized (AudioProviderRuntime.class) {
                if (instance == null) {
                    try {
                        Context application = context.getApplicationContext();
                        instance = new AudioProviderRuntime(application != null
                                ? application : context);
                    } catch (IOException e) {
                        throw new IllegalStateException("Cannot initialize authorized audio", e);
                    }
                }
            }
        }
        return instance;
    }

    public AudioProviderRuntime(Context context) throws IOException {
        this(context, new NcmAudioSourceResolver(local.salt.netease.net.ModuleNeteaseClient.get(context),
                NeteaseApi.get(context)));
    }

    /** Constructor for host integration with a richer resolver carrying expi/version/trial. */
    public AudioProviderRuntime(Context context, AudioSourceResolver sourceResolver)
            throws IOException {
        if (context == null || sourceResolver == null) {
            throw new NullPointerException("Context and source resolver are required");
        }
        this.context = context;
        this.cacheSettings = new CacheStorageSettings(context);
        ManagedCacheDirectory.Selection resolved = cacheSettings.resolve();
        AudioBlobStore candidate;
        try {
            candidate = new AudioBlobStore(resolved.directory);
        } catch (IOException | SecurityException failure) {
            if (resolved.location != ManagedCacheDirectory.Location.APP_EXTERNAL) throw failure;
            resolved = new ManagedCacheDirectory.Selection(ManagedCacheDirectory.Location.INTERNAL,
                    ManagedCacheDirectory.checkedDirectory(cacheSettings.internalRoot(), true), true);
            candidate = new AudioBlobStore(resolved.directory);
        }
        this.activeStorage = resolved;
        this.store = candidate;
        this.ioExecutor = Executors.newCachedThreadPool();
        this.callbackThread = new HandlerThread("SaltAudioProxy");
        this.callbackThread.start();
        this.transport = new HttpURLConnectionTransport(15_000, 30_000);
        this.downloader = new AudioDownloader(store, transport, ioExecutor);
        this.resolver = new CachingAudioSourceResolver(sourceResolver, ioExecutor, 256,
                System::currentTimeMillis);
        this.uriSecret = loadOrCreateSecret(context);
    }

    public AudioGrant resolve(AudioRequest request, CancellationToken token) throws Exception {
        checkOpen();
        try {
            AudioGrant grant = resolver.resolve(request.getAccountId(), request.getSongId(),
                    request.getRequestedLevel(), token);
            requireRequestedVersion(request, grant);
            Log.i(TAG, "Audio source resolved: requested=" + request.getRequestedLevel().apiValue()
                    + " actual=" + grant.getSourceInfo().getActualLevel()
                    + " format=" + grant.getSourceInfo().getFormat());
            return grant;
        } catch (Exception error) {
            Log.w(TAG, "Audio source resolution failed: " + error.getClass().getSimpleName());
            throw error;
        }
    }

    /** Recheck the currently pinned generation, including already-open API 26 proxy reads. */
    public void requireCurrentAccount(String accountKey) throws Exception {
        checkOpen();
        resolver.requireCurrentAccount(accountKey);
    }

    /** DIRECT is intentionally a remote URL; no loopback HTTP server is created. */
    public String resolveDirect(AudioRequest request, CancellationToken token) throws Exception {
        return resolve(request, token).getUrl();
    }

    public Uri resolveContentUri(AudioRequest request, CancellationToken token) throws Exception {
        checkOpen();
        token.throwIfCancelled();
        requireCurrentAccount(request.getAccountId());
        // URI creation is local-only. Network resolution happens when the host opens this URI.
        return uriFor(request);
    }

    public OpenedAudio open(AudioRequest request, CancellationToken token) throws Exception {
        CacheAccessGate.Lease lease = cacheAccess.open();
        boolean transferred = false;
        try {
            AudioGrant grant = resolve(request, token);
            lastGrant = grant;
            AudioRequest versioned = request.withVersion(grant.getSourceInfo().getVersion());
            if (Build.VERSION.SDK_INT >= 26) {
                RangedAudioReader reader = new RangedAudioReader(grant, store, transport, downloader,
                        (previous, refreshToken) -> {
                            AudioGrant fresh = resolver.refresh(previous.getAccountId(),
                                    previous.getSongId(), previous.getSourceInfo().getRequestedLevel(),
                                    refreshToken);
                            requireRequestedVersion(versioned, fresh);
                            return fresh;
                        }, 256 * 1024, 16);
                OpenedAudio result = new OpenedAudio(grant, new LeasedAudioReadSession(reader, lease), null);
                transferred = true;
                return result;
            }
            AudioBlobStore.CacheEntry entry = materializeLegacy(versioned, grant, token);
            OpenedAudio result = new OpenedAudio(grant, new LeasedAudioReadSession(new FileAudioReadSession(entry), lease), entry);
            transferred = true;
            return result;
        } finally {
            if (!transferred) lease.close();
        }
    }

    private AudioBlobStore.CacheEntry materializeLegacy(AudioRequest request, AudioGrant initial,
                                                         CancellationToken token) throws Exception {
        AudioGrant grant = initial;
        boolean refreshed = false;
        while (true) {
            try {
                return downloader.materialize(grant, token);
            } catch (HttpStatusException error) {
                if (refreshed || !error.isAuthorizationFailure()
                        && error.getStatusCode() != 416) {
                    throw error;
                }
            } catch (SourceChangedException error) {
                if (refreshed) {
                    throw error;
                }
            }
            grant = resolver.refresh(request.getAccountId(), request.getSongId(),
                    request.getRequestedLevel(), token);
            requireRequestedVersion(request, grant);
            refreshed = true;
        }
    }

    public OpenedAudio open(Uri uri, CancellationToken token) throws Exception {
        return open(parseAndAuthenticate(uri), token);
    }

    public Uri uriFor(AudioRequest request) {
        String account = Base64.encodeToString(request.getAccountId().getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        String unsigned = request.getAccountId() + "\n" + request.getSongId() + "\n"
                + request.getRequestedLevel().apiValue() + "\n" + request.getVersion();
        String signature = Base64.encodeToString(hmac(unsigned), Base64.URL_SAFE
                | Base64.NO_WRAP | Base64.NO_PADDING);
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath("audio")
                .appendPath(Long.toString(request.getSongId()))
                .appendPath(request.getRequestedLevel().apiValue())
                .appendPath(Long.toString(request.getVersion()))
                .appendPath(account)
                .appendPath(signature)
                .build();
    }

    public AudioRequest parseAndAuthenticate(Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())
                || !AUTHORITY.equals(uri.getAuthority())
                || uri.getPathSegments().size() != 6
                || !"audio".equals(uri.getPathSegments().get(0))) {
            throw new IOException("Invalid authorized audio URI");
        }
        try {
            long songId = Long.parseLong(uri.getPathSegments().get(1));
            AudioSourceInfo.Level level = AudioSourceInfo.Level.fromApiValue(
                    uri.getPathSegments().get(2));
            long version = Long.parseLong(uri.getPathSegments().get(3));
            String accountId = new String(Base64.decode(uri.getPathSegments().get(4),
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8);
            String expected = Base64.encodeToString(hmac(accountId + "\n" + songId + "\n"
                    + level.apiValue() + "\n" + version), Base64.URL_SAFE | Base64.NO_WRAP
                    | Base64.NO_PADDING);
            byte[] actualBytes = uri.getPathSegments().get(5).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actualBytes)) {
                throw new IOException("Audio URI authentication failed");
            }
            return new AudioRequest(accountId, songId, level, version);
        } catch (IllegalArgumentException error) {
            throw new IOException("Malformed authorized audio URI", error);
        }
    }

    public Handler getCallbackHandler() {
        return new Handler(callbackThread.getLooper());
    }

    public AudioGrant getLastGrant() {
        return lastGrant;
    }

    /** Revoke only the old generation's grant metadata. Blob files are unreachable under
     * the new generation key; leave them for ordinary cache clearing, never unlink a
     * file still held by an active read lease. */
    public void invalidateAuthorization(String accountKey) {
        resolver.invalidateAccount(accountKey);
    }

    public void invalidateAccount(String accountId) {
        resolver.invalidateAccount(accountId);
        store.removeAccount(accountId);
    }

    public long clearCache() throws IOException {
        // Keep all active descriptors and async downloads intact, including cancelled callers
        // whose shared loader is still unwinding. New opens wait for this short cleanup.
        return cacheAccess.whenIdle(() -> {
            if (downloader.hasInFlightDownloads()) throw new CacheManagementException("缓存下载进行中，请稍后重试");
            if (activeStorage.location == ManagedCacheDirectory.Location.APP_EXTERNAL
                    && !activeStorage.directory.equals(checkedExternalDirectory(cacheSettings.externalRoot())))
                throw new CacheManagementException("外部缓存当前不可安全访问，请恢复存储后重试");
            long released = store.clear();
            File internal = ManagedCacheDirectory.checkedDirectory(cacheSettings.internalRoot(), false);
            if (!internal.equals(activeStorage.directory)) {
                released = ManagedCacheDirectory.add(released, ManagedCacheDirectory.clearManaged(internal));
            }
            File externalRoot = cacheSettings.externalRoot();
            if (externalRoot != null) {
                File external = checkedExternalDirectory(externalRoot);
                if (external != null && !external.equals(activeStorage.directory) && !external.equals(internal)) {
                    released = ManagedCacheDirectory.add(released, ManagedCacheDirectory.clearManaged(external));
                }
            }
            return released;
        });
    }

    public long getCacheBytes() {
        return store.getTotalBytes();
    }

    /** Read the active path and disk usage; selecting a different path does not move files. */
    public ManagedCacheStatus cacheStatus() throws IOException {
        ManagedCacheDirectory.Location selected = cacheSettings.selected();
        File internal = ManagedCacheDirectory.checkedDirectory(cacheSettings.internalRoot(), false);
        File externalRoot = cacheSettings.externalRoot();
        File external = checkedExternalDirectory(externalRoot);
        long currentBytes = -1L;
        long otherBytes = -1L;
        String notice = externalRoot != null && external == null
                ? "外部目录未通过安全检查，不读取或清理该位置" : null;
        try {
            if (activeStorage.location != ManagedCacheDirectory.Location.APP_EXTERNAL
                    || (external != null && activeStorage.directory.equals(external))) {
                currentBytes = ManagedCacheDirectory.managedBytes(activeStorage.directory);
            }
            long other = 0L;
            if (!internal.equals(activeStorage.directory)) other = ManagedCacheDirectory.managedBytes(internal);
            if (external != null && !external.equals(activeStorage.directory) && !external.equals(internal))
                other = ManagedCacheDirectory.add(other, ManagedCacheDirectory.managedBytes(external));
            otherBytes = other;
        } catch (IOException | SecurityException failure) {
            notice = "无法读取部分缓存容量";
        }
        if (activeStorage.fallback && selected == ManagedCacheDirectory.Location.APP_EXTERNAL) {
            notice = "外部缓存启动时不可用，已安全使用内部缓存；下次启动重新检查";
        } else if (activeStorage.location == ManagedCacheDirectory.Location.APP_EXTERNAL
                && !activeStorage.directory.equals(external)) {
            notice = "当前外部缓存不可用，容量未知";
        } else if (selected != activeStorage.location) {
            notice = "已保存选择，将在模块进程下次启动时生效";
        }
        return new ManagedCacheStatus(selected, activeStorage.location, activeStorage.directory.getPath(),
                internal.getPath(), external == null ? null : external.getPath(), currentBytes, otherBytes,
                cacheAccess.isActive() || downloader.hasInFlightDownloads(), notice, AppCacheStats.query(context));
    }

    private static File checkedExternalDirectory(File externalRoot) {
        if (externalRoot == null) return null;
        try {
            return ManagedCacheDirectory.checkedDirectory(externalRoot, false);
        } catch (IOException | SecurityException unsafe) {
            return null;
        }
    }

    public ManagedCacheStatus selectCacheLocation(ManagedCacheDirectory.Location location) throws IOException {
        cacheSettings.select(location);
        return cacheStatus();
    }

    private static void requireRequestedVersion(AudioRequest request, AudioGrant grant)
            throws SourceChangedException {
        if (request.getVersion() >= 0L
                && request.getVersion() != grant.getSourceInfo().getVersion()) {
            throw new SourceChangedException("Audio version changed; request a fresh URI");
        }
    }

    private byte[] hmac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(uriSecret, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new IllegalStateException("HmacSHA256 is unavailable", error);
        }
    }

    private static byte[] loadOrCreateSecret(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String existing = preferences.getString("uri_secret", null);
        if (existing != null) {
            try {
                byte[] decoded = Base64.decode(existing, Base64.NO_WRAP);
                if (decoded.length == 32) {
                    return decoded;
                }
            } catch (IllegalArgumentException ignored) {
                // Replace malformed local state.
            }
        }
        byte[] created = new byte[32];
        new SecureRandom().nextBytes(created);
        preferences.edit().putString("uri_secret", Base64.encodeToString(created, Base64.NO_WRAP))
                .apply();
        return created;
    }

    private void checkOpen() throws IOException {
        if (closed) {
            throw new IOException("Audio provider runtime is closed");
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        resolver.close();
        downloader.close();
        ioExecutor.shutdownNow();
        callbackThread.quitSafely();
    }

    public static final class OpenedAudio implements AutoCloseable {
        private final AudioGrant grant;
        private final AudioReadSession session;
        private final AudioBlobStore.CacheEntry completeEntry;

        private OpenedAudio(AudioGrant grant, AudioReadSession session,
                            AudioBlobStore.CacheEntry completeEntry) {
            this.grant = grant;
            this.session = session;
            this.completeEntry = completeEntry;
        }

        public AudioGrant getGrant() {
            return grant;
        }

        public AudioReadSession getSession() {
            return session;
        }

        public File getCompleteFile() {
            return completeEntry == null ? null : completeEntry.getFile();
        }

        @Override
        public void close() throws IOException {
            session.close();
        }
    }
}
