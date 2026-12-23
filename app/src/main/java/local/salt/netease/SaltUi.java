package local.salt.netease;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;

/** Native Android equivalents of the SaltUI visual tokens used by this module. */
final class SaltUi {
    private SaltUi() {
    }

    static final class Theme {
        final int highlight;
        final int text;
        final int subText;
        final int background;
        final int subBackground;
        final int popup;
        final int stroke;
        final int onHighlight;

        private Theme(int highlight, int text, int subText, int background, int subBackground,
                      int popup, int stroke, int onHighlight) {
            this.highlight = highlight;
            this.text = text;
            this.subText = subText;
            this.background = background;
            this.subBackground = subBackground;
            this.popup = popup;
            this.stroke = stroke;
            this.onHighlight = onHighlight;
        }

        static Theme from(Context context) {
            int night = context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            if (night == Configuration.UI_MODE_NIGHT_YES) {
                return new Theme(0xFF0088FF, 0xFFEBEEF1, 0xBFE1E6EB, 0xFF000000,
                        0x18FFFFFF, 0xFF303030, 0x1FE1E6EB, Color.WHITE);
            }
            return new Theme(0xFF0470E6, 0xFF1E1715, 0xFF8C8C8C, 0xFFF3F3F3,
                    0x80FFFFFF, Color.WHITE, 0x268C8C8C, Color.WHITE);
        }
    }

    static Drawable card(Theme theme, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(theme.subBackground);
        drawable.setCornerRadius(radius);
        drawable.setStroke(1, theme.stroke);
        return drawable;
    }

    static Drawable sheet(Theme theme, float radius, boolean topOnly) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(theme.background);
        if (topOnly) {
            drawable.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        } else {
            drawable.setCornerRadius(radius);
        }
        return drawable;
    }

    static Drawable filled(Theme theme, float radius) {
        return ripple(theme.highlight, theme.highlight, radius);
    }

    static Drawable subtle(Theme theme, float radius) {
        return ripple(withAlpha(theme.text, 0.08f), theme.highlight, radius);
    }

    static Drawable plain(Theme theme, float radius) {
        return ripple(Color.TRANSPARENT, theme.highlight, radius);
    }

    static Drawable popupItem(Theme theme, float radius) {
        return ripple(theme.popup, theme.highlight, radius);
    }

    static int withAlpha(int color, float alpha) {
        return Color.argb(Math.round(alpha * 255), Color.red(color), Color.green(color),
                Color.blue(color));
    }

    private static Drawable ripple(int container, int rippleColor, float radius) {
        GradientDrawable content = new GradientDrawable();
        content.setColor(container);
        content.setCornerRadius(radius);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(rippleColor, 0.18f)),
                content, mask);
    }
}
