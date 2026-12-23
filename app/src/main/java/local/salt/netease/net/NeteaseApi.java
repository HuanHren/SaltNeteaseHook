package local.salt.netease.net;

import android.content.Context;

import local.salt.netease.model.Account;
import local.salt.netease.model.AudioSource;
import local.salt.netease.model.PlaylistBrief;
import local.salt.netease.model.Song;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

/** Synchronous Netease network API. Callers must supply an appropriate worker thread. */
public final class NeteaseApi {
    private static final String BASE_URL = "https://music.163.com";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Safari/537.36";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    private static final int PLAYLIST_PAGE_SIZE = 200;
    private static final int MAX_PLAYLIST_SONGS = 1_000;

    private static NeteaseApi instance;

    private final CookieStore cookieStore;
    private final AtomicLong sessionEpoch = new AtomicLong(1L);
    private long accountUserId = -1L;

    private NeteaseApi(Context context) {
        cookieStore = new CookieStore(context);
    }

    public static synchronized NeteaseApi get(Context context) {
        if (context == null) {
            throw new IllegalStateException("Context is required");
        }
        if (instance == null) {
            Context applicationContext = context.getApplicationContext();
            instance = new NeteaseApi(applicationContext != null ? applicationContext : context);
        }
        return instance;
    }

    public List<Song> search(String keyword, int limit) throws IOException {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw new IllegalArgumentException("keyword is required");
        }
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String path = "/api/search/get/web?csrf_token=" + encode(currentCsrf())
                + "&s=" + encode(keyword.trim())
                + "&type=1&offset=0&total=true&limit=" + safeLimit;
        JSONObject root = requestJson("GET", path, null);
        requireSuccess(root);
        JSONObject result = root.optJSONObject("result");
        if (result == null) {
            throw new IOException("Search response is missing result");
        }
        JSONArray songs = result.optJSONArray("songs");
        if (songs == null) {
            return new ArrayList<>();
        }
        return parseSongs(songs, result.optJSONArray("privileges"), safeLimit);
    }

    public Account account() throws IOException {
        JSONObject root = postWeapi("nuser/account/get", json());
        requireSuccess(root);
        JSONObject profile = root.optJSONObject("profile");
        JSONObject accountData = root.optJSONObject("account");
        long userId = profile != null
                ? profile.optLong("userId", accountData != null ? accountData.optLong("id") : 0)
                : accountData != null ? accountData.optLong("id") : 0;
        if (userId <= 0 || (profile == null && accountData == null)) {
            sessionEpoch.incrementAndGet();
            accountUserId = 0L;
            cookieStore.clear();
            throw new IllegalStateException("Netease login is missing or expired");
        }
        updateAccountIdentity(userId);
        String nickname = profile != null ? profile.optString("nickname", "") : "";
        int vipType = profile != null ? profile.optInt("vipType", 0) : 0;
        if (accountData != null) {
            vipType = Math.max(vipType, accountData.optInt("vipType", 0));
        }
        return new Account(userId, nickname, vipType > 0);
    }

    public List<PlaylistBrief> userPlaylists() throws IOException {
        Account account = account();
        JSONObject root = postWeapi("user/playlist", json(
                "uid", account.getUserId(),
                "limit", 100,
                "offset", 0,
                "includeVideo", true));
        requireSuccess(root);
        JSONArray playlists = root.optJSONArray("playlist");
        List<PlaylistBrief> result = new ArrayList<>();
        if (playlists == null) {
            return result;
        }
        for (int i = 0; i < playlists.length(); i++) {
            JSONObject item = playlists.optJSONObject(i);
            if (item == null || item.optLong("id") <= 0) {
                continue;
            }
            Object creatorValue = item.opt("creator");
            String creator = "";
            if (creatorValue instanceof JSONObject) {
                creator = ((JSONObject) creatorValue).optString("nickname", "");
            } else if (creatorValue instanceof String) {
                creator = (String) creatorValue;
            }
            result.add(new PlaylistBrief(
                    item.optLong("id"),
                    item.optString("name", ""),
                    creator,
                    item.optInt("trackCount", 0)));
        }
        return result;
    }

    public List<Song> dailySongs() throws IOException {
        requireLogin();
        String[] endpoints = {
                "v3/discovery/recommend/songs",
                "v1/discovery/recommend/songs",
                "v2/discovery/recommend/songs"
        };
        IOException failure = null;
        for (String endpoint : endpoints) {
            try {
                JSONObject root = postWeapi(endpoint, json());
                requireSuccess(root);
                JSONObject data = root.optJSONObject("data");
                JSONArray songs = null;
                JSONArray privileges = root.optJSONArray("privileges");
                if (data != null) {
                    songs = data.optJSONArray("dailySongs");
                    if (songs == null) {
                        songs = data.optJSONArray("recommend");
                    }
                    if (data.optJSONArray("privileges") != null) {
                        privileges = data.optJSONArray("privileges");
                    }
                }
                if (songs == null) {
                    songs = root.optJSONArray("recommend");
                }
                if (songs == null) {
                    throw new IOException("Daily songs response is missing songs");
                }
                return withRecommendReasons(parseSongs(songs, privileges, songs.length()), data);
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        throw failure != null ? failure : new IOException("Daily songs request failed");
    }

    public List<PlaylistBrief> recommendedPlaylists() throws IOException {
        requireLogin();
        JSONObject payload = json("limit", 30, "n", 100);
        IOException failure;
        try {
            JSONObject root = postWeapi("recommend/resource", payload);
            requireSuccess(root);
            return parseRecommendedPlaylists(recommendedPlaylistArray(root));
        } catch (IOException e) {
            failure = e;
        }

        try {
            String path = "/api/personalized?csrf_token=" + encode(currentCsrf())
                    + "&limit=30&n=100";
            JSONObject root = requestJson("GET", path, null);
            requireSuccess(root);
            return parseRecommendedPlaylists(recommendedPlaylistArray(root));
        } catch (IOException e) {
            failure.addSuppressed(e);
            throw failure;
        }
    }

    /** Returns the next personalized FM batch. Calling this again retrieves another batch. */
    public List<Song> personalFm() throws IOException {
        requireLogin();
        JSONObject root = postWeapi("v1/radio/get", json());
        requireSuccess(root);
        JSONArray songs = root.optJSONArray("data");
        if (songs == null) {
            throw new IOException("Personal FM response is missing data");
        }
        return parseSongs(songs, root.optJSONArray("privileges"), songs.length());
    }

    public List<Song> playlist(long playlistId) throws IOException {
        if (playlistId <= 0) {
            throw new IllegalArgumentException("playlistId must be positive");
        }
        List<Song> result = new ArrayList<>();
        int offset = 0;
        while (result.size() < MAX_PLAYLIST_SONGS && offset < MAX_PLAYLIST_SONGS) {
            String path = "/api/v6/playlist/track/all?id=" + playlistId
                    + "&limit=" + PLAYLIST_PAGE_SIZE + "&offset=" + offset;
            JSONObject root = requestJson("GET", path, null);
            requireSuccess(root);
            JSONArray songs = root.optJSONArray("songs");
            if (songs == null || songs.length() == 0) {
                break;
            }
            result.addAll(parseSongs(songs, root.optJSONArray("privileges"),
                    MAX_PLAYLIST_SONGS - result.size()));
            if (songs.length() < PLAYLIST_PAGE_SIZE) {
                return result;
            }
            offset += songs.length();
        }
        if (!result.isEmpty()) {
            return result;
        }

        String fallbackPath = "/api/v6/playlist/detail?id=" + playlistId + "&n=1000&s=8";
        JSONObject fallback = requestJson("GET", fallbackPath, null);
        requireSuccess(fallback);
        JSONObject detail = fallback.optJSONObject("playlist");
        if (detail == null) {
            throw new IOException("Playlist response is missing playlist detail");
        }
        JSONArray tracks = detail.optJSONArray("tracks");
        if (tracks == null) {
            return new ArrayList<>();
        }
        return parseSongs(tracks, fallback.optJSONArray("privileges"), MAX_PLAYLIST_SONGS);
    }

    public String songUrl(long songId) throws IOException {
        return songUrl(songId, "exhigh");
    }

    public String songUrl(long songId, String requestedLevel) throws IOException {
        AudioSource source = songSource(songId, requestedLevel);
        return source != null ? source.getUrl() : null;
    }

    public AudioSource songSource(long songId, String requestedLevel) throws IOException {
        if (songId <= 0) {
            throw new IllegalArgumentException("songId must be positive");
        }
        String normalizedRequest = normalizeRequestedLevel(requestedLevel);
        IOException failure = null;
        for (String level : playbackLevels(normalizedRequest)) {
            try {
                JSONObject root = postWeapi("song/enhance/player/url/v1", json(
                        "ids", "[" + songId + "]",
                        "level", level,
                        "encodeType", isFlacLevel(level) ? "flac" : "mp3"));
                requireSuccess(root);
                AudioSource source = grantedSource(root, songId, normalizedRequest);
                if (source != null) {
                    return source;
                }
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }

        for (int bitrate : anonymousBitrates(normalizedRequest)) {
            try {
                String path = "/api/song/enhance/player/url?id=" + songId
                        + "&ids=" + encode("[" + songId + "]") + "&br=" + bitrate;
                JSONObject root = requestJson("GET", path, null);
                requireSuccess(root);
                AudioSource source = grantedSource(root, songId, normalizedRequest);
                if (source != null) {
                    return source;
                }
            } catch (IOException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        return null;
    }

    public String qrCreate() throws IOException {
        JSONObject root = postWeapi("login/qrcode/unikey", json("type", 1));
        requireSuccess(root);
        String key = root.optString("unikey", "").trim();
        if (key.isEmpty()) {
            JSONObject data = root.optJSONObject("data");
            if (data != null) {
                key = data.optString("unikey", "").trim();
            }
        }
        if (key.isEmpty()) {
            throw new IOException("QR response is missing unikey");
        }
        return key;
    }

    public QrPoll qrPoll(String key) throws IOException {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("key is required");
        }
        String path = "/api/login/qrcode/client/login?key=" + encode(key.trim()) + "&type=1";
        JSONObject root = requestJson("GET", path, null);
        JSONObject data = root.optJSONObject("data");
        if (!root.has("code") && (data == null || !data.has("code"))) {
            throw new IOException("QR poll response is missing code");
        }
        int code = root.has("code") ? root.optInt("code") : data.optInt("code");
        String message = root.optString("message", "");
        if (message.isEmpty() && data != null) {
            message = data.optString("blockText", "");
        }
        return new QrPoll(code, message);
    }

    public void loginWithCookie(String raw) throws IOException {
        sessionEpoch.incrementAndGet();
        accountUserId = 0L;
        try {
            cookieStore.replaceFromRaw(raw);
            account();
        } catch (IOException | RuntimeException e) {
            try {
                cookieStore.clear();
            } catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    /**
     * Logs in with a mainland-China phone number or a NetEase email address.
     * The plaintext password is used only to derive the MD5 request value and is never persisted.
     */
    public void loginWithPassword(String identifier, String password) throws IOException {
        String account = identifier == null ? "" : identifier.trim();
        if (account.isEmpty()) {
            throw new IllegalArgumentException("请输入手机号或网易邮箱");
        }
        if (account.length() > 320 || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("请输入有效账号和密码");
        }
        if (password.length() > 1024) {
            throw new IllegalArgumentException("密码长度超出限制");
        }
        boolean email = account.indexOf('@') >= 0;
        if (!email && !account.matches("[0-9]{5,20}")) {
            throw new IllegalArgumentException("手机号应为 5 至 20 位数字；其他国家或地区请使用邮箱登录");
        }
        String passwordHash = md5Hex(password);
        JSONObject payload = email
                ? json("username", account, "password", passwordHash, "rememberLogin", "true")
                : json("phone", account, "countrycode", "86", "password", passwordHash,
                        "rememberLogin", "true");
        try {
            sessionEpoch.incrementAndGet();
            accountUserId = 0L;
            cookieStore.clear();
            JSONObject root = postWeapi(email ? "login" : "login/cellphone", payload);
            requirePasswordLoginSuccess(root);
            if (!cookieStore.hasLogin()) {
                throw new IOException("登录响应中没有有效会话 Cookie，请稍后重试");
            }
            account();
        } catch (IOException | RuntimeException e) {
            try {
                cookieStore.clear();
            } catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    public void logout() {
        sessionEpoch.incrementAndGet();
        accountUserId = 0L;
        cookieStore.clear();
    }

    public long getSessionEpoch() {
        return sessionEpoch.get();
    }

    public boolean isLoggedIn() {
        return cookieStore.hasLogin();
    }

    public Map<String, String> playbackHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        headers.put("Referer", BASE_URL + "/");
        return headers;
    }

    private JSONObject postWeapi(String endpoint, JSONObject payload) throws IOException {
        WeapiCrypto.Form form = WeapiCrypto.encrypt(payload.toString());
        String body = "params=" + encode(form.params) + "&encSecKey=" + encode(form.encSecKey);
        String path = "/weapi/" + endpoint + "/?csrf_token=" + encode(currentCsrf());
        return requestJson("POST", path, body.getBytes(StandardCharsets.UTF_8));
    }

    private JSONObject requestJson(String method, String path, byte[] body) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BASE_URL + path).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Referer", BASE_URL + "/");
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (body != null) {
                connection.setRequestProperty("Origin", BASE_URL);
                connection.setRequestProperty("Content-Type",
                        "application/x-www-form-urlencoded; charset=UTF-8");
            }
            String cookie = cookieStore.cookieHeader();
            if (!cookie.isEmpty()) {
                connection.setRequestProperty("Cookie", cookie);
            }
            if (body != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }

            int status = connection.getResponseCode();
            absorbResponseCookies(connection.getHeaderFields());
            InputStream responseStream = status >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            String response = readResponse(responseStream, connection.getContentEncoding());
            if (status < 200 || status >= 300) {
                throw new IOException("Netease HTTP error " + status);
            }
            JSONObject root = new JSONObject(response);
            Object responseCookie = root.opt("cookie");
            if (responseCookie instanceof String) {
                cookieStore.absorbCookieString((String) responseCookie);
            }
            return root;
        } catch (JSONException e) {
            throw new IOException("Invalid JSON response from Netease", e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void absorbResponseCookies(Map<String, List<String>> headers) {
        if (headers == null) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            String name = entry.getKey();
            List<String> values = entry.getValue();
            if (name != null && values != null
                    && (name.equalsIgnoreCase("Set-Cookie")
                    || name.equalsIgnoreCase("Set-Cookie2"))) {
                cookieStore.absorbSetCookie(values);
            }
        }
    }

    private String readResponse(InputStream stream, String contentEncoding) throws IOException {
        if (stream == null) {
            return "";
        }
        InputStream decoded = contentEncoding != null
                && contentEncoding.toLowerCase(Locale.ROOT).contains("gzip")
                ? new GZIPInputStream(stream) : stream;
        try (InputStream input = decoded;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new IOException("Netease response is too large");
                }
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private void requireSuccess(JSONObject root) throws IOException {
        if (!root.has("code")) {
            throw new IOException("Netease response is missing code");
        }
        int code = root.optInt("code", -1);
        if (code == 301) {
            sessionEpoch.incrementAndGet();
            accountUserId = 0L;
            cookieStore.clear();
            throw new IllegalStateException("Netease login has expired");
        }
        if (code != 200) {
            throw new IOException("Netease API error code " + code);
        }
    }

    private synchronized void updateAccountIdentity(long userId) {
        if (accountUserId >= 0L && accountUserId != userId) {
            sessionEpoch.incrementAndGet();
        }
        accountUserId = userId;
    }

    private void requirePasswordLoginSuccess(JSONObject root) throws IOException {
        int code = root.optInt("code", -1);
        if (code == 200) {
            return;
        }
        switch (code) {
            case 400:
                throw new IOException("账号格式未被网易云接受（400）");
            case 501:
                throw new IOException("账号不存在或尚未注册（501）");
            case 502:
                throw new IOException("账号或密码错误（502）");
            case 429:
            case 503:
                throw new IOException("登录操作过于频繁，请稍后再试（" + code + "）");
            case -462:
            case -460:
            case 8821:
                throw new IOException("网易云要求先完成安全验证（" + code
                        + "），请稍后重试或改用 Cookie 登录");
            default:
                String message = root.optString("message", root.optString("msg", ""));
                JSONObject data = root.optJSONObject("data");
                if (message.isEmpty() && data != null) {
                    message = data.optString("blockText", "");
                }
                message = message.replace('\n', ' ').replace('\r', ' ').trim();
                if (message.length() > 200) {
                    message = message.substring(0, 200) + "…";
                }
                throw new IOException("登录失败（" + code + "）"
                        + (message.isEmpty() ? "" : "：" + message));
        }
    }

    private static String md5Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                int unsigned = item & 0xff;
                if (unsigned < 0x10) {
                    result.append('0');
                }
                result.append(Integer.toHexString(unsigned));
            }
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("当前 Android 环境不支持 MD5", impossible);
        }
    }

    private static String normalizeRequestedLevel(String requestedLevel) {
        String normalized = requestedLevel == null
                ? "" : requestedLevel.trim().toLowerCase(Locale.ROOT);
        switch (normalized) {
            case "standard":
            case "higher":
            case "exhigh":
            case "lossless":
            case "hires":
            case "sky":
            case "jymaster":
            case "jyeffect":
            case "dolby":
                return normalized;
            default:
                return "exhigh";
        }
    }

    private static boolean isFlacLevel(String level) {
        return level.equals("lossless") || level.equals("hires") || level.equals("sky")
                || level.equals("jymaster") || level.equals("jyeffect") || level.equals("dolby");
    }

    private static String[] playbackLevels(String requestedLevel) {
        switch (requestedLevel) {
            case "dolby":
                return new String[]{"dolby", "jyeffect", "hires", "lossless", "exhigh", "higher", "standard"};
            case "jymaster":
                return new String[]{"jymaster", "hires", "lossless", "exhigh", "higher", "standard"};
            case "jyeffect":
                return new String[]{"jyeffect", "hires", "lossless", "exhigh", "higher", "standard"};
            case "sky":
                return new String[]{"sky", "hires", "lossless", "exhigh", "higher", "standard"};
            case "hires":
                return new String[]{"hires", "lossless", "exhigh", "higher", "standard"};
            case "lossless":
                return new String[]{"lossless", "exhigh", "higher", "standard"};
            case "exhigh":
                return new String[]{"exhigh", "higher", "standard"};
            case "higher":
                return new String[]{"higher", "standard"};
            default:
                return new String[]{"standard"};
        }
    }

    private static int[] anonymousBitrates(String requestedLevel) {
        switch (requestedLevel) {
            case "standard":
                return new int[]{128000};
            case "higher":
                return new int[]{192000, 128000};
            case "exhigh":
                return new int[]{320000, 128000};
            default:
                return new int[]{999000, 320000, 128000};
        }
    }

    private AudioSource grantedSource(JSONObject root, long songId, String requestedLevel)
            throws IOException {
        JSONArray data = root.optJSONArray("data");
        if (data == null) {
            throw new IOException("Playback response is missing data");
        }
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) {
                continue;
            }
            long responseId = item.optLong("id", songId);
            if (responseId != songId) {
                continue;
            }
            if (item.optInt("code", 200) != 200) {
                return null;
            }
            String url = item.optString("url", "").trim();
            if (url.isEmpty() || url.equalsIgnoreCase("null")) {
                return null;
            }
            try {
                String protocol = new URL(url).getProtocol();
                if (!protocol.equalsIgnoreCase("https") && !protocol.equalsIgnoreCase("http")) {
                    throw new IOException("Playback response has an unsupported URL protocol");
                }
            } catch (MalformedURLException e) {
                throw new IOException("Playback response has an invalid URL", e);
            }
            if (url.regionMatches(true, 0, "http://", 0, 7)) {
                url = "https://" + url.substring(7);
            }
            String level = item.optString("level", "").trim().toLowerCase(Locale.ROOT);
            String format = item.optString("type", item.optString("encodeType", ""));
            return new AudioSource(url, requestedLevel, level, format,
                    item.optLong("br", 0));
        }
        return null;
    }

    private static JSONArray recommendedPlaylistArray(JSONObject root) throws IOException {
        JSONArray playlists = root.optJSONArray("result");
        if (playlists == null) {
            playlists = root.optJSONArray("playlist");
        }
        if (playlists == null) {
            JSONObject data = root.optJSONObject("data");
            if (data != null) {
                playlists = data.optJSONArray("result");
            }
        }
        if (playlists == null) {
            throw new IOException("Recommended playlists response is missing playlists");
        }
        return playlists;
    }

    private static List<PlaylistBrief> parseRecommendedPlaylists(JSONArray playlists) {
        List<PlaylistBrief> result = new ArrayList<>();
        for (int i = 0; i < playlists.length() && result.size() < 30; i++) {
            JSONObject item = playlists.optJSONObject(i);
            if (item == null || item.optLong("id") <= 0) {
                continue;
            }
            String creator = item.optString("copywriter", "");
            Object creatorValue = item.opt("creator");
            if (creatorValue instanceof JSONObject) {
                String nickname = ((JSONObject) creatorValue).optString("nickname", "");
                if (!nickname.isEmpty()) {
                    creator = nickname;
                }
            } else if (creatorValue instanceof String && !((String) creatorValue).isEmpty()) {
                creator = (String) creatorValue;
            }
            result.add(new PlaylistBrief(
                    item.optLong("id"),
                    item.optString("name", ""),
                    creator,
                    item.optInt("trackCount", 0)));
        }
        return result;
    }

    private List<Song> parseSongs(JSONArray tracks, JSONArray privileges, int limit) {
        Map<Long, JSONObject> privilegesById = new HashMap<>();
        if (privileges != null) {
            for (int i = 0; i < privileges.length(); i++) {
                JSONObject privilege = privileges.optJSONObject(i);
                if (privilege != null) {
                    privilegesById.put(privilege.optLong("id"), privilege);
                }
            }
        }
        List<Song> result = new ArrayList<>();
        for (int i = 0; i < tracks.length() && result.size() < limit; i++) {
            JSONObject track = tracks.optJSONObject(i);
            if (track == null || track.optLong("id") <= 0) {
                continue;
            }
            long id = track.optLong("id");
            JSONObject privilege = privilegesById.get(id);
            if (privilege == null) {
                privilege = track.optJSONObject("privilege");
            }
            result.add(parseSong(track, privilege));
        }
        return result;
    }

    private Song parseSong(JSONObject track, JSONObject privilege) {
        long id = track.optLong("id");
        String artists = readArtists(track);

        String album = "";
        String picUrl = track.optString("picUrl", "");
        JSONObject albumObject = track.optJSONObject("al");
        if (albumObject == null) {
            albumObject = track.optJSONObject("album");
        }
        if (albumObject != null) {
            album = albumObject.optString("name", "");
            if (picUrl.isEmpty()) {
                picUrl = albumObject.optString("picUrl", "");
            }
        } else if (track.opt("album") instanceof String) {
            album = track.optString("album", "");
        }

        long durationMs = track.has("dt")
                ? track.optLong("dt") : track.optLong("duration");
        int fee = track.has("fee") ? track.optInt("fee")
                : privilege != null ? privilege.optInt("fee", 0) : 0;
        boolean playable = track.optBoolean("playable", true)
                && track.optJSONObject("noCopyrightRcmd") == null;
        if (privilege != null) {
            if (privilege.optInt("st", 0) < 0) {
                playable = false;
            }
            if (privilege.has("pl") && privilege.optLong("pl") <= 0) {
                playable = false;
            }
        }
        String reason = firstNonEmpty(track.optString("recommendReason", ""),
                track.optString("reason", ""));
        return new Song(id, track.optString("name", ""), artists, album, picUrl,
                durationMs, fee, playable, reason);
    }

    private static List<Song> withRecommendReasons(List<Song> songs, JSONObject data) {
        if (data == null) {
            return songs;
        }
        JSONArray reasonNodes = data.optJSONArray("recommendReasons");
        if (reasonNodes == null || reasonNodes.length() == 0) {
            return songs;
        }
        Map<Long, String> reasons = new HashMap<>();
        for (int i = 0; i < reasonNodes.length(); i++) {
            JSONObject item = reasonNodes.optJSONObject(i);
            if (item == null) {
                continue;
            }
            long songId = item.optLong("songId", 0L);
            String reason = item.optString("reason", "").trim();
            if (songId > 0L && !reason.isEmpty()) {
                reasons.put(songId, reason);
            }
        }
        List<Song> result = new ArrayList<>(songs.size());
        for (Song song : songs) {
            String reason = reasons.get(song.getId());
            if (!song.getRecommendReason().isEmpty() || reason == null) {
                result.add(song);
            } else {
                result.add(new Song(song.getId(), song.getName(), song.getArtists(), song.getAlbum(),
                        song.getPicUrl(), song.getDurationMs(), song.getFee(), song.isPlayable(), reason));
            }
        }
        return result;
    }

    private static String firstNonEmpty(String first, String second) {
        return first != null && !first.trim().isEmpty() ? first.trim()
                : second == null ? "" : second.trim();
    }

    private String readArtists(JSONObject track) {
        JSONArray artists = track.optJSONArray("ar");
        if (artists == null) {
            artists = track.optJSONArray("artists");
        }
        if (artists == null) {
            return track.opt("artists") instanceof String
                    ? track.optString("artists", "") : track.optString("artist", "");
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < artists.length(); i++) {
            Object value = artists.opt(i);
            String name = value instanceof JSONObject
                    ? ((JSONObject) value).optString("name", "")
                    : value instanceof String ? (String) value : "";
            if (name.isEmpty()) {
                continue;
            }
            if (result.length() > 0) {
                result.append(" / ");
            }
            result.append(name);
        }
        return result.toString();
    }

    private void requireLogin() {
        if (!cookieStore.hasLogin()) {
            throw new IllegalStateException("Netease login is required");
        }
    }

    private String currentCsrf() {
        String csrf = cookieStore.get("__csrf");
        return csrf != null ? csrf : "";
    }

    private static String encode(String value) throws IOException {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IOException("UTF-8 is unavailable", e);
        }
    }

    private static JSONObject json(Object... values) {
        JSONObject result = new JSONObject();
        try {
            for (int i = 0; i < values.length; i += 2) {
                result.put((String) values[i], values[i + 1]);
            }
            return result;
        } catch (JSONException e) {
            throw new IllegalStateException("Unable to construct the request", e);
        }
    }

    public static final class QrPoll {
        private final int code;
        private final String message;

        public QrPoll(int code, String message) {
            this.code = code;
            this.message = message;
        }

        public int getCode() {
            return code;
        }

        public String getMessage() {
            return message;
        }
    }
}
