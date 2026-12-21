package io.github.bogdanvelicu.kelpie.gui.theme;

import java.util.Locale;

/** Small ARGB colour helpers: channel access, blending, HSV conversion and hex parsing/printing. */
public final class ColorUtil {
    private ColorUtil() {
    }

    public static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    public static int red(int argb) {
        return (argb >> 16) & 0xFF;
    }

    public static int green(int argb) {
        return (argb >> 8) & 0xFF;
    }

    public static int blue(int argb) {
        return argb & 0xFF;
    }

    public static int argb(int a, int r, int g, int b) {
        return (clamp255(a) << 24) | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** Replaces the alpha byte with {@code a} (0-255). */
    public static int withAlpha(int argb, int a) {
        return (clamp255(a) << 24) | (argb & 0xFFFFFF);
    }

    /** Multiplies the alpha byte by {@code factor} (0-1). */
    public static int fade(int argb, float factor) {
        return withAlpha(argb, Math.round(alpha(argb) * Math.max(0f, Math.min(1f, factor))));
    }

    /** Linear blend of every channel (alpha included): {@code t = 0} gives {@code a}, {@code t = 1} gives {@code b}. */
    public static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        return argb(
                Math.round(alpha(a) + (alpha(b) - alpha(a)) * t),
                Math.round(red(a) + (red(b) - red(a)) * t),
                Math.round(green(a) + (green(b) - green(a)) * t),
                Math.round(blue(a) + (blue(b) - blue(a)) * t));
    }

    /** Scales the RGB channels by {@code factor} (below 1 darkens, above 1 brightens), keeping alpha. */
    public static int shade(int argb, float factor) {
        return argb(alpha(argb), Math.round(red(argb) * factor), Math.round(green(argb) * factor),
                Math.round(blue(argb) * factor));
    }

    /** Relative luminance in 0-1 (sRGB weights, no gamma), used to pick readable text on a fill. */
    public static float luminance(int argb) {
        return (0.2126f * red(argb) + 0.7152f * green(argb) + 0.0722f * blue(argb)) / 255f;
    }

    /** {@code [hue 0-1, saturation 0-1, value 0-1]} of the RGB part. */
    public static float[] toHsv(int argb) {
        float r = red(argb) / 255f, g = green(argb) / 255f, b = blue(argb) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float d = max - min;
        float h;
        if (d == 0f) {
            h = 0f;
        } else if (max == r) {
            h = ((g - b) / d) % 6f;
        } else if (max == g) {
            h = (b - r) / d + 2f;
        } else {
            h = (r - g) / d + 4f;
        }
        h /= 6f;
        if (h < 0f) {
            h += 1f;
        }
        float s = max == 0f ? 0f : d / max;
        return new float[] {h, s, max};
    }

    /** Opaque RGB from HSV (all 0-1); combine with {@link #withAlpha}. */
    public static int fromHsv(float h, float s, float v) {
        h = ((h % 1f) + 1f) % 1f;
        s = Math.max(0f, Math.min(1f, s));
        v = Math.max(0f, Math.min(1f, v));
        float c = v * s;
        float hp = h * 6f;
        float x = c * (1f - Math.abs(hp % 2f - 1f));
        float r, g, b;
        switch ((int) hp) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        float m = v - c;
        return argb(255, Math.round((r + m) * 255f), Math.round((g + m) * 255f), Math.round((b + m) * 255f));
    }

    /**
     * Parses {@code #RRGGBB} (opaque) or {@code #AARRGGBB}; the {@code #} is optional. Returns
     * {@code null} for anything else, so callers keep their current value on a typo.
     */
    public static Integer parseHex(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        } else if (s.startsWith("0x") || s.startsWith("0X")) {
            s = s.substring(2);
        }
        if (s.length() != 6 && s.length() != 8) {
            return null;
        }
        try {
            long v = Long.parseLong(s, 16);
            return s.length() == 6 ? (int) (0xFF000000L | v) : (int) v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** {@code #RRGGBB} when opaque, else {@code #AARRGGBB}; upper-case. */
    public static String toHex(int argb) {
        return alpha(argb) == 0xFF
                ? String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF)
                : String.format(Locale.ROOT, "#%08X", argb);
    }
}
