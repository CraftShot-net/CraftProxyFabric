package net.craftproxy.mod.client.ui.layout;

import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Row or column of nodes with optional padding, background, border, hover effect and click actions. */
public final class Box extends Node {
    private final boolean horizontal;
    private final List<Node> children = new ArrayList<>();
    private int gap;
    private boolean centered;
    private int left, top, right, bottom;
    private int minHeight;
    private int background, border, hoverBackground;
    private int radius = Space.RADIUS_M;
    private int inset;
    private String key;
    private boolean selected;
    private String tooltip;
    private Hits.Action onClick, onMenu;

    Box(boolean horizontal, Node... children) {
        this.horizontal = horizontal;
        for (Node child : children) add(child);
    }

    /** Adds a child; {@code null} is skipped, so optional parts can be written inline. */
    public Box add(Node child) {
        if (child != null) children.add(child);
        return this;
    }

    /** Distance between the children. */
    public Box gap(int gap) {
        this.gap = gap;
        return this;
    }

    public Box pad(int all) {
        return pad(all, all, all, all);
    }

    public Box pad(int horizontal, int vertical) {
        return pad(horizontal, vertical, horizontal, vertical);
    }

    public Box pad(int left, int top, int right, int bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        return this;
    }

    public Box minHeight(int minHeight) {
        this.minHeight = minHeight;
        return this;
    }

    public boolean isEmpty() {
        return children.isEmpty();
    }

    /** Children keep their own width and sit in the middle instead of filling the column (or starting left in the row). */
    public Box centered() {
        this.centered = true;
        return this;
    }

    public Box background(int color, int radius) {
        this.background = color;
        this.radius = radius;
        return this;
    }

    public Box border(int color) {
        this.border = color;
        return this;
    }

    /** Fades to {@code color} under the mouse; {@code key} identifies the element across frames. */
    public Box hover(String key, int color) {
        this.key = key;
        this.hoverBackground = color;
        return this;
    }

    /** Background, border and hover effect stay this far away from the edge. */
    public Box inset(int inset) {
        this.inset = inset;
        return this;
    }

    public Box selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public Box tooltip(String tooltip) {
        this.tooltip = tooltip;
        return this;
    }

    /** Left click, without a sound. */
    public Box onClick(Runnable action) {
        this.onClick = action == null ? null : (x, y) -> action.run();
        return this;
    }

    /** Left click with the button sound. */
    public Box onPress(Runnable action) {
        return onClick(action == null ? null : () -> {
            UiButton.playClick();
            action.run();
        });
    }

    /** Right click; gets the mouse position for the menu. */
    public Box onMenu(Hits.Action action) {
        this.onMenu = action;
        return this;
    }

    @Override
    public Box grow() {
        super.grow();
        return this;
    }

    @Override
    public Box stretch() {
        super.stretch();
        return this;
    }

    @Override
    public Box onPlaced(Placed placed) {
        super.onPlaced(placed);
        return this;
    }

    private int gaps() {
        return Math.max(0, children.size() - 1) * gap;
    }

    @Override
    public int width(Ui ui) {
        int inner = horizontal ? gaps() : 0;
        for (Node child : children) {
            inner = horizontal ? inner + child.width(ui) : Math.max(inner, child.width(ui));
        }
        return left + inner + right;
    }

    @Override
    public int height(Ui ui, int w) {
        int inner = horizontal ? 0 : gaps();
        if (horizontal) {
            int[] widths = widths(ui, w - left - right);
            for (int i = 0; i < widths.length; i++) inner = Math.max(inner, children.get(i).height(ui, widths[i]));
        } else {
            for (Node child : children) inner += child.height(ui, childWidth(ui, child, w - left - right));
        }
        return Math.max(minHeight, top + inner + bottom);
    }

    private int childWidth(Ui ui, Node child, int inner) {
        return centered ? Math.min(inner, child.width(ui)) : inner;
    }

    /** Widths of a row's children: their own, with the rest (or the shortage) shared by the growing ones. */
    private int[] widths(Ui ui, int inner) {
        int[] sizes = new int[children.size()];
        int rest = inner - gaps();
        for (int i = 0; i < sizes.length; i++) {
            if (children.get(i).grow && !children.get(i).keepWidth) continue;
            sizes[i] = children.get(i).width(ui);
            rest -= sizes[i];
        }
        share(sizes, rest);
        return sizes;
    }

    /** Heights of a column's children; growing ones absorb the difference to {@code inner}. */
    private int[] heights(Ui ui, int innerW, int inner) {
        int[] sizes = new int[children.size()];
        int rest = inner - gaps();
        for (int i = 0; i < sizes.length; i++) {
            sizes[i] = children.get(i).height(ui, childWidth(ui, children.get(i), innerW));
            rest -= sizes[i];
        }
        share(sizes, rest);
        return sizes;
    }

    private void share(int[] sizes, int rest) {
        int growing = 0;
        for (Node child : children) if (child.grow) growing++;
        for (int i = 0; i < sizes.length; i++) {
            if (!children.get(i).grow) continue;
            int part = rest / growing--;
            rest -= part;
            sizes[i] = Math.max(0, sizes[i] + part);
        }
    }

    @Override
    protected void paint(Ui ui, int x, int y, int w, int h) {
        boolean hovered = ui.hovered(x, y, w, h);
        float t = key == null ? 0.0F : ui.ease(key, hovered && !selected);
        int outerSurface = ui.surface;
        int color = selected ? Theme.SURFACE_ACTIVE : background;
        if (t > 0.01F && !selected) {
            color = (background >>> 24) != 0 ? Theme.mix(background, hoverBackground, t) : Theme.mix(outerSurface, hoverBackground, t);
        }
        if ((color >>> 24) != 0) {
            UiRender.roundRect(ui.g, x + inset, y + inset, w - inset * 2, h - inset * 2, radius, color);
            if ((color >>> 24) == 0xFF) ui.surface = color;
        }
        if ((border >>> 24) != 0) {
            UiRender.roundBorder(ui.g, x + inset, y + inset, w - inset * 2, h - inset * 2, radius, border);
        }
        // Before the children, so that buttons inside win over the row they are in.
        if (onClick != null || onMenu != null) ui.hits.add(x, y, w, h, onClick, onMenu);
        if (hovered && tooltip != null) ui.tooltip(tooltip);

        int innerW = w - left - right;
        int innerH = h - top - bottom;
        int cx = x + left;
        int cy = y + top;
        int[] sizes = horizontal ? widths(ui, innerW) : heights(ui, innerW, innerH);
        if (horizontal && centered) cx += Math.max(0, innerW - gaps() - Arrays.stream(sizes).sum()) / 2;
        for (int i = 0; i < sizes.length; i++) {
            Node child = children.get(i);
            if (horizontal) {
                int ch = child.height(ui, sizes[i]);
                child.draw(ui, cx, cy + (innerH - ch) / 2, sizes[i], ch);
                cx += sizes[i] + gap;
            } else {
                int cw = childWidth(ui, child, innerW);
                child.draw(ui, cx + (innerW - cw) / 2, cy, cw, sizes[i]);
                cy += sizes[i] + gap;
            }
        }
        ui.surface = outerSurface;
    }
}
