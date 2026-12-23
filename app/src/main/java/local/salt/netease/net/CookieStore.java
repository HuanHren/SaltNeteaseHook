package local.salt.netease.net;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores the complete session as Android-Keystore-protected AES/GCM data. */
final class CookieStore {
    private static final String PREFERENCES_NAME = "netease_secure_session";
    private static final String PREF_SESSION = "session_v1";
    private static final String KEY_ALIAS = "local.salt.netease.session.v1";
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_IV_BYTES = 12;
    private static final int MAX_COOKIES = 128;
    private static final int MAX_VALUE_LENGTH = 16 * 1024;
    private static final String CLIENT_OS = "pc";
    private static final String CLIENT_APP_VERSION = "2.7.1.198277";

    private final SharedPreferences preferences;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private boolean loaded;

    CookieStore(Context context) {
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    synchronized String get(String name) {
        ensureLoaded();
        return cookies.get(name);
    }

    synchronized boolean hasLogin() {
        return !isEmpty(get("MUSIC_U"));
    }

    synchronized String cookieHeader() {
        ensureLoaded();
        StringBuilder result = new StringBuilder();
        appendCookie(result, "os", CLIENT_OS);
        appendCookie(result, "appver", CLIENT_APP_VERSION);
        for (Map.Entry<String, String> entry : cookies.entrySet()) {
            String name = entry.getKey();
            if (name.equalsIgnoreCase("os") || name.equalsIgnoreCase("appver")) {
                continue;
            }
            appendCookie(result, name, entry.getValue());
        }
        return result.toString();
    }

    private static void appendCookie(StringBuilder target, String name, String value) {
        if (target.length() > 0) {
            target.append("; ");
        }
        target.append(name).append('=').append(value);
    }

    synchronized void replaceFromRaw(String raw) {
        Map<String, String> parsed = parseCookieString(raw, true);
        if (isEmpty(parsed.get("MUSIC_U"))) {
            throw new IllegalArgumentException("MUSIC_U is required");
        }
        cookies.clear();
        cookies.putAll(parsed);
        loaded = true;
        persist();
    }

    synchronized void absorbSetCookie(Iterable<String> headers) {
        ensureLoaded();
        boolean changed = false;
        for (String header : headers) {
            if (header == null) {
                continue;
            }
            int semicolon = header.indexOf(';');
            String pair = semicolon >= 0 ? header.substring(0, semicolon) : header;
            Cookie cookie = parsePair(pair);
            if (cookie == null) {
                continue;
            }
            boolean remove = cookie.value.isEmpty() || hasZeroMaxAge(header);
            if (remove) {
                changed |= cookies.remove(cookie.name) != null;
            } else {
                changed |= putIfChanged(cookie.name, cookie.value);
            }
        }
        if (changed) {
            persist();
        }
    }

    synchronized void absorbCookieString(String raw) {
        if (isEmpty(raw)) {
            return;
        }
        ensureLoaded();
        Map<String, String> parsed = parseCookieString(raw, false);
        boolean changed = false;
        for (Map.Entry<String, String> entry : parsed.entrySet()) {
            changed |= putIfChanged(entry.getKey(), entry.getValue());
        }
        if (changed) {
            persist();
        }
    }

    synchronized void clear() {
        cookies.clear();
        loaded = true;
        if (!preferences.edit().remove(PREF_SESSION).commit()) {
            throw new IllegalStateException("Unable to clear the saved Netease session");
        }
    }

    private boolean putIfChanged(String name, String value) {
        if (cookies.size() >= MAX_COOKIES && !cookies.containsKey(name)) {
            return false;
        }
        String previous = cookies.put(name, value);
        return !value.equals(previous);
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        String encrypted = preferences.getString(PREF_SESSION, "");
        if (isEmpty(encrypted)) {
            return;
        }
        try {
            String plaintext = decrypt(encrypted);
            JSONObject root = new JSONObject(plaintext);
            JSONObject savedCookies = root.getJSONObject("cookies");
            Iterator<String> names = savedCookies.keys();
            while (names.hasNext() && cookies.size() < MAX_COOKIES) {
                String name = names.next();
                String value = savedCookies.optString(name, "");
                if (isValidName(name) && isValidValue(value)) {
                    cookies.put(name, value);
                }
            }
        } catch (GeneralSecurityException | IOException | JSONException | RuntimeException e) {
            clearCorruptedSession();
        }
    }

    private void clearCorruptedSession() {
        cookies.clear();
        preferences.edit().remove(PREF_SESSION).commit();
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            keyStore.deleteEntry(KEY_ALIAS);
        } catch (GeneralSecurityException | IOException | RuntimeException ignored) {
            // The in-memory session is already gone; a new key is created on next save.
        }
    }

    private void persist() {
        try {
            if (cookies.isEmpty()) {
                if (!preferences.edit().remove(PREF_SESSION).commit()) {
                    throw new IllegalStateException("Unable to clear the saved Netease session");
                }
                return;
            }
            JSONObject savedCookies = new JSONObject();
            for (Map.Entry<String, String> entry : cookies.entrySet()) {
                savedCookies.put(entry.getKey(), entry.getValue());
            }
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("cookies", savedCookies);
            String encrypted = encrypt(root.toString());
            if (!preferences.edit().putString(PREF_SESSION, encrypted).commit()) {
                throw new IllegalStateException("Unable to persist the Netease session");
            }
        } catch (GeneralSecurityException | JSONException | IOException e) {
            throw new IllegalStateException("Unable to protect the Netease session", e);
        }
    }

    private String encrypt(String plaintext) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        byte[] packed = new byte[1 + iv.length + ciphertext.length];
        packed[0] = (byte) iv.length;
        System.arraycopy(iv, 0, packed, 1, iv.length);
        System.arraycopy(ciphertext, 0, packed, 1 + iv.length, ciphertext.length);
        return Base64.encodeToString(packed, Base64.NO_WRAP);
    }

    private String decrypt(String encoded) throws GeneralSecurityException, IOException {
        byte[] packed = Base64.decode(encoded, Base64.NO_WRAP);
        if (packed.length < 2) {
            throw new IOException("Invalid encrypted session");
        }
        int ivLength = packed[0] & 0xff;
        if (ivLength != GCM_IV_BYTES || packed.length <= 1 + ivLength) {
            throw new IOException("Invalid encrypted session IV");
        }
        byte[] iv = new byte[ivLength];
        byte[] ciphertext = new byte[packed.length - 1 - ivLength];
        System.arraycopy(packed, 1, iv, 0, ivLength);
        System.arraycopy(packed, 1 + ivLength, ciphertext, 0, ciphertext.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private SecretKey getOrCreateKey() throws GeneralSecurityException, IOException {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec specification = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build();
        generator.init(specification);
        return generator.generateKey();
    }

    private static Map<String, String> parseCookieString(String raw, boolean allowBareMusicU) {
        Map<String, String> parsed = new LinkedHashMap<>();
        if (raw == null) {
            return parsed;
        }
        String value = raw.trim();
        if (value.regionMatches(true, 0, "Cookie:", 0, 7)) {
            value = value.substring(7).trim();
        }
        if (allowBareMusicU && !value.contains("=") && !value.contains(";")
                && isValidValue(value)) {
            parsed.put("MUSIC_U", value);
            return parsed;
        }
        String[] pairs = value.split(";");
        for (String pair : pairs) {
            Cookie cookie = parsePair(pair);
            if (cookie != null && !isCookieAttribute(cookie.name)
                    && parsed.size() < MAX_COOKIES) {
                parsed.put(cookie.name, cookie.value);
            }
        }
        return parsed;
    }

    private static Cookie parsePair(String pair) {
        if (pair == null) {
            return null;
        }
        int equals = pair.indexOf('=');
        if (equals <= 0) {
            return null;
        }
        String name = pair.substring(0, equals).trim();
        String value = pair.substring(equals + 1).trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (!isValidName(name) || !isValidValue(value)) {
            return null;
        }
        return new Cookie(name, value);
    }

    private static boolean isCookieAttribute(String name) {
        String normalized = name.toLowerCase(Locale.ROOT);
        return normalized.equals("expires") || normalized.equals("max-age")
                || normalized.equals("domain") || normalized.equals("path")
                || normalized.equals("secure") || normalized.equals("httponly")
                || normalized.equals("samesite") || normalized.equals("version")
                || normalized.equals("priority") || normalized.equals("partitioned");
    }

    private static boolean hasZeroMaxAge(String header) {
        String[] attributes = header.split(";");
        for (int i = 1; i < attributes.length; i++) {
            String attribute = attributes[i].trim().toLowerCase(Locale.ROOT);
            if (attribute.equals("max-age=0")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isValidName(String name) {
        if (name.isEmpty() || name.length() > 128) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                continue;
            }
            switch (c) {
                case '!': case '#': case '$': case '%': case '&': case '\'':
                case '*': case '+': case '-': case '.': case '^': case '_':
                case '`': case '|': case '~':
                    break;
                default:
                    return false;
            }
        }
        return true;
    }

    private static boolean isValidValue(String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f || c == ';' || c == '\r' || c == '\n') {
                return false;
            }
        }
        return true;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static final class Cookie {
        final String name;
        final String value;

        Cookie(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }
}
