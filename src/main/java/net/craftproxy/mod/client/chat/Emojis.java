package net.craftproxy.mod.client.chat;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Color emoji for chats: a curated set of Twemoji (CC-BY 4.0, https://github.com/jdecked/twemoji)
 * packed into the bitmap font {@code craftproxy:emoji}. {@code minecraft:default} and {@code minecraft:uniform}
 * reference it ahead of their own providers, so these emoji show in color in every text of the game
 * (input fields, vanilla chat, signs) instead of the monochrome Unifont glyph. Bitmap glyphs take the
 * text color as tint: {@link #component} draws them white, for our own screens where text is gray.
 * <p>
 * The atlas and the list below are generated together; add an emoji to both.
 */
public final class Emojis {
    public static final Identifier FONT = CraftProxy.id("emoji");
    private static final int VARIATION_SELECTOR = 0xFE0F;

    /** A tab of the picker; {@code key} names it in the language files ({@code ...emoji.category.<key>}). */
    public record Category(String key, List<String> emojis) {
    }

    public static final List<Category> CATEGORIES = List.of(
            new Category("smileys", List.of("\ud83d\ude00", "\ud83d\ude03", "\ud83d\ude04", "\ud83d\ude01", "\ud83d\ude06", "\ud83d\ude05", "\ud83e\udd23", "\ud83d\ude02", "\ud83d\ude42", "\ud83d\ude09", "\ud83d\ude0a", "\ud83d\ude07", "\ud83e\udd70", "\ud83d\ude0d", "\ud83e\udd29", "\ud83d\ude18", "\ud83d\ude0b", "\ud83d\ude1b", "\ud83d\ude1c", "\ud83e\udd2a", "\ud83d\ude1d", "\ud83e\udd11", "\ud83e\udd17", "\ud83e\udd2d", "\ud83e\udd14", "\ud83e\udd10", "\ud83e\udd28", "\ud83d\ude10", "\ud83d\ude11", "\ud83d\ude36", "\ud83d\ude0f", "\ud83d\ude12", "\ud83d\ude44", "\ud83d\ude2c", "\ud83d\ude0c", "\ud83d\ude14", "\ud83d\ude2a", "\ud83d\ude34", "\ud83d\ude37", "\ud83e\udd12", "\ud83e\udd22", "\ud83e\udd2e", "\ud83e\udd75", "\ud83e\udd76", "\ud83e\udd74", "\ud83d\ude35", "\ud83e\udd2f", "\ud83e\udd20", "\ud83e\udd73", "\ud83d\ude0e", "\ud83e\udd13", "\ud83d\ude15", "\ud83d\ude1f", "\ud83d\ude41", "\ud83d\ude2e", "\ud83d\ude32", "\ud83d\ude33", "\ud83e\udd7a", "\ud83d\ude26", "\ud83d\ude28", "\ud83d\ude30", "\ud83d\ude25", "\ud83d\ude22", "\ud83d\ude2d", "\ud83d\ude31", "\ud83d\ude16", "\ud83d\ude23", "\ud83d\ude1e", "\ud83d\ude13", "\ud83d\ude29", "\ud83d\ude2b", "\ud83e\udd71", "\ud83d\ude24", "\ud83d\ude21", "\ud83d\ude20", "\ud83e\udd2c", "\ud83d\ude08", "\ud83d\udc7f", "\ud83d\udc80", "\ud83d\udca9", "\ud83e\udd21", "\ud83d\udc7b", "\ud83d\udc7d", "\ud83e\udd16")),
            new Category("people", List.of("\ud83d\udc4b", "\u270b", "\ud83d\udc4c", "\u270c\ufe0f", "\ud83e\udd1e", "\ud83e\udd1f", "\ud83e\udd18", "\ud83e\udd19", "\ud83d\udc48", "\ud83d\udc49", "\ud83d\udc46", "\ud83d\udc47", "\u261d\ufe0f", "\ud83d\udc4d", "\ud83d\udc4e", "\u270a", "\ud83d\udc4a", "\ud83d\udc4f", "\ud83d\ude4c", "\ud83d\udc50", "\ud83e\udd1d", "\ud83d\ude4f", "\ud83d\udcaa", "\ud83d\udc40", "\ud83e\udde0")),
            new Category("symbols", List.of("\u2764\ufe0f", "\ud83e\udde1", "\ud83d\udc9b", "\ud83d\udc9a", "\ud83d\udc99", "\ud83d\udc9c", "\ud83d\udda4", "\ud83e\udd0d", "\ud83d\udc94", "\ud83d\udc95", "\ud83d\udc96", "\ud83d\udcaf", "\ud83d\udca2", "\ud83d\udca5", "\ud83d\udcab", "\ud83d\udca6", "\ud83d\udca8", "\ud83d\udcac", "\ud83d\udca4", "\u2728", "\ud83d\udd25", "\u2b50", "\ud83c\udf1f", "\u26a1", "\u2705", "\u274c", "\u2753", "\u2757", "\ud83d\udeab", "\ud83d\udd14", "\ud83c\udfb5")),
            new Category("activities", List.of("\ud83c\udf89", "\ud83c\udf8a", "\ud83c\udf81", "\ud83c\udfc6", "\ud83e\udd47", "\ud83c\udfae", "\ud83c\udfaf", "\ud83c\udfb2", "\u2694\ufe0f", "\ud83d\udee1\ufe0f", "\ud83c\udff9", "\u26cf\ufe0f", "\ud83e\ude93", "\ud83d\udd28", "\ud83d\udc8e", "\ud83e\ude99", "\ud83d\udcb0", "\ud83d\udce6", "\ud83d\udd11", "\ud83d\udddd\ufe0f", "\ud83d\udca3", "\ud83e\udde8", "\ud83d\udd6f\ufe0f", "\ud83e\udded", "\ud83d\uddfa\ufe0f", "\ud83c\udfe0", "\ud83c\udff0", "\u26fa")),
            new Category("nature", List.of("\ud83c\udf0d", "\ud83c\udf0b", "\u26f0\ufe0f", "\ud83c\udf32", "\ud83c\udf33", "\ud83c\udf34", "\ud83c\udf35", "\ud83c\udf44", "\ud83c\udf3e", "\ud83c\udf38", "\ud83c\udf39", "\ud83c\udf37", "\ud83c\udf40", "\u2600\ufe0f", "\ud83c\udf19", "\u2601\ufe0f", "\ud83c\udf27\ufe0f", "\u26c8\ufe0f", "\u2744\ufe0f", "\u26c4", "\ud83c\udf0a", "\ud83c\udf08", "\ud83d\udc36", "\ud83d\udc31", "\ud83d\udc37", "\ud83d\udc2e", "\ud83d\udc14", "\ud83d\udc3a", "\ud83e\udd8a", "\ud83d\udc3b", "\ud83d\udc3c", "\ud83d\udc38", "\ud83d\udc0d", "\ud83d\udd77\ufe0f", "\ud83d\udc1d", "\ud83d\udc1f", "\ud83d\udc19", "\ud83d\udc22", "\ud83d\udc0e", "\ud83d\udc11", "\ud83e\udd87", "\ud83e\udd89")),
            new Category("food", List.of("\ud83c\udf4e", "\ud83c\udf4f", "\ud83c\udf49", "\ud83c\udf53", "\ud83c\udf6a", "\ud83c\udf82", "\ud83c\udf70", "\ud83c\udf55", "\ud83c\udf54", "\ud83c\udf5e", "\ud83c\udf56", "\ud83c\udf57", "\ud83e\udd55", "\ud83e\udd54", "\ud83c\udf6f", "\ud83e\udd5b", "\u2615", "\ud83c\udf7a"))
    );

    /** Quick choices offered first when reacting to a message. */
    public static final List<String> QUICK_REACTIONS = List.of(
            "\ud83d\udc4d", "\u2764\ufe0f", "\ud83d\ude02", "\ud83d\ude2e", "\ud83d\ude22", "\ud83d\udd25");

    private static final Set<Integer> IN_FONT = new HashSet<>();

    static {
        for (Category category : CATEGORIES) {
            for (String emoji : category.emojis()) IN_FONT.add(emoji.codePointAt(0));
        }
    }

    private Emojis() {
    }

    /** Whether the code point is drawn from the emoji font. */
    public static boolean inFont(int codePoint) {
        return IN_FONT.contains(codePoint) || codePoint == VARIATION_SELECTOR;
    }

    /** {@code text} with {@code base} style; the emoji of the font in color, everything else as usual. */
    public static MutableComponent component(String text, Style base) {
        MutableComponent result = Component.empty();
        int runStart = 0;
        boolean runEmoji = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            boolean emoji = inFont(cp);
            if (i > runStart && emoji != runEmoji) {
                result.append(run(text.substring(runStart, i), base, runEmoji));
                runStart = i;
            }
            runEmoji = emoji;
            i += Character.charCount(cp);
        }
        if (runStart < text.length()) result.append(run(text.substring(runStart), base, runEmoji));
        return result;
    }

    public static MutableComponent component(String text) {
        return component(text, Style.EMPTY);
    }

    private static MutableComponent run(String text, Style base, boolean emoji) {
        // White, so the color of the bitmap shows instead of being tinted with the text color.
        Style style = emoji ? ClientCompat.withFont(base, FONT).withColor(ChatFormatting.WHITE) : base;
        return Component.literal(text).withStyle(style);
    }
}
