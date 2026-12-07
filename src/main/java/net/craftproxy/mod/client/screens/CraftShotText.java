package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.Emojis;
import net.craftproxy.mod.client.chat.LinkPreviews;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Captions and comments of in-game CraftShot: word wrapped, color emoji, and {@code @mentions} and links as
 * clickable spans (a mention opens the profile, a link the post in game or the browser).
 * Layouts are cached per text and width, since they are drawn every frame.
 */
final class CraftShotText {
    static final int LINE_H = 10;
    private static final Pattern MENTION = Pattern.compile("@([A-Za-z0-9_]{1,16})");
    private static final int CACHE_SIZE = 600;

    /** A piece of one line; {@code mention} or {@code link} make it clickable. */
    record Span(String text, int x, int w, String mention, String link) {
        boolean clickable() {
            return mention != null || link != null;
        }
    }

    record Line(List<Span> spans) {
    }

    private record Token(String text, String mention, String link) {
    }

    private static final Map<String, List<Line>> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Line>> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private CraftShotText() {
    }

    static int width(Font font, String text) {
        return font.width(Emojis.component(text));
    }

    /** Wrapped lines of {@code text} at most {@code maxW} wide. */
    static List<Line> layout(Font font, String text, int maxW) {
        if (text == null || text.isBlank() || maxW < 10) return List.of();
        String key = maxW + "\u0000" + text;
        List<Line> cached = CACHE.get(key);
        if (cached != null) return cached;
        List<Line> lines = wrap(font, tokens(text.strip()), maxW);
        CACHE.put(key, lines);
        return lines;
    }

    /** Plain text, mentions and links in order. */
    private static List<Token> tokens(String text) {
        List<Token> tokens = new ArrayList<>();
        List<LinkPreviews.Link> links = LinkPreviews.find(text);
        int pos = 0;
        for (LinkPreviews.Link link : links) {
            if (link.start() > pos) mentions(text.substring(pos, link.start()), tokens);
            tokens.add(new Token(text.substring(link.start(), link.end()), null, link.url()));
            pos = link.end();
        }
        if (pos < text.length()) mentions(text.substring(pos), tokens);
        return tokens;
    }

    private static void mentions(String text, List<Token> tokens) {
        Matcher matcher = MENTION.matcher(text);
        int pos = 0;
        while (matcher.find()) {
            // "mail@name" is no mention
            if (matcher.start() > 0 && Character.isLetterOrDigit(text.charAt(matcher.start() - 1))) continue;
            if (matcher.start() > pos) tokens.add(new Token(text.substring(pos, matcher.start()), null, null));
            tokens.add(new Token(matcher.group(), matcher.group(1), null));
            pos = matcher.end();
        }
        if (pos < text.length()) tokens.add(new Token(text.substring(pos), null, null));
    }

    private static List<Line> wrap(Font font, List<Token> tokens, int maxW) {
        List<Line> lines = new ArrayList<>();
        List<Span> line = new ArrayList<>();
        int x = 0;
        for (Token token : tokens) {
            // Pieces: words, runs of spaces and line breaks; a mention or link is one word
            List<String> pieces = token.mention() != null || token.link() != null ? List.of(token.text()) : split(token.text());
            for (String piece : pieces) {
                if (piece.equals("\n")) {
                    lines.add(new Line(line));
                    line = new ArrayList<>();
                    x = 0;
                    continue;
                }
                boolean space = piece.isBlank();
                if (space && x == 0) continue;
                int w = width(font, piece);
                if (x + w > maxW && x > 0) {
                    lines.add(new Line(line));
                    line = new ArrayList<>();
                    x = 0;
                    if (space) continue;
                }
                if (w > maxW) {
                    // A word longer than the line is cut where it no longer fits
                    String rest = piece;
                    while (!rest.isEmpty()) {
                        int end = rest.length();
                        while (end > 1 && width(font, rest.substring(0, end)) > maxW - x) end = rest.offsetByCodePoints(end, -1);
                        String part = rest.substring(0, end);
                        int pw = width(font, part);
                        line.add(new Span(part, x, pw, token.mention(), token.link()));
                        x += pw;
                        rest = rest.substring(end);
                        if (!rest.isEmpty()) {
                            lines.add(new Line(line));
                            line = new ArrayList<>();
                            x = 0;
                        }
                    }
                    continue;
                }
                line.add(new Span(piece, x, w, token.mention(), token.link()));
                x += w;
            }
        }
        if (!line.isEmpty()) lines.add(new Line(line));
        return lines;
    }

    private static List<String> split(String text) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                if (i > start) pieces.add(text.substring(start, i));
                pieces.add("\n");
                start = i + 1;
            } else if (c == ' ' && i > start && text.charAt(i - 1) != ' ') {
                pieces.add(text.substring(start, i));
                start = i;
            } else if (c != ' ' && i > start && text.charAt(i - 1) == ' ') {
                pieces.add(text.substring(start, i));
                start = i;
            }
        }
        if (start < text.length()) pieces.add(text.substring(start));
        return pieces;
    }

    /**
     * Draws up to {@code maxLines} lines (0 = all) and registers the clickable spans.
     * Returns the height drawn.
     */
    static int draw(CraftShotScreen s, Gfx g, List<Line> lines, int x, int y, int color, int maxLines, int mx, int my) {
        int count = maxLines > 0 ? Math.min(maxLines, lines.size()) : lines.size();
        for (int i = 0; i < count; i++) {
            int ly = y + i * LINE_H;
            for (Span span : lines.get(i).spans()) {
                int sx = x + span.x();
                boolean hovered = span.clickable() && UiRender.inside(mx, my, sx, ly - 1, span.w(), LINE_H);
                MutableComponent text;
                if (span.clickable()) {
                    int linkColor = hovered ? Theme.TEXT : Theme.ACCENT_HOVER;
                    text = Emojis.component(span.text(), Style.EMPTY.withColor(linkColor & 0xFFFFFF).withUnderlined(hovered || span.link() != null));
                } else {
                    text = Emojis.component(span.text());
                }
                UiRender.text(g, s.font(), text, sx, ly, color);
                if (span.mention() != null) {
                    String name = span.mention();
                    s.hits.add(sx, ly - 1, span.w(), LINE_H, () -> s.openProfile(name));
                } else if (span.link() != null) {
                    String link = span.link();
                    s.hits.add(sx, ly - 1, span.w(), LINE_H, () -> s.openLink(link));
                    if (hovered) s.tooltip(link);
                }
            }
        }
        return count * LINE_H;
    }
}
