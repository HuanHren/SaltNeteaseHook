package local.salt.netease.host;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Locale;

/** Optional, strictly read-only diagnostics of the exact verified Salt 13.1 output ABI. */
final class HostDirectDiagnostics {
    private static final long VERIFIED_VERSION = 2026122401L;
    private static final String UNKNOWN = "engine=unknown hostConfiguredGain=unknown directPlayerIdentity=unknown";

    private HostDirectDiagnostics() {}

    static Binding forContract(SaltHostContract contract, ClassLoader loader) {
        if (contract == null || contract.versionCode != VERIFIED_VERSION
                || contract != SaltHostContract.forVersion(VERIFIED_VERSION) || loader == null
                || !"androidx.media3.ml4".equals(contract.OUTPUT_CLASS)) return null;
        try {
            // No class initialization to discover the ABI. The caller already observed
            // a live, initialized host before reading values on its own main thread.
            Class<?> output = Class.forName(contract.OUTPUT_CLASS, false, loader);
            Class<?> mode = Class.forName("androidx.media3.hf2", false, loader);
            Class<?> player = Class.forName("android.media.MediaPlayer", false, loader);
            return bind(output, mode, player);
        } catch (Throwable unavailable) {
            return null;
        }
    }

    static Binding bind(Class<?> output, Class<?> mode, Class<?> player) {
        try {
            if (!mode.isEnum()) return null;
            Field singleton = output.getDeclaredField("\u052d");
            Field media = output.getDeclaredField("\u0781");
            Method engine = output.getDeclaredMethod("\u0787");
            Method gain = output.getDeclaredMethod("\u0789");
            if (!publicStatic(singleton.getModifiers()) || singleton.getType() != output
                    || !publicStatic(media.getModifiers()) || media.getType() != player
                    || !Modifier.isPublic(engine.getModifiers()) || Modifier.isStatic(engine.getModifiers())
                    || engine.getReturnType() != mode || engine.getParameterCount() != 0
                    || !publicStatic(gain.getModifiers()) || gain.getReturnType() != float.class
                    || gain.getParameterCount() != 0) return null;
            return new Binding(singleton, media, engine, gain);
        } catch (Throwable unavailable) {
            return null;
        }
    }

    private static boolean publicStatic(int flags) {
        return Modifier.isPublic(flags) && Modifier.isStatic(flags);
    }

    static final class Binding {
        private final Field singleton;
        private final Field media;
        private final Method engine;
        private final Method gain;

        private Binding(Field singleton, Field media, Method engine, Method gain) {
            this.singleton = singleton;
            this.media = media;
            this.engine = engine;
            this.gain = gain;
        }

        String observe() {
            try {
                Object currentOutput = singleton.get(null);
                if (currentOutput == null) return UNKNOWN;
                Object mode = engine.invoke(currentOutput);
                if (!(mode instanceof Enum<?>)) return UNKNOWN;
                String engineName = ((Enum<?>) mode).name();
                // Gain is the settings-derived scalar, not actual PCM or measured volume.
                Object value = gain.invoke(null);
                String configuredGain = value instanceof Float && Float.isFinite((Float) value)
                        && ((Float) value) >= 0f && ((Float) value) <= 1f
                        ? String.format(Locale.ROOT, "%.3f", (Float) value) : "unknown";
                String playerIdentity = "not_applicable";
                if ("DIRECT".equals(engineName)) {
                    Object current = media.get(null);
                    playerIdentity = current == null ? "unknown" : Integer.toHexString(System.identityHashCode(current));
                }
                return "engine=" + engineName + " hostConfiguredGain=" + configuredGain
                        + " directPlayerIdentity=" + playerIdentity;
            } catch (Throwable unavailable) {
                return UNKNOWN;
            }
        }
    }

    static String unknown() { return UNKNOWN; }
}
