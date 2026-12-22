package net.craftproxy.mod.client.ui;

import net.craftproxy.mod.client.compat.Gfx;

/**
 * Line icons, written as paths on a 16 x 16 grid (see {@link Masks#icon}) and drawn smooth at every GUI scale,
 * so they can be tinted freely and need no texture files.
 */
public enum Icon {
    SEARCH(7, 7, "O 7 7 4.5 M 10.4 10.4 L 14 14"),
    PLUS(5, 5, "M 8 3 V 13 M 3 8 H 13"),
    CLOSE(5, 5, "M 4 4 L 12 12 M 12 4 L 4 12"),
    CHECK(7, 5, "M 3 8.5 L 6.5 12 L 13 4.5"),
    SEND(7, 7, "M 14 2 L 2 6.5 L 7 9 L 9.5 14 Z M 14 2 L 7 9"),
    PLAY(5, 5, "* M 5 3 L 13 8 L 5 13 Z"),
    PAUSE(5, 5, "* R 4 3 3 10 1 R 9 3 3 10 1"),
    PHONE(7, 7, "M 3.5 2.5 H 5.7 L 7 5.7 L 5.5 7 Q 6.8 9.4 9 10.5 L 10.3 9 L 13.5 10.3 V 12.5 Q 13.5 13.5 12.5 13.5 Q 7.5 13.2 5 10.6 Q 2.7 8 2.5 "
            + "3.5 Q 2.5 2.5 3.5 2.5 Z"),
    HEADPHONES(7, 6, "M 2.5 11 V 8 C 2.5 1 13.5 1 13.5 8 V 11 R 2.5 9 2.5 4.5 1 R 11 9 2.5 4.5 1"),
    /** Drawn over another icon: "off" (muted, deafened). */
    SLASH(8, 8, "M 2 2 L 14 14"),
    MIC(7, 8, "R 6 1.8 4 7.7 2 M 3.5 7.5 C 3.5 13.5 12.5 13.5 12.5 7.5 M 8 12 V 14.2"),
    USER_ADD(9, 7, "O 6 5 2.6 M 1.5 13.5 C 1.5 8.5 10.5 8.5 10.5 13.5 M 12.7 5 V 10 M 10.2 7.5 H 15.2"),
    USER_REMOVE(9, 7, "O 6 5 2.6 M 1.5 13.5 C 1.5 8.5 10.5 8.5 10.5 13.5 M 10.7 7.5 H 15"),
    USER(6, 7, "O 8 5 2.8 M 2.8 13.8 C 2.8 8.4 13.2 8.4 13.2 13.8"),
    GROUP(9, 7, "O 6 5.3 2.5 M 1.5 13.3 C 1.5 8.5 10.5 8.5 10.5 13.3 M 10.3 2.9 C 13.4 3.1 13.4 7.5 10.3 7.7 M 12.2 9.9 Q 14.5 10.7 14.5 13.3"),
    WORLD(7, 7, "O 8 8 6 M 2 8 H 14 M 8 2 C 4.8 5.5 4.8 10.5 8 14 C 11.2 10.5 11.2 5.5 8 2"),
    CHAT(7, 7, "M 4 2.5 H 12 Q 14 2.5 14 4.5 V 9 Q 14 11 12 11 H 7 L 3.7 13.8 V 11 Q 2 10.8 2 9 V 4.5 Q 2 2.5 4 2.5 Z"),
    MORE(1, 5, "* O 8 3 1.3 O 8 8 1.3 O 8 13 1.3"),
    COPY(7, 6, "R 5.5 5.5 8 8 1.5 M 3.5 10.5 Q 2.5 10.5 2.5 9.5 V 3.5 Q 2.5 2.5 3.5 2.5 H 9.5 Q 10.5 2.5 10.5 3.5"),
    HANGER(9, 9, "M 6.2 4.7 C 6.2 1.7 9.8 1.7 9.8 4.5 Q 9.8 5.7 8 6.5 V 7.5 L 14 11.5 Q 14.5 13 13.5 13 H 2.5 Q 1.5 13 2 11.5 L 8 7.5"),
    CAPE(7, 7, "M 4.5 2.5 H 11.5 L 13.5 13 Q 10.7 11.7 8 13.3 Q 5.3 11.7 2.5 13 Z"),
    HAT(7, 4, "M 1.5 12 H 14.5 M 4 12 V 6 Q 4 4 6 4 H 10 Q 12 4 12 6 V 12 M 4 9.3 H 12"),
    GRID(5, 5, "R 2.5 2.5 4.3 4.3 1 R 9.2 2.5 4.3 4.3 1 R 2.5 9.2 4.3 4.3 1 R 9.2 9.2 4.3 4.3 1"),
    CHEVRON_DOWN(5, 3, "M 4 6 L 8 10 L 12 6"),
    CHEVRON_UP(5, 3, "M 4 10 L 8 6 L 12 10"),
    CHEVRON_LEFT(3, 5, "M 10 4 L 6 8 L 10 12"),
    CHEVRON_RIGHT(3, 5, "M 6 4 L 10 8 L 6 12"),
    INFO(1, 5, "O 8 8 6 M 8 7.5 V 11 * O 8 5 0.9"),
    IMAGE(9, 6, "R 2 2.5 12 11 1.5 M 2.5 11.5 L 6 8 L 11 13 M 9 11 L 11 9 L 13.7 11.5 * O 10.7 5.8 1.1"),
    SPARKLE(7, 7, "M 8 2 Q 8.7 7.3 14 8 Q 8.7 8.7 8 14 Q 7.3 8.7 2 8 Q 7.3 7.3 8 2 Z"),
    GEAR(7, 7, "M 12.61 7.1 L 14.34 7.11 L 14.34 8.89 L 12.61 8.9 L 11.9 10.63 L 13.11 11.85 L 11.85 13.11 L 10.63 11.9 L 8.9 12.61 L 8.89 14.34 "
            + "L 7.11 14.34 L 7.1 12.61 L 5.37 11.9 L 4.15 13.11 L 2.89 11.85 L 4.1 10.63 L 3.39 8.9 L 1.66 8.89 L 1.66 7.11 L 3.39 7.1 L 4.1 5.37 L 2.89 4.15 L 4.15 2.89 L 5.37 4.1 L 7.1 3.39 L 7.11 1.66 L 8.89 1.66 L 8.9 3.39 L 10.63 4.1 L 11.85 2.89 L 13.11 4.15 L 11.9 5.37 Z O 8 8 2"),
    LOCK(7, 7, "R 3 7 10 7 1.5 M 5.2 7 V 5 C 5.2 1.3 10.8 1.3 10.8 5 V 7"),
    PENCIL(7, 7, "M 2.5 13.5 L 3.2 10.3 L 11 2.5 L 13.5 5 L 5.7 12.8 Z M 9.3 4.2 L 11.8 6.7"),
    TRASH(7, 7, "M 2.5 4.2 H 13.5 M 6 4 V 2.3 H 10 V 4 M 4 4.5 L 4.6 13.7 H 11.4 L 12 4.5 M 6.7 7 V 11 M 9.3 7 V 11"),
    BELL(7, 7, "M 2.8 11.5 Q 4.3 10 4.3 6.5 C 4.3 1.3 11.7 1.3 11.7 6.5 Q 11.7 10 13.2 11.5 Z M 6.7 13.8 H 9.3"),
    CAMERA(9, 7, "M 3.5 4.5 H 5 L 6 2.8 H 10 L 11 4.5 H 12.5 Q 14 4.5 14 6 V 11.5 Q 14 13 12.5 13 H 3.5 Q 2 13 2 11.5 V 6 Q 2 4.5 3.5 4.5 Z O 8 8.6 2.4"),
    FOLDER(8, 6, "M 2 4.5 Q 2 3 3.5 3 H 6 L 7.5 5 H 12.5 Q 14 5 14 6.5 V 11.5 Q 14 13 12.5 13 H 3.5 Q 2 13 2 11.5 Z"),
    UPLOAD(7, 7, "M 8 10 V 2.5 M 4.8 5.5 L 8 2.5 L 11.2 5.5 M 2.5 10.5 V 13.5 H 13.5 V 10.5"),
    UNDO(7, 7, "M 5.5 3 L 2.5 6 L 5.5 9 M 2.5 6 H 9.5 C 14.5 6 14.5 13 9.5 13 H 6"),
    CROP(8, 8, "M 4.5 1.5 V 11.5 H 14.5 M 1.5 4.5 H 11.5 V 14.5"),
    CURSOR(6, 8, "M 3 2.5 L 13.3 7 L 8.8 8.8 L 7 13.3 Z"),
    HIGHLIGHTER(6, 7, "M 5 8.5 L 10.5 2.5 L 13.5 5.5 L 7.5 11 Z M 5 8.5 L 4 11.5 L 7.5 11 M 2.5 14 H 13.5"),
    ARROW(7, 7, "M 3 13 L 13 3 M 6.5 3 H 13 V 9.5"),
    TEXT(7, 7, "M 3 4.5 V 2.8 H 13 V 4.5 M 8 2.8 V 13.2 M 6 13.2 H 10"),
    RECTANGLE(7, 6, "R 2.5 3.5 11 9 0"),
    ROUNDED(7, 6, "R 2.5 3.5 11 9 3"),
    ELLIPSE(7, 7, "O 8 8 5.7"),
    TRIANGLE(7, 7, "M 8 2.8 L 14 13 H 2 Z"),
    STAR(7, 7, "* M 8 1.8 L 9.65 6.03 L 14.18 6.29 L 10.66 9.17 L 11.82 13.56 L 8 11.1 L 4.18 13.56 L 5.34 9.17 L 1.82 6.29 L 6.35 6.03 Z"),
    PIXELATE(7, 6, "* R 2 2 4 4 0 R 10 2 4 4 0 R 6 6 4 4 0 R 2 10 4 4 0 R 10 10 4 4 0"),
    BLUR(7, 7, "M 8 2 Q 12.8 7 12.8 9.7 C 12.8 15.3 3.2 15.3 3.2 9.7 Q 3.2 7 8 2 Z M 5.8 10 Q 6 11.8 7.8 12"),
    SQUARE_FILLED(6, 6, "* R 2.5 2.5 11 11 1.5"),
    SAVE(7, 7, "M 2.5 3.5 Q 2.5 2.5 3.5 2.5 H 10.8 L 13.5 5.2 V 12.5 Q 13.5 13.5 12.5 13.5 H 3.5 Q 2.5 13.5 2.5 12.5 Z M 5 2.5 V 5.8 H 10 V 2.5 M "
            + "4.8 13.5 V 9 H 11.2 V 13.5"),
    SMILE(7, 7, "O 8 8 6 M 5.3 9.5 Q 8 12.3 10.7 9.5 * O 5.9 6.3 0.9 O 10.1 6.3 0.9"),
    FLAG(6, 7, "M 3.5 14 V 2.5 H 12.5 L 10.5 5.7 L 12.5 9 H 3.5"),
    RESET(7, 7, "M 13.3 8 C 13.3 15 2.7 15 2.7 8 C 2.7 2 9.7 1 12.3 5 M 12.8 1.8 V 5.3 H 9.3"),
    HEART(7, 6, "M 8 13.5 C 1 9 1.5 3 5 3 Q 7 3 8 5 Q 9 3 11 3 C 14.5 3 15 9 8 13.5 Z"),
    HEART_FILLED(7, 6, "* M 8 13.5 C 1 9 1.5 3 5 3 Q 7 3 8 5 Q 9 3 11 3 C 14.5 3 15 9 8 13.5 Z"),
    REPOST(7, 7, "M 11 1.5 L 13.5 4 L 11 6.5 M 13.5 4 H 4.5 Q 2.5 4 2.5 6 V 7.5 M 5 14.5 L 2.5 12 L 5 9.5 M 2.5 12 H 11.5 Q 13.5 12 13.5 10 V 8.5"),
    BOOKMARK(5, 7, "M 4 3.5 Q 4 2.5 5 2.5 H 11 Q 12 2.5 12 3.5 V 13.5 L 8 10.5 L 4 13.5 Z"),
    BOOKMARK_FILLED(5, 7, "* M 4 3.5 Q 4 2.5 5 2.5 H 11 Q 12 2.5 12 3.5 V 13.5 L 8 10.5 L 4 13.5 Z"),
    HOME(7, 7, "M 2 7.5 L 8 2.5 L 14 7.5 M 3.7 6.5 V 13.5 H 12.3 V 6.5 M 6.5 13.5 V 9.5 H 9.5 V 13.5"),
    COMPASS(7, 7, "O 8 8 6 M 10.7 5.3 L 9.2 9.2 L 5.3 10.7 L 6.8 6.8 Z"),
    SERVER(7, 7, "R 2.5 2.5 11 4.5 1 R 2.5 9 11 4.5 1 * O 5 4.75 0.8 O 5 11.25 0.8"),
    REPLY(7, 6, "M 6.5 3.5 L 2.5 7.5 L 6.5 11.5 M 2.5 7.5 H 9 Q 13.5 7.5 13.5 12.5");

    /** Side length of the drawn icon in GUI units at scale 1. */
    private static final int SIZE = 9;

    private final String path;
    /** Space the icon takes up in a layout; the drawing is centered on it and may reach a little over the edge. */
    public final int width;
    public final int height;

    Icon(int width, int height, String path) {
        this.width = width;
        this.height = height;
        this.path = path;
    }

    /** Draws the icon with the top-left corner of its layout box at ({@code x}, {@code y}), {@code scale} times as large. */
    public void draw(Gfx gfx, int x, int y, int scale, int color) {
        if ((color >>> 24) == 0) return;
        int s = Gfx.pixelScale();
        int size = SIZE * scale * s;
        int px = x * s + (width * scale * s - size) / 2;
        int py = y * s + (height * scale * s - size) / 2;
        gfx.pushPixels(s);
        gfx.blitTinted(Shapes.icon(name().toLowerCase(java.util.Locale.ROOT), path, size), px, py, 0, 0, size, size, size, UiRender.a(color));
        gfx.popPixels();
    }

    /** Draws the icon centered on ({@code cx}, {@code cy}). */
    public void drawCentered(Gfx gfx, int cx, int cy, int scale, int color) {
        draw(gfx, cx - (width * scale) / 2, cy - (height * scale) / 2, scale, color);
    }
}
