package net.craftproxy.mod.client.ui;

/**
 * Colors and small color math shared by every CraftProxy screen.
 * All colors are ARGB.
 */
public final class Theme {
    private Theme() {
    }

    // --- Surfaces (darkest to lightest) ---
    public static final int SCRIM = 0xA6000000;
    public static final int WINDOW = 0xFF0A0A0A;
    public static final int SIDEBAR = 0xFF0A0A0A;
    public static final int SURFACE = 0xFF141414;
    public static final int SURFACE_HOVER = 0xFF1C1C1C;
    public static final int SURFACE_ACTIVE = 0xFF262626;
    public static final int INPUT = 0xFF0F0F0F;
    public static final int BORDER = 0xFF262626;
    public static final int BORDER_STRONG = 0xFF3A3A3A;
    public static final int DIVIDER = 0xFF1F1F1F;

    // --- Text ---
    public static final int TEXT = 0xFFFAFAFA;
    public static final int TEXT_SECONDARY = 0xFFA1A1A1;
    public static final int TEXT_MUTED = 0xFF8A8A8A;
    /** On white ({@link #ACCENT}) areas. */
    public static final int TEXT_ON_ACCENT = 0xFF0A0A0A;
    /** On red and green areas. */
    public static final int TEXT_ON_COLOR = 0xFFFFFFFF;

    // --- Accent & states ---
    public static final int ACCENT = 0xFFFAFAFA;
    public static final int ACCENT_HOVER = 0xFFD9D9D9;
    public static final int ACCENT_DIM = 0xFF2E2E2E;
    public static final int SUCCESS = 0xFF34C47C;
    public static final int SUCCESS_HOVER = 0xFF4BD88F;
    public static final int DANGER = 0xFFEF4F5A;
    public static final int DANGER_HOVER = 0xFFFF6872;
    public static final int WARNING = 0xFFF5A524;
    public static final int ONLINE = 0xFF3DD68C;
    public static final int OFFLINE = 0xFF6B6B6B;

    // --- Chat ---
    public static final int BUBBLE_OUT = 0xFF2E2E2E;
    public static final int BUBBLE_IN = 0xFF1C1C1C;

    // --- Sizes (distances and radii are in layout.Space) ---
    public static final int HEADER_HEIGHT = 30;

    /** Replaces the alpha channel. */
    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (clamp(alpha) << 24);
    }

    /** Multiplies the alpha channel by {@code factor} (0..1). */
    public static int fade(int color, float factor) {
        int a = (color >>> 24) & 0xFF;
        return withAlpha(color, Math.round(a * clamp01(factor)));
    }

    /** Linear blend between two ARGB colors. */
    public static int mix(int from, int to, float t) {
        t = clamp01(t);
        int a = lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, t);
        int r = lerp((from >> 16) & 0xFF, (to >> 16) & 0xFF, t);
        int g = lerp((from >> 8) & 0xFF, (to >> 8) & 0xFF, t);
        int b = lerp(from & 0xFF, to & 0xFF, t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Brightens ({@code amount} > 0) or darkens a color, keeping alpha. */
    public static int shade(int color, float amount) {
        return amount >= 0
                ? mix(color, withAlpha(0xFFFFFF, (color >>> 24) & 0xFF), amount)
                : mix(color, withAlpha(0x000000, (color >>> 24) & 0xFF), -amount);
    }

    private static int lerp(int a, int b, float t) {
        return Math.round(a + (b - a) * t);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    static float clamp01(float v) {
        return Math.max(0.0F, Math.min(1.0F, v));
    }
}
