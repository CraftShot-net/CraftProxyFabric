package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.ScrollArea;

/**
 * One page of in-game CraftShot (a feed, a post, a profile, a list). Views are immediate mode like the rest of
 * the UI: {@link #draw} lays out, draws and registers click targets in {@link CraftShotScreen#hits} every frame.
 */
abstract class CraftShotView {
    final CraftShotScreen s;
    final ScrollArea scroll = new ScrollArea();

    CraftShotView(CraftShotScreen s) {
        this.s = s;
    }

    /** Shown in the bar above the view. */
    abstract String title();

    /** The rail entry this view belongs to, for the highlight. */
    CraftShotScreen.Rail rail() {
        return null;
    }

    /** Became the visible view (again). */
    void shown() {
    }

    /** Reloads its data (refresh button, clicking the active rail entry). */
    void refresh() {
    }

    abstract void draw(Gfx g, int x, int y, int w, int h, int mx, int my);

    boolean key(int key) {
        return false;
    }

    boolean scrolled(double mx, double my, double amount) {
        return scroll.scroll(mx, my, amount);
    }

    /** Clicks before the click targets: e.g. grabbing the scrollbar. */
    boolean clicked(double mx, double my, int button) {
        return button == 0 && scroll.mouseClicked(mx, my);
    }

    boolean dragged(double my) {
        return scroll.mouseDragged(my);
    }

    void released() {
        scroll.mouseReleased();
    }
}
