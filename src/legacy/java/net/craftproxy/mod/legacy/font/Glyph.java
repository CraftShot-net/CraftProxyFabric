package net.craftproxy.mod.legacy.font;

/** A drawable letter. Letters stand on a baseline 7 GUI units below the top of their line. */
public interface Glyph {
    /** Distance to the next letter in GUI units. */
    float advance();

    void draw(float x, float y, int color, boolean italic);
}
