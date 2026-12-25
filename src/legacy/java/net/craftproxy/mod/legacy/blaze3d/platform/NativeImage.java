package net.craftproxy.mod.legacy.blaze3d.platform;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/** Image on the Java heap; there is nothing to free on this version. */
public final class NativeImage implements AutoCloseable {
    private final BufferedImage image;

    private NativeImage(BufferedImage image) {
        this.image = image;
    }

    public NativeImage(int width, int height, boolean clear) {
        this(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
    }

    public static NativeImage read(InputStream in) throws IOException {
        BufferedImage image = ImageIO.read(in);
        if (image == null) throw new IOException("Unsupported image format");
        return new NativeImage(image);
    }

    /** Despite its name the color is ABGR, as in the newer versions. */
    public void setPixelRGBA(int x, int y, int abgr) {
        image.setRGB(x, y, swap(abgr));
    }

    public int getPixelRGBA(int x, int y) {
        return swap(image.getRGB(x, y));
    }

    private static int swap(int color) {
        return color & 0xFF00FF00 | color >> 16 & 0xFF | (color & 0xFF) << 16;
    }

    public int getWidth() {
        return image.getWidth();
    }

    public int getHeight() {
        return image.getHeight();
    }

    public BufferedImage image() {
        return image;
    }

    @Override
    public void close() {
    }
}
