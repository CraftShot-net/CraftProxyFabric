package net.craftproxy.mod.client.ui.layout;

/**
 * A piece of UI that knows its own size. Screens describe what they show as a tree of nodes each frame
 * ({@link Nodes} creates them); rows and columns work out all positions.
 */
public abstract class Node {
    /** Told where a node ends up, even when it is scrolled out of view. */
    public interface Placed {
        void at(int y, int h);
    }

    boolean grow, keepWidth;
    private Placed placed;

    /** Width the node takes when nothing limits it. */
    public abstract int width(Ui ui);

    /** Height at the given width. */
    public abstract int height(Ui ui, int w);

    protected abstract void paint(Ui ui, int x, int y, int w, int h);

    public final void draw(Ui ui, int x, int y, int w, int h) {
        if (placed != null) placed.at(y, h);
        if (ui.visible(y, h)) paint(ui, x, y, w, h);
    }

    /** Takes the space its siblings leave free, and gives way when there is too little. */
    public Node grow() {
        this.grow = true;
        return this;
    }

    /** Like {@link #grow()}, but on top of its own width: siblings with more content stay wider. */
    public Node stretch() {
        this.keepWidth = true;
        return grow();
    }

    public Node onPlaced(Placed placed) {
        this.placed = placed;
        return this;
    }
}
