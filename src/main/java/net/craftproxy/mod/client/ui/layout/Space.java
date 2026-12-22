package net.craftproxy.mod.client.ui.layout;

/** The only distances and corner radii the CraftProxy screens use, in GUI units. */
public final class Space {
    private Space() {
    }

    /** Between lines that belong together, e.g. a name and the status below it. */
    public static final int XS = 2;
    /** Between small neighbors, e.g. two buttons. */
    public static final int S = 4;
    /** Between an icon and its text, and inside of small elements. */
    public static final int M = 8;
    /** Inside of cards and between blocks. */
    public static final int L = 12;
    /** Between groups. */
    public static final int XL = 16;

    /** Checkboxes, tags and other tiny things. */
    public static final int RADIUS_S = 2;
    /** Buttons, fields, list rows. */
    public static final int RADIUS_M = 4;
    /** Cards. */
    public static final int RADIUS_L = 6;
    /** Windows. */
    public static final int RADIUS_XL = 8;
}
