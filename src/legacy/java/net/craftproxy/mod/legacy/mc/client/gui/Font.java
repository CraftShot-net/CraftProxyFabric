package net.craftproxy.mod.legacy.mc.client.gui;

import net.craftproxy.mod.legacy.font.Glyph;
import net.craftproxy.mod.legacy.font.Glyphs;
import net.craftproxy.mod.legacy.mc.ChatFormatting;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.network.chat.Style;
import net.craftproxy.mod.legacy.mc.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** Measures, wraps and draws styled text. {@link Glyphs} finds the letters: the mod's fonts, then Minecraft's. */
public class Font {
    public final int lineHeight = 9;

    private record Letter(int codePoint, Style style) {
    }

    // --- Measuring ---

    public int width(String text) {
        return width(sequence(text, Style.EMPTY));
    }

    public int width(Component text) {
        return width(sequence(text));
    }

    public int width(FormattedCharSequence text) {
        float[] width = {0};
        text.accept((index, style, codePoint) -> {
            width[0] += Glyphs.get(style, codePoint).advance();
            return true;
        });
        return (int) Math.ceil(width[0]);
    }

    /** The start of {@code text} that fits into {@code maxWidth}. */
    public String plainSubstrByWidth(String text, int maxWidth) {
        float width = 0;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            width += Glyphs.get(Style.EMPTY, codePoint).advance();
            if (width > maxWidth) return text.substring(0, i);
            i += Character.charCount(codePoint);
        }
        return text;
    }

    // --- Styled characters ---

    /** Applies {@code §} color codes, which are not drawn. */
    private static void addLetters(List<Letter> out, String text, Style base) {
        Style style = base;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            if (codePoint == '§' && i < text.length()) {
                ChatFormatting format = ChatFormatting.byCode(text.charAt(i));
                if (format != null) {
                    style = format == ChatFormatting.RESET ? base : style.applyFormat(format);
                    i++;
                    continue;
                }
            }
            out.add(new Letter(codePoint, style));
        }
    }

    private static FormattedCharSequence sequence(List<Letter> letters) {
        return sink -> {
            for (int i = 0; i < letters.size(); i++) {
                Letter letter = letters.get(i);
                if (!sink.accept(i, letter.style(), letter.codePoint())) return false;
            }
            return true;
        };
    }

    private static FormattedCharSequence sequence(String text, Style style) {
        List<Letter> letters = new ArrayList<>(text.length());
        addLetters(letters, text, style);
        return sequence(letters);
    }

    private static List<Letter> letters(Component text) {
        List<Letter> letters = new ArrayList<>();
        text.visit((style, part) -> addLetters(letters, part, style), Style.EMPTY);
        return letters;
    }

    public static FormattedCharSequence sequence(Component text) {
        return sequence(letters(text));
    }

    // --- Wrapping ---

    /** Wraps at spaces and line breaks; a word wider than a line is cut. */
    public List<FormattedCharSequence> split(Component text, int maxWidth) {
        List<Letter> letters = letters(text);
        List<FormattedCharSequence> lines = new ArrayList<>();
        int start = 0;
        int space = -1;
        float width = 0;
        for (int i = 0; i < letters.size(); i++) {
            Letter letter = letters.get(i);
            if (letter.codePoint() == '\n') {
                lines.add(line(letters, start, i));
                start = i + 1;
                space = -1;
                width = 0;
                continue;
            }
            if (letter.codePoint() == ' ') space = i;
            width += Glyphs.get(letter.style(), letter.codePoint()).advance();
            if (width <= maxWidth || i == start) continue;
            // At a space the line ends before it and the space itself disappears
            int end = space > start ? space : i;
            lines.add(line(letters, start, end));
            start = space > start ? space + 1 : i;
            i = start - 1;
            space = -1;
            width = 0;
        }
        if (start < letters.size()) lines.add(line(letters, start, letters.size()));
        return lines;
    }

    private static FormattedCharSequence line(List<Letter> letters, int start, int end) {
        return sequence(new ArrayList<>(letters.subList(start, end)));
    }

    // --- Drawing ---

    void draw(String text, float x, float y, int color, boolean shadow) {
        draw(sequence(text, Style.EMPTY), x, y, color, shadow);
    }

    void draw(FormattedCharSequence text, float x, float y, int color, boolean shadow) {
        if ((color & 0xFC000000) == 0) color |= 0xFF000000;
        if (shadow) drawPass(text, x + 1, y + 1, color, true);
        drawPass(text, x, y, color, false);
    }

    private void drawPass(FormattedCharSequence text, float startX, float y, int color, boolean shadow) {
        float[] x = {startX};
        text.accept((index, style, codePoint) -> {
            Glyph glyph = Glyphs.get(style, codePoint);
            int rgb = style.getColor() != null ? style.getColor().getValue() : color & 0xFFFFFF;
            if (shadow) rgb = (rgb & 0xFCFCFC) >> 2;
            int argb = color & 0xFF000000 | rgb;
            glyph.draw(x[0], y, argb, style.isItalic());
            float next = x[0] + glyph.advance();
            if (style.isUnderlined()) GuiGraphics.quad(x[0], y + 8, next, y + 8 + Glyphs.hairline(), argb);
            if (style.isStrikethrough()) GuiGraphics.quad(x[0], y + 4, next, y + 4 + Glyphs.hairline(), argb);
            x[0] = next;
            return true;
        });
    }
}
