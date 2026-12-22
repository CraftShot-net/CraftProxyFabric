package net.craftproxy.mod.client.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * White, anti-aliased shapes as ARGB pixels. They are drawn once per size and tinted when used,
 * so edges stay smooth at every GUI scale. No Minecraft classes, so it also runs outside the game.
 */
final class Masks {
    /** Icon paths are written on a 16 x 16 grid. */
    private static final float ICON_GRID = 16.0F;
    private static final float ICON_STROKE = 1.5F;

    private Masks() {
    }

    /** Filled circle, {@code 2 * radius} pixels wide. */
    static int[] circle(int radius) {
        int size = radius * 2;
        return paint(size, g -> g.fill(new Ellipse2D.Float(0, 0, size, size)));
    }

    /** Everything outside that circle: painted over the corners of an image to round it. */
    static int[] outside(int radius) {
        int size = radius * 2;
        return paint(size, g -> {
            Area area = new Area(new Rectangle2D.Float(0, 0, size, size));
            area.subtract(new Area(new Ellipse2D.Float(0, 0, size, size)));
            g.fill(area);
        });
    }

    /** Circle outline of {@code thickness} pixels, inside the same bounds as {@link #circle}. */
    static int[] ring(int radius, int thickness) {
        int size = radius * 2;
        return paint(size, g -> {
            g.setStroke(new BasicStroke(thickness));
            g.draw(new Ellipse2D.Float(thickness / 2.0F, thickness / 2.0F, size - thickness, size - thickness));
        });
    }

    /**
     * Icon from absolute path commands: {@code M L H V C Q Z} as in SVG, {@code O cx cy r} for a circle and
     * {@code R x y w h r} for a rounded rectangle. Paths after {@code *} are filled, the others are outlined.
     */
    static int[] icon(String path, int size) {
        return paint(size, g -> {
            g.scale(size / ICON_GRID, size / ICON_GRID);
            g.setStroke(new BasicStroke(ICON_STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int split = path.indexOf('*');
            String outlined = split < 0 ? path : path.substring(0, split);
            if (!outlined.isBlank()) g.draw(parse(outlined));
            if (split >= 0) g.fill(parse(path.substring(split + 1)));
        });
    }

    private static Path2D parse(String path) {
        Path2D.Float out = new Path2D.Float(Path2D.WIND_EVEN_ODD);
        String[] t = path.trim().split("\\s+");
        int i = 0;
        float x = 0, y = 0;
        while (i < t.length) {
            switch (t[i++]) {
                case "M" -> out.moveTo(x = f(t[i++]), y = f(t[i++]));
                case "L" -> out.lineTo(x = f(t[i++]), y = f(t[i++]));
                case "H" -> out.lineTo(x = f(t[i++]), y);
                case "V" -> out.lineTo(x, y = f(t[i++]));
                case "Q" -> out.quadTo(f(t[i++]), f(t[i++]), x = f(t[i++]), y = f(t[i++]));
                case "C" -> out.curveTo(f(t[i++]), f(t[i++]), f(t[i++]), f(t[i++]), x = f(t[i++]), y = f(t[i++]));
                case "Z" -> out.closePath();
                case "O" -> {
                    float cx = f(t[i++]), cy = f(t[i++]), r = f(t[i++]);
                    out.append(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2), false);
                }
                case "R" -> {
                    float rx = f(t[i++]), ry = f(t[i++]), w = f(t[i++]), h = f(t[i++]), r = f(t[i++]);
                    out.append(new RoundRectangle2D.Float(rx, ry, w, h, r * 2, r * 2), false);
                }
                default -> throw new IllegalArgumentException("Unknown command " + t[i - 1] + " in icon path: " + path);
            }
        }
        return out;
    }

    private static float f(String number) {
        return Float.parseFloat(number);
    }

    private interface Painter {
        void paint(Graphics2D g);
    }

    private static int[] paint(int size, Painter painter) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(Color.WHITE);
            painter.paint(g);
        } finally {
            g.dispose();
        }
        return image.getRGB(0, 0, size, size, null, 0, size);
    }
}
