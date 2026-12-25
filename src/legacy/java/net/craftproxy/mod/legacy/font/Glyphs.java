package net.craftproxy.mod.legacy.font;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.network.chat.Style;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;

import java.util.HashMap;
import java.util.Map;

/** Finds the glyph of a character: the font of its style, then Inter, the emoji, and Minecraft's font. Render thread only. */
public final class Glyphs {
    private static final int MAX_SCALE = 8;
    private static final String NAMESPACE = "craftproxy";
    private static final String UI = "ui/";
    private static final Map<String, FontFile> FONTS = new HashMap<>();
    private static final Map<Integer, Glyph> VANILLA = new HashMap<>();

    private Glyphs() {
    }

    public static Glyph get(Style style, int codePoint) {
        Glyph glyph = null;
        if (style.getFont().getNamespace().equals(NAMESPACE)) glyph = lookup(style.getFont().getPath(), codePoint);
        else if (style.isBold()) glyph = lookup(UI + "bold", codePoint);
        if (glyph == null) glyph = lookup(UI + "regular", codePoint);
        if (glyph == null) glyph = lookup("emoji", codePoint);
        return glyph != null ? glyph : VANILLA.computeIfAbsent(codePoint, Vanilla::new);
    }

    /** There is one font file per GUI scale, so a glyph pixel is exactly a screen pixel. */
    private static Glyph lookup(String path, int codePoint) {
        String name = path.startsWith(UI) ? path + "_" + Math.min(MAX_SCALE, GuiGraphics.scale()) : path;
        return FONTS.computeIfAbsent(name, FontFile::load).glyph(codePoint);
    }

    /** One GUI unit of line at small scales, half of one at larger scales. */
    public static float hairline() {
        int scale = GuiGraphics.scale();
        return Math.max(1, scale / 2) / (float) scale;
    }

    /** Characters the mod's fonts lack (Chinese, symbols, ...). */
    private static final class Vanilla implements Glyph {
        private final String text;

        Vanilla(int codePoint) {
            this.text = Character.isBmpCodePoint(codePoint) ? String.valueOf((char) codePoint) : "?";
        }

        private static FontRenderer renderer() {
            return Minecraft.getMinecraft().fontRendererObj;
        }

        @Override
        public float advance() {
            return Math.max(0, renderer().getCharWidth(text.charAt(0)));
        }

        @Override
        public void draw(float x, float y, int color, boolean italic) {
            GlStateManager.enableTexture2D();
            renderer().drawString(text, x, y, color, false);
            GlStateManager.color(1, 1, 1, 1);
        }
    }
}
