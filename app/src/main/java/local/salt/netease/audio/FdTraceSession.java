package local.salt.netease.audio;

import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Ephemeral diagnostic equality tag; never authentication or proof of descriptor ownership. */
public final class FdTraceSession {
    private static final java.util.regex.Pattern OWN_URI = java.util.regex.Pattern.compile(
            "content://local\\.salt\\.netease\\.audio/audio/[0-9]{1,19}/[a-zA-Z0-9_-]{1,32}/-?[0-9]{1,19}/[a-zA-Z0-9_-]{1,512}/[a-zA-Z0-9_-]{1,128}");
    private final byte[] key;
    public FdTraceSession(byte[] key) {
        if (key == null || key.length != 32) throw new IllegalArgumentException("Invalid trace key");
        this.key = key.clone();
    }
    public String alias(String source) {
        if (source == null || source.length() > 1024 || !OWN_URI.matcher(source).matches()) return null;
        return tag("uri:", source, "src-");
    }
    public String bindingAlias(String queue, String entry) {
        if (queue == null || entry == null || queue.length() > 256 || entry.length() > 256) return null;
        return tag("entry:", queue.length() + ":" + queue + entry, "bind-");
    }
    private String tag(String domain, String value, String prefix) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] tag = mac.doFinal((domain + value).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(prefix);
            for (int i = 0; i < 12; i++) {
                hex.append(Character.forDigit((tag[i] >>> 4) & 15, 16));
                hex.append(Character.forDigit(tag[i] & 15, 16));
            }
            return hex.toString();
        } catch (java.security.GeneralSecurityException unavailable) {
            return null;
        }
    }
}
