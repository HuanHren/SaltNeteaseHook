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
        this(context, new NcmAudioSourceResolver(local.salt.netease.ncmapi.NeteaseClient.create(context),
                NeteaseApi.get(context)));
    }

    /** Constructor for host integration with a richer resolver carrying expi/version/trial. */
    public AudioProviderRuntime(Context context, AudioSourceResolver sourceResolver)
            throws IOException {
        if (context == null || sourceResolver == null) {
            throw new NullPointerException("Context and source resolver are required");
        }
        this.context = context;
        this.ioExecutor = Executors.newCachedThreadPool();
        this.callbackThread = new HandlerThread("SaltAudioProxy");
        this.callbackThread.start();
        this.store = new AudioBlobStore(new File(context.getCacheDir(), "authorized_audio"));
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

    /** DIRECT is intentionally a remote URL; no loopback HTTP server is created. */
    public String resolveDirect(AudioRequest request, CancellationToken token) throws Exception {
        return resolve(request, token).getUrl();
    }

    public Uri resolveContentUri(AudioRequest request, CancellationToken token) throws Exception {
        checkOpen();
        token.throwIfCancelled();
        // URI creation is local-only. Network resolution happens when the host opens this URI.
        return uriFor(request);
    }

    public OpenedAudio open(AudioRequest request, CancellationToken token) throws Exception {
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
            return new OpenedAudio(grant, reader, null);
        }
        AudioBlobStore.CacheEntry entry = materializeLegacy(versioned, grant, token);
        return new OpenedAudio(grant, new FileAudioReadSession(entry), entry);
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

    public void invalidateAccount(String accountId) {
        resolver.invalidateAccount(accountId);
        store.removeAccount(accountId);
    }

    public long clearCache() {
        return store.clear();
    }

    public long getCacheBytes() {
        return store.getTotalBytes();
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
