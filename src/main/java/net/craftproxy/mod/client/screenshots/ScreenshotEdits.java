package net.craftproxy.mod.client.screenshots;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;

/**
 * Non-destructive edits of a screenshot: brush strokes and crops in the pixel coordinates of the
 * original image. The editor shows them live; {@link #apply} bakes them into the full-size image
 * when saving.
 */
public final class ScreenshotEdits {
    private ScreenshotEdits() {
    }

    /** One step that undo removes again. */
    public sealed interface Op permits Stroke, Crop {
    }

    /** Free-hand line; {@code size} is the brush diameter in image pixels. */
    public static final class Stroke implements Op {
        public final int color;
        public final float size;
        private float[] points = new float[64];
        private int count;

        public Stroke(int color, float size) {
            this.color = color;
            this.size = size;
        }

        public void add(float x, float y) {
            if (count > 0 && x == x(count - 1) && y == y(count - 1)) return;
            if (count * 2 + 2 > points.length) points = Arrays.copyOf(points, points.length * 2);
            points[count * 2] = x;
            points[count * 2 + 1] = y;
            count++;
        }

        public int count() {
            return count;
        }

        public float x(int i) {
            return points[i * 2];
        }

        public float y(int i) {
            return points[i * 2 + 1];
        }
    }

    /** Visible part of the image; every later crop lies inside the previous one. */
    public record Crop(int x, int y, int w, int h) implements Op {
    }

    /** The crop in effect after {@code ops}, or {@code null} for the whole image. */
    public static Crop currentCrop(List<Op> ops) {
        for (int i = ops.size() - 1; i >= 0; i--) {
            if (ops.get(i) instanceof Crop crop) return crop;
        }
        return null;
    }

    /** Draws every stroke onto a copy of {@code source} and cuts out the final crop. */
    public static BufferedImage apply(BufferedImage source, List<Op> ops) {
        BufferedImage image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            for (Op op : ops) {
                if (!(op instanceof Stroke stroke) || stroke.count() == 0) continue;
                g.setColor(new Color(stroke.color, true));
                g.setStroke(new BasicStroke(stroke.size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D.Float path = new Path2D.Float();
                path.moveTo(stroke.x(0), stroke.y(0));
                for (int i = 1; i < stroke.count(); i++) path.lineTo(stroke.x(i), stroke.y(i));
                if (stroke.count() == 1) path.lineTo(stroke.x(0) + 0.01F, stroke.y(0));
                g.draw(path);
            }
        } finally {
            g.dispose();
        }
        Crop crop = currentCrop(ops);
        if (crop == null) return image;
        int x = Math.max(0, Math.min(crop.x(), image.getWidth() - 1));
        int y = Math.max(0, Math.min(crop.y(), image.getHeight() - 1));
        int w = Math.max(1, Math.min(crop.w(), image.getWidth() - x));
        int h = Math.max(1, Math.min(crop.h(), image.getHeight() - y));
        BufferedImage cropped = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D cg = cropped.createGraphics();
        try {
            cg.drawImage(image, -x, -y, null);
        } finally {
            cg.dispose();
        }
        return cropped;
    }
}
