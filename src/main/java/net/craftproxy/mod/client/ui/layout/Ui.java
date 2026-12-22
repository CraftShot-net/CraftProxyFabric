package net.craftproxy.mod.client.ui.layout;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.gui.Font;

import java.util.function.Consumer;

/**
 * What {@link Node}s need while they draw: canvas, font, mouse, click targets, hover animations and tooltips.
 * A screen has one and points it at the current frame with {@link #begin}.
 */
public final class Ui {
    private static final int OFF_SCREEN = -10000;

    public final Font font;
    public final Hits hits;
    private final Anim.Group<String> anims;
    private final Consumer<String> tooltip;

    public Gfx g;
    /** Mouse position; far away while it can not reach what is being drawn. */
    public int mouseX, mouseY;
    /** Opaque color behind the node being drawn; avatars paint their round corners with it. */
    public int surface = Theme.WINDOW;
    private int visibleTop = Integer.MIN_VALUE, visibleBottom = Integer.MAX_VALUE;

    public Ui(Font font, Hits hits, Anim.Group<String> anims, Consumer<String> tooltip) {
        this.font = font;
        this.hits = hits;
        this.anims = anims;
        this.tooltip = tooltip;
    }

    public void begin(Gfx g, int mouseX, int mouseY) {
        this.g = g;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.surface = Theme.WINDOW;
    }

    public boolean hovered(int x, int y, int w, int h) {
        return UiRender.inside(mouseX, mouseY, x, y, w, h);
    }

    /** Eases the value of {@code key} towards 1 while {@code on}, otherwise towards 0. */
    public float ease(String key, boolean on) {
        return anims.update(key, on);
    }

    public void tooltip(String text) {
        tooltip.accept(text);
    }

    /** Whether a scrolled list shows any of the rows from {@code y} to {@code y + h}. */
    boolean visible(int y, int h) {
        return y + h >= visibleTop && y <= visibleBottom;
    }

    /** Draws {@code node} at its natural height for {@code w} and returns that height. */
    public int draw(Node node, int x, int y, int w) {
        int h = node.height(this, w);
        node.draw(this, x, y, w, h);
        return h;
    }

    /** Draws {@code content} into {@code area}, scrolled and clipped, with room for the scrollbar. */
    public void scroll(ScrollArea area, int x, int y, int w, int h, Node content) {
        scroll(area, x, y, w, h, Space.M, content);
    }

    /** @param barRoom width kept free for the scrollbar */
    public void scroll(ScrollArea area, int x, int y, int w, int h, int barRoom, Node content) {
        area.setBounds(x, y, w, h);
        int contentW = w - barRoom;
        area.setContentHeight(content.height(this, contentW));
        area.update();

        int realX = mouseX, realY = mouseY;
        if (!area.contains(mouseX, mouseY)) mouseX = mouseY = OFF_SCREEN;
        visibleTop = y;
        visibleBottom = y + h;
        area.begin(g);
        hits.clip(x, y, w, h);
        draw(content, x, y - area.offset(), contentW);
        hits.clearClip();
        visibleTop = Integer.MIN_VALUE;
        visibleBottom = Integer.MAX_VALUE;
        mouseX = realX;
        mouseY = realY;
        area.end(g, mouseX, mouseY);
    }
}
