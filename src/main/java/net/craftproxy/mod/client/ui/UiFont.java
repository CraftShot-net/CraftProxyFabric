package net.craftproxy.mod.client.ui;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
//? if >=1.13
import net.craftproxy.mod.client.mixin.FontAccessorMixin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=1.21.9 {
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.FontDescription;
//?}
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * Smooth font (Inter) of the CraftProxy UI. {@link #get} behaves like Minecraft's font, but plain text uses
 * Inter; characters it lacks (emoji, Chinese, ...) still come from Minecraft's fonts. There is one font file per
 * GUI scale, so a glyph pixel is exactly a screen pixel.
 */
public final class UiFont {
    private static final int MAX_SCALE = 8;
    private static final String FOLDER = "ui/";
    private static final Identifier REGULAR = id("regular");
    private static final Identifier BOLD = id("bold");
    private static final Identifier TITLE = id("title");
    private static final Identifier SMALL = id("small");
    private static final Map<Identifier, Identifier[]> SCALED = new HashMap<>();

    private static Font font;

    private UiFont() {
    }

    private static Identifier id(String name) {
        return ClientCompat.id(CraftProxy.MOD_ID, FOLDER + name);
    }

    /** Font to measure and draw the text of CraftProxy's screens with. */
    public static Font get() {
        if (font == null) font = create();
        return font;
    }

    /** Semibold; replaces Minecraft's bold, which only draws every letter twice. */
    public static Style bold(Style style) {
        return ClientCompat.withFont(style, BOLD);
    }

    /** Larger, for headings. */
    public static Style title(Style style) {
        return ClientCompat.withFont(style, TITLE);
    }

    /** Smaller, for descriptions. */
    public static Style small(Style style) {
        return ClientCompat.withFont(style, SMALL);
    }

    /** The font file for the current GUI scale, or {@code id} itself if it is not one of ours. */
    private static Identifier scaled(Identifier id) {
        if (!id.getNamespace().equals(CraftProxy.MOD_ID) || !id.getPath().startsWith(FOLDER)) return id;
        int scale = Math.min(MAX_SCALE, Gfx.pixelScale());
        Identifier[] sizes = SCALED.computeIfAbsent(id, k -> new Identifier[MAX_SCALE + 1]);
        if (sizes[scale] == null) sizes[scale] = ClientCompat.id(id.getNamespace(), id.getPath() + "_" + scale);
        return sizes[scale];
    }

    //? if >=1.21.9 {
    private static Font create() {
        return new Font(new Font.Provider() {
            private final Map<Identifier, FontDescription> descriptions = new HashMap<>();

            private Font.Provider vanilla() {
                return ((FontAccessorMixin) Minecraft.getInstance().font).craftproxy$provider();
            }

            @Override
            public GlyphSource glyphs(FontDescription description) {
                if (!(description instanceof FontDescription.Resource resource)) return vanilla().glyphs(description);
                Identifier id = scaled(FontDescription.DEFAULT.equals(description) ? REGULAR : resource.id());
                return vanilla().glyphs(descriptions.computeIfAbsent(id, FontDescription.Resource::new));
            }

            @Override
            public EffectGlyph effect() {
                return vanilla().effect();
            }
        });
    }
    //?} else if <1.13 {
    /*// The adapter already picks the font file for the GUI scale.
    private static Font create() {
        return new Font();
    }
    *///?} else {
    /*private static Font create() {
        return new Font(id -> ((FontAccessorMixin) Minecraft.getInstance().font).craftproxy$fonts()
                .apply(scaled(Style.DEFAULT_FONT.equals(id) ? REGULAR : id)), false);
    }
    *///?}
}
