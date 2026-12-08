package net.craftproxy.mod.client.screenshots;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Non-destructive edits of a screenshot in the pixel coordinates of the original image: brush and
 * highlighter strokes, crops, and {@link Item}s (shapes, censor areas, arrows, text) that stay
 * selectable, movable and resizable until saving. The editor previews them with {@link #render}
 * on a scaled copy of the image; {@link #apply} runs the same code on the full-size image when
 * saving, so the saved file looks like the preview.
 * <p>
 * Edits are applied in list order onto the image itself: a censor area destroys the pixels of the
 * image and of everything drawn before it, so nothing it hides survives in the saved file.
 */
public final class ScreenshotEdits {
    private ScreenshotEdits() {
    }

    /** One entry of the edit list. */
    public sealed interface Op permits Stroke, Crop, Item {
    }

    /** Free-hand line; {@code size} is the brush diameter in image pixels. Not changed once finished. */
    public static final class Stroke implements Op {
        public final int color;
        public final float size;
        /** See-through marker with flat ends instead of a round brush. */
        public final boolean highlighter;
        private float[] points = new float[64];
        private int count;

        public Stroke(int color, float size) {
            this(color, size, false);
        }

        public Stroke(int color, float size, boolean highlighter) {
            this.color = color;
            this.size = size;
            this.highlighter = highlighter;
        }

        public void add(float x, float y) {
            if (count > 0 && x == x(count - 1) && y == y(count - 1)) return;
            if (count * 2 + 2 > points.length) points = Arrays.copyOf(points, points.length * 2);
            points[count * 2] = x;
            points[count * 2 + 1] = y;
            count++;
        }

        public Stroke copy() {
            Stroke c = new Stroke(color, size, highlighter);
            c.points = Arrays.copyOf(points, points.length);
            c.count = count;
            return c;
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

    /** An editable object; the editor changes its fields in place and keeps copies for undo. */
    public abstract static sealed class Item implements Op permits Box, Arrow, Text {
        public abstract Item copy();

        public abstract void move(float dx, float dy);
    }

    /** An item with a center, a size and (for shapes) a rotation in radians around the center. */
    public abstract static sealed class Box extends Item permits ShapeItem, Censor {
        public float cx, cy, w, h, rotation;

        protected void copyBox(Box from) {
            cx = from.cx;
            cy = from.cy;
            w = from.w;
            h = from.h;
            rotation = from.rotation;
        }

        @Override
        public void move(float dx, float dy) {
            cx += dx;
            cy += dy;
        }
    }

    public enum ShapeKind {RECTANGLE, ELLIPSE, TRIANGLE, STAR}

    public static final class ShapeItem extends Box {
        public ShapeKind kind = ShapeKind.RECTANGLE;
        public boolean rounded;
        public boolean fill;
        public int fillColor;
        public int outlineColor;
        /** Outline thickness in image pixels. */
        public float outlineWidth;

        @Override
        public ShapeItem copy() {
            ShapeItem c = new ShapeItem();
            c.copyBox(this);
            c.kind = kind;
            c.rounded = rounded;
            c.fill = fill;
            c.fillColor = fillColor;
            c.outlineColor = outlineColor;
            c.outlineWidth = outlineWidth;
            return c;
        }
    }

    public enum CensorMode {PIXELATE, BLUR, BLACK}

    /** Axis-aligned area whose pixels are pixelated, blurred or blacked out. */
    public static final class Censor extends Box {
        public CensorMode mode = CensorMode.PIXELATE;
        /** Pixel block size (pixelate) or blur radius (blur) in image pixels. */
        public float strength;

        @Override
        public Censor copy() {
            Censor c = new Censor();
            c.copyBox(this);
            c.mode = mode;
            c.strength = strength;
            return c;
        }
    }

    public static final class Arrow extends Item {
        public float x0, y0, x1, y1;
        public int color;
        /** Line thickness in image pixels. */
        public float width;

        @Override
        public Arrow copy() {
            Arrow c = new Arrow();
            c.x0 = x0;
            c.y0 = y0;
            c.x1 = x1;
            c.y1 = y1;
            c.color = color;
            c.width = width;
            return c;
        }

        @Override
        public void move(float dx, float dy) {
            x0 += dx;
            y0 += dy;
            x1 += dx;
            y1 += dy;
        }
    }

    /** One line of text; ({@code x}, {@code y}) is its top-left corner, {@code size} the font size in image pixels. */
    public static final class Text extends Item {
        public float x, y, size;
        public int color;
        public String text = "";

        @Override
        public Text copy() {
            Text c = new Text();
            c.x = x;
            c.y = y;
            c.size = size;
            c.color = color;
            c.text = text;
            return c;
        }

        @Override
        public void move(float dx, float dy) {
            x += dx;
            y += dy;
        }
    }

    /** The crop in effect after {@code ops}, or {@code null} for the whole image. */
    public static Crop currentCrop(List<Op> ops) {
        for (int i = ops.size() - 1; i >= 0; i--) {
            if (ops.get(i) instanceof Crop crop) return crop;
        }
        return null;
    }

    /** Copy of the list whose items are copies too (strokes and crops do not change, they are shared). */
    public static List<Op> snapshot(List<Op> ops) {
        List<Op> copy = new ArrayList<>(ops.size());
        for (Op op : ops) copy.add(op instanceof Item item ? item.copy() : op);
        return copy;
    }

    /** Draws every edit onto a copy of {@code source} and cuts out the final crop. */
    public static BufferedImage apply(BufferedImage source, List<Op> ops) {
        BufferedImage image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        render(image, null, ops, 1.0F);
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

    /**
     * Draws strokes and items (crops are ignored) in list order onto {@code target}, an ARGB image
     * showing the source at {@code scale} pixels per source pixel.
     *
     * @param base the picture under {@code target} when {@code target} is a transparent layer above it
     *             (same size, ARGB), which censor areas read; {@code null} when {@code target} holds
     *             the picture itself
     */
    public static void render(BufferedImage target, BufferedImage base, List<Op> ops, float scale) {
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.scale(scale, scale);
            for (Op op : ops) {
                if (op instanceof Stroke stroke) drawStroke(g, stroke);
                else if (op instanceof ShapeItem shape) drawShape(g, shape);
                else if (op instanceof Arrow arrow) drawArrow(g, arrow);
                else if (op instanceof Text text) drawText(g, text);
                else if (op instanceof Censor censor) censor(target, base, censor, scale);
            }
        } finally {
            g.dispose();
        }
    }

    // =====================================================================================
    // Drawing
    // =====================================================================================

    private static void drawStroke(Graphics2D g, Stroke stroke) {
        if (stroke.count() == 0) return;
        g.setColor(new Color(stroke.color, true));
        int cap = stroke.highlighter ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_ROUND;
        g.setStroke(new BasicStroke(stroke.size, cap, BasicStroke.JOIN_ROUND));
        Path2D.Float path = new Path2D.Float();
        path.moveTo(stroke.x(0), stroke.y(0));
        for (int i = 1; i < stroke.count(); i++) path.lineTo(stroke.x(i), stroke.y(i));
        if (stroke.count() == 1) path.lineTo(stroke.x(0) + 0.01F, stroke.y(0));
        g.draw(path);
    }

    /** Outline of the shape around its center, before rotation. */
    public static Shape localShape(ShapeItem s) {
        float w = s.w, h = s.h;
        switch (s.kind) {
            case ELLIPSE:
                return new Ellipse2D.Float(-w / 2, -h / 2, w, h);
            case TRIANGLE: {
                Path2D.Float path = new Path2D.Float();
                path.moveTo(0, -h / 2);
                path.lineTo(w / 2, h / 2);
                path.lineTo(-w / 2, h / 2);
                path.closePath();
                return path;
            }
            case STAR: {
                Path2D.Float path = new Path2D.Float();
                for (int i = 0; i < 10; i++) {
                    double angle = -Math.PI / 2 + i * Math.PI / 5;
                    float r = i % 2 == 0 ? 1.0F : 0.42F;
                    // Stretched so the five tips touch the box: the side tips sit at cos(18°), the lower ones at sin(54°).
                    float px = (float) Math.cos(angle) * r / 0.951F * w / 2;
                    float py = (((float) Math.sin(angle) * r + 1.0F) / 1.809F - 0.5F) * h;
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                path.closePath();
                return path;
            }
            default:
                if (s.rounded) {
                    float r = Math.min(w, h) * 0.36F;
                    return new RoundRectangle2D.Float(-w / 2, -h / 2, w, h, r, r);
                }
                return new Rectangle2D.Float(-w / 2, -h / 2, w, h);
        }
    }

    private static void drawShape(Graphics2D g, ShapeItem s) {
        if (s.w <= 0 || s.h <= 0) return;
        AffineTransform saved = g.getTransform();
        g.translate(s.cx, s.cy);
        g.rotate(s.rotation);
        Shape shape = localShape(s);
        if (s.fill) {
            g.setColor(new Color(s.fillColor, true));
            g.fill(shape);
        }
        if (s.outlineWidth > 0) {
            g.setColor(new Color(s.outlineColor, true));
            boolean sharp = s.kind == ShapeKind.RECTANGLE && !s.rounded;
            g.setStroke(new BasicStroke(s.outlineWidth, BasicStroke.CAP_ROUND, sharp ? BasicStroke.JOIN_MITER : BasicStroke.JOIN_ROUND));
            g.draw(shape);
        }
        g.setTransform(saved);
    }

    private static void drawArrow(Graphics2D g, Arrow a) {
        float dx = a.x1 - a.x0, dy = a.y1 - a.y0;
        float length = (float) Math.hypot(dx, dy);
        if (length < 0.5F || a.width <= 0) return;
        float ux = dx / length, uy = dy / length;
        float head = Math.min(a.width * 4.0F + 2, length * 0.6F);
        float half = head * 0.55F;
        float baseX = a.x1 - ux * head, baseY = a.y1 - uy * head;
        g.setColor(new Color(a.color, true));
        // The line ends inside the head, so its round cap never sticks out of the tip.
        float lineEndX = a.x1 - ux * head * 0.6F, lineEndY = a.y1 - uy * head * 0.6F;
        g.setStroke(new BasicStroke(a.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Float(a.x0, a.y0, lineEndX, lineEndY));
        Path2D.Float tip = new Path2D.Float();
        tip.moveTo(a.x1, a.y1);
        tip.lineTo(baseX - uy * half, baseY + ux * half);
        tip.lineTo(baseX + uy * half, baseY - ux * half);
        tip.closePath();
        g.fill(tip);
        g.setStroke(new BasicStroke(Math.max(0.5F, a.width * 0.4F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(tip);
    }

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private static Font font(float size) {
        return new Font(Font.SANS_SERIF, Font.BOLD, 12).deriveFont(Math.max(1.0F, size));
    }

    /** Bounds of the text in image pixels, or a small box for empty text. */
    public static Rectangle2D.Float textBounds(Text t) {
        if (t.text.isEmpty()) return new Rectangle2D.Float(t.x, t.y, t.size * 0.5F, t.size * 1.2F);
        TextLayout layout = new TextLayout(t.text, font(t.size), FRC);
        float width = (float) Math.max(layout.getAdvance(), layout.getBounds().getMaxX());
        float pad = t.size * 0.08F;
        return new Rectangle2D.Float(t.x - pad, t.y - pad, width + pad * 2, layout.getAscent() + layout.getDescent() + pad * 2);
    }

    private static void drawText(Graphics2D g, Text t) {
        if (t.text.isEmpty() || t.size <= 0) return;
        TextLayout layout = new TextLayout(t.text, font(t.size), FRC);
        Shape outline = layout.getOutline(AffineTransform.getTranslateInstance(t.x, t.y + layout.getAscent()));
        // A thin contrasting edge keeps the text readable on any background.
        int r = (t.color >> 16) & 0xFF, gr = (t.color >> 8) & 0xFF, b = t.color & 0xFF;
        boolean light = r * 0.299 + gr * 0.587 + b * 0.114 > 140;
        g.setColor(light ? new Color(0, 0, 0, 200) : new Color(255, 255, 255, 200));
        g.setStroke(new BasicStroke(Math.max(1.0F, t.size * 0.12F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(outline);
        g.setColor(new Color(t.color, true));
        g.fill(outline);
    }

    // =====================================================================================
    // Censoring
    // =====================================================================================

    private static void censor(BufferedImage target, BufferedImage base, Censor c, float scale) {
        int x0 = Math.max(0, (int) Math.floor((c.cx - c.w / 2) * scale));
        int y0 = Math.max(0, (int) Math.floor((c.cy - c.h / 2) * scale));
        int x1 = Math.min(target.getWidth(), (int) Math.ceil((c.cx + c.w / 2) * scale));
        int y1 = Math.min(target.getHeight(), (int) Math.ceil((c.cy + c.h / 2) * scale));
        int w = x1 - x0, h = y1 - y0;
        if (w <= 0 || h <= 0) return;
        int[] px = target.getRGB(x0, y0, w, h, null, 0, w);
        if (base != null) {
            int[] under = base.getRGB(x0, y0, w, h, null, 0, w);
            for (int i = 0; i < px.length; i++) px[i] = over(px[i], under[i]);
        }
        switch (c.mode) {
            case BLACK -> Arrays.fill(px, 0xFF000000);
            case PIXELATE -> pixelate(px, w, h, Math.max(2, Math.round(c.strength * scale)));
            case BLUR -> blur(px, w, h, Math.max(1, Math.round(c.strength * scale)));
        }
        target.setRGB(x0, y0, w, h, px, 0, w);
    }

    /** {@code top} drawn over {@code bottom} (non-premultiplied ARGB). */
    private static int over(int top, int bottom) {
        int ta = top >>> 24;
        if (ta == 255) return top;
        if (ta == 0) return bottom;
        int ba = bottom >>> 24;
        float a = ta / 255.0F, b = ba / 255.0F * (1 - a);
        float out = a + b;
        if (out <= 0) return 0;
        int r = Math.round((((top >> 16) & 0xFF) * a + ((bottom >> 16) & 0xFF) * b) / out);
        int g = Math.round((((top >> 8) & 0xFF) * a + ((bottom >> 8) & 0xFF) * b) / out);
        int bl = Math.round(((top & 0xFF) * a + (bottom & 0xFF) * b) / out);
        return Math.round(out * 255) << 24 | r << 16 | g << 8 | bl;
    }

    /** Replaces every block of {@code size}² pixels by its average color. */
    private static void pixelate(int[] px, int w, int h, int size) {
        for (int by = 0; by < h; by += size) {
            int bh = Math.min(size, h - by);
            for (int bx = 0; bx < w; bx += size) {
                int bw = Math.min(size, w - bx);
                long a = 0, r = 0, g = 0, b = 0;
                for (int y = by; y < by + bh; y++) {
                    for (int x = bx; x < bx + bw; x++) {
                        int c = px[y * w + x];
                        a += c >>> 24;
                        r += (c >> 16) & 0xFF;
                        g += (c >> 8) & 0xFF;
                        b += c & 0xFF;
                    }
                }
                int n = bw * bh;
                int avg = (int) (a / n) << 24 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
                for (int y = by; y < by + bh; y++) Arrays.fill(px, y * w + bx, y * w + bx + bw, avg);
            }
        }
    }

    /** Three box blur passes in each direction (close to a gaussian); only pixels inside the area are read. */
    private static void blur(int[] px, int w, int h, int radius) {
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, tmp, w, h, radius, true);
            boxBlur(tmp, px, w, h, radius, false);
        }
    }

    private static void boxBlur(int[] src, int[] dst, int w, int h, int radius, boolean horizontal) {
        int lines = horizontal ? h : w;
        int length = horizontal ? w : h;
        int step = horizontal ? 1 : w;
        int window = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int start = horizontal ? line * w : line;
            long a = 0, r = 0, g = 0, b = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = src[start + clamp(i, length) * step];
                a += c >>> 24;
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
            for (int i = 0; i < length; i++) {
                dst[start + i * step] = (int) (a / window) << 24 | (int) (r / window) << 16 | (int) (g / window) << 8 | (int) (b / window);
                int out = src[start + clamp(i - radius, length) * step];
                int in = src[start + clamp(i + radius + 1, length) * step];
                a += (in >>> 24) - (out >>> 24);
                r += ((in >> 16) & 0xFF) - ((out >> 16) & 0xFF);
                g += ((in >> 8) & 0xFF) - ((out >> 8) & 0xFF);
                b += (in & 0xFF) - (out & 0xFF);
            }
        }
    }

    private static int clamp(int i, int length) {
        return i < 0 ? 0 : i >= length ? length - 1 : i;
    }
}
