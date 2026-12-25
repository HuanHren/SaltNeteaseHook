package local.salt.netease.ui;

import java.util.Locale;

/** A once-per-install suggestion, not an inference of current OEM power policy. */
public final class BackgroundGuidePolicy {
    private BackgroundGuidePolicy() {}

    public static boolean isAffectedOem(String manufacturer) {
        if (manufacturer == null) return false;
        switch (manufacturer.trim().toLowerCase(Locale.ROOT)) {
            case "xiaomi":
            case "redmi":
            case "poco":
                return true;
            default:
                return false;
        }
    }

    public static boolean shouldOffer(String manufacturer, boolean previouslySeen) {
        return !previouslySeen && isAffectedOem(manufacturer);
    }
}
