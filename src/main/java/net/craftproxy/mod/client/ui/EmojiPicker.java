package net.craftproxy.mod.client.ui;

import net.craftproxy.mod.client.chat.Emojis;
import net.craftproxy.mod.client.compat.Gfx;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.function.Consumer;

/**
 * Popup grid of the {@link Emojis} with a tab per category. In reaction mode a row of quick reactions
 * comes first and a pick closes the popup; in the composer it stays open for typing several emoji.
 * The screen forwards clicks, scrolling and drawing while {@link #isOpen()}.
 */
public class EmojiPicker {
    public static final int WIDTH = 176;
    public static final int HEIGHT = 136;
    private static final int CELL = 15;
    private static final int COLUMNS = 11;
    private static final int TAB_H = 16;
    private static final int QUICK_H = 18;

    private boolean open;
    private boolean reactionMode;
    private Consumer<String> onPick;
    private int x, y;
    private int category;
    private int scroll;

    public boolean isOpen() {
        return open;
    }

    public boolean isReactionMode() {
        return open && reactionMode;
    }

    /**
     * Opens with its bottom-left corner near ({@code anchorX}, {@code anchorY}), kept on screen.
     * {@code reaction}: quick reactions on top, and the picker closes after a pick.
     */
    public void open(int anchorX, int anchorY, int screenW, int screenH, boolean reaction, Consumer<String> onPick) {
        this.open = true;
        this.reactionMode = reaction;
        this.onPick = onPick;
        int h = height();
        this.x = Math.max(4, Math.min(anchorX, screenW - WIDTH - 4));
        this.y = anchorY - h < 4 ? Math.min(anchorY + 4, screenH - h - 4) : anchorY - h;
        this.scroll = 0;
    }

    public void close() {
        open = false;
        onPick = null;
    }

    private int height() {
        return HEIGHT + (reactionMode ? QUICK_H : 0);
    }

    public boolean contains(double mx, double my) {
        return open && UiRender.inside(mx, my, x, y, WIDTH, height());
    }

    private int gridTop() {
        return y + (reactionMode ? QUICK_H : 0) + TAB_H + 3;
    }

    private int gridHeight() {
        return y + height() - 4 - gridTop();
    }

    private List<String> emojis() {
        return Emojis.CATEGORIES.get(category).emojis();
    }

    private int maxScroll() {
        int rows = (emojis().size() + COLUMNS - 1) / COLUMNS;
        return Math.max(0, rows * CELL - gridHeight());
    }

    public void draw(Gfx g, Font font, int mx, int my) {
        hoverLabel = null;
        if (!open) return;
        int h = height();
        UiRender.shadow(g, x, y, WIDTH, h, 5, 4);
        UiRender.card(g, x, y, WIDTH, h, 5, Theme.SIDEBAR, Theme.BORDER_STRONG);

        int top = y + 3;
        if (reactionMode) {
            List<String> quick = Emojis.QUICK_REACTIONS;
            int qx = x + 6;
            for (String emoji : quick) {
                boolean hovered = UiRender.inside(mx, my, qx - 2, top, CELL + 4, QUICK_H - 2);
                if (hovered) UiRender.roundRect(g, qx - 2, top, CELL + 4, QUICK_H - 2, 3, Theme.SURFACE_HOVER);
                UiRender.text(g, font, Emojis.component(emoji), qx + 3, top + 4, Theme.TEXT);
                qx += CELL + 6;
            }
            UiRender.divider(g, x + 4, x + WIDTH - 4, top + QUICK_H - 1, Theme.DIVIDER);
            top += QUICK_H;
        }

        // Category tabs: the first emoji of each category stands for it.
        int tabW = (WIDTH - 8) / Emojis.CATEGORIES.size();
        for (int i = 0; i < Emojis.CATEGORIES.size(); i++) {
            int tx = x + 4 + i * tabW;
            boolean hovered = UiRender.inside(mx, my, tx, top, tabW, TAB_H);
            if (i == category) UiRender.roundRect(g, tx + 1, top, tabW - 2, TAB_H, 3, Theme.SURFACE_ACTIVE);
            else if (hovered) UiRender.roundRect(g, tx + 1, top, tabW - 2, TAB_H, 3, Theme.SURFACE_HOVER);
            UiRender.text(g, font, Emojis.component(Emojis.CATEGORIES.get(i).emojis().get(0)), tx + tabW / 2 - 4, top + 4, Theme.TEXT);
            if (hovered) hoverLabel = I18n.get("screen.craftproxy.social.emoji.category." + Emojis.CATEGORIES.get(i).key());
        }

        int gx = x + 4 + (WIDTH - 8 - COLUMNS * CELL) / 2;
        int gy = gridTop();
        int gh = gridHeight();
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        g.enableScissor(x + 2, gy, x + WIDTH - 2, gy + gh);
        List<String> emojis = emojis();
        for (int i = 0; i < emojis.size(); i++) {
            int cx = gx + (i % COLUMNS) * CELL;
            int cy = gy + (i / COLUMNS) * CELL - scroll;
            if (cy + CELL < gy || cy > gy + gh) continue;
            boolean hovered = my >= gy && my < gy + gh && UiRender.inside(mx, my, cx, cy, CELL, CELL);
            if (hovered) UiRender.roundRect(g, cx, cy, CELL, CELL, 3, Theme.SURFACE_HOVER);
            UiRender.text(g, font, Emojis.component(emojis.get(i)), cx + 3, cy + 4, Theme.TEXT);
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            int trackH = gh;
            int thumbH = Math.max(10, trackH * trackH / (trackH + maxScroll()));
            int thumbY = gy + (trackH - thumbH) * scroll / maxScroll();
            UiRender.roundRect(g, x + WIDTH - 5, thumbY, 2, thumbH, 1, Theme.BORDER_STRONG);
        }
    }

    /** Name of the hovered category tab after {@link #draw}, for the screen's tooltip; {@code null} otherwise. */
    public String hoverLabel;

    /** Handles a click while open; a click outside closes. Always consumes the click. */
    public boolean click(double mx, double my) {
        if (!open) return false;
        if (!contains(mx, my)) {
            close();
            return true;
        }
        int top = y + 3;
        if (reactionMode) {
            int qx = x + 6;
            for (String emoji : Emojis.QUICK_REACTIONS) {
                if (UiRender.inside(mx, my, qx - 2, top, CELL + 4, QUICK_H - 2)) {
                    pick(emoji);
                    return true;
                }
                qx += CELL + 6;
            }
            top += QUICK_H;
        }
        int tabW = (WIDTH - 8) / Emojis.CATEGORIES.size();
        if (my >= top && my < top + TAB_H) {
            int i = (int) ((mx - (x + 4)) / tabW);
            if (i >= 0 && i < Emojis.CATEGORIES.size() && i != category) {
                UiButton.playClick();
                category = i;
                scroll = 0;
            }
            return true;
        }
        int gx = x + 4 + (WIDTH - 8 - COLUMNS * CELL) / 2;
        int gy = gridTop();
        if (my < gy || my >= gy + gridHeight() || mx < gx || mx >= gx + COLUMNS * CELL) return true;
        int index = (int) ((my - gy + scroll) / CELL) * COLUMNS + (int) ((mx - gx) / CELL);
        List<String> emojis = emojis();
        if (index >= 0 && index < emojis.size()) pick(emojis.get(index));
        return true;
    }

    private void pick(String emoji) {
        UiButton.playClick();
        Consumer<String> target = onPick;
        if (reactionMode) close();
        if (target != null) target.accept(emoji);
    }

    public boolean scroll(double mx, double my, double amount) {
        if (!contains(mx, my)) return false;
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.round(amount * CELL)));
        return true;
    }
}
