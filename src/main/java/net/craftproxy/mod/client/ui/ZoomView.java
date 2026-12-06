package net.craftproxy.mod.client.ui;

/**
 * Zoom and pan of an image inside an area. The image is fitted to the area at zoom 1; zooming
 * keeps the image point under the mouse in place, panning stops at the image edges.
 * Image coordinates are pixels of the shown region, screen coordinates are GUI pixels.
 */
public class ZoomView {
    private int areaX, areaY, areaW, areaH;
    private float imageW = 1, imageH = 1;
    private float fitScale = 1;
    private float maxZoom = 1;
    private float zoom = 1;
    /** Image point shown at the center of the area. */
    private float centerX, centerY;
    private boolean initialized;

    /**
     * Updates the area and image size; call every frame before drawing.
     *
     * @param maxFitScale  largest GUI-pixels-per-image-pixel when fitted (keeps tiny images small)
     * @param maxScale     largest GUI-pixels-per-image-pixel when zoomed in
     */
    public void layout(int x, int y, int w, int h, float imageW, float imageH, float maxFitScale, float maxScale) {
        boolean imageChanged = !initialized || imageW != this.imageW || imageH != this.imageH;
        this.areaX = x;
        this.areaY = y;
        this.areaW = Math.max(1, w);
        this.areaH = Math.max(1, h);
        this.imageW = Math.max(1, imageW);
        this.imageH = Math.max(1, imageH);
        this.fitScale = Math.min(Math.min(areaW / this.imageW, areaH / this.imageH), maxFitScale);
        this.maxZoom = Math.max(1, maxScale / fitScale);
        if (imageChanged) {
            initialized = true;
            reset();
        }
        clamp();
    }

    public void reset() {
        zoom = 1;
        centerX = imageW / 2;
        centerY = imageH / 2;
    }

    public boolean isZoomed() {
        return zoom > 1.001F;
    }

    public float zoom() {
        return zoom;
    }

    /** GUI pixels per image pixel. */
    public float scale() {
        return fitScale * zoom;
    }

    public float left() {
        return areaX + areaW / 2.0F - centerX * scale();
    }

    public float top() {
        return areaY + areaH / 2.0F - centerY * scale();
    }

    public float width() {
        return imageW * scale();
    }

    public float height() {
        return imageH * scale();
    }

    public float toImageX(double screenX) {
        return (float) ((screenX - left()) / scale());
    }

    public float toImageY(double screenY) {
        return (float) ((screenY - top()) / scale());
    }

    public float toScreenX(float imageX) {
        return left() + imageX * scale();
    }

    public float toScreenY(float imageY) {
        return top() + imageY * scale();
    }

    public boolean areaContains(double mx, double my) {
        return UiRender.inside(mx, my, areaX, areaY, areaW, areaH);
    }

    public boolean imageContains(double mx, double my) {
        float x = toImageX(mx), y = toImageY(my);
        return areaContains(mx, my) && x >= 0 && y >= 0 && x < imageW && y < imageH;
    }

    /** Multiplies the zoom by {@code factor}, keeping the image point under ({@code mx}, {@code my}). */
    public void zoomAt(double mx, double my, float factor) {
        float ix = toImageX(mx);
        float iy = toImageY(my);
        zoom = Math.max(1, Math.min(maxZoom, zoom * factor));
        float s = scale();
        centerX = ix - (float) (mx - (areaX + areaW / 2.0F)) / s;
        centerY = iy - (float) (my - (areaY + areaH / 2.0F)) / s;
        clamp();
    }

    /** Moves the image by a mouse movement in GUI pixels. */
    public void pan(double dx, double dy) {
        centerX -= (float) dx / scale();
        centerY -= (float) dy / scale();
        clamp();
    }

    private void clamp() {
        float s = scale();
        float halfW = areaW / 2.0F / s;
        float halfH = areaH / 2.0F / s;
        centerX = imageW <= halfW * 2 ? imageW / 2 : Math.max(halfW, Math.min(imageW - halfW, centerX));
        centerY = imageH <= halfH * 2 ? imageH / 2 : Math.max(halfH, Math.min(imageH - halfH, centerY));
    }
}
