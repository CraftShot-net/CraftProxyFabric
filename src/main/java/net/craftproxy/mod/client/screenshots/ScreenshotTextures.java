package net.craftproxy.mod.client.screenshots;

import com.mojang.blaze3d.platform.NativeImage;
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.Textures;
import net.craftproxy.mod.client.images.ImageCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Screenshot textures for one open screenshot manager: files are read, decoded and scaled on a
 * background thread, uploaded on the render thread and all released again by {@link #close()}.
 * <p>
 * Textures use nearest filtering, so each one is scaled on the CPU to about the size it is shown at.
 * Requests that were not drawn for a moment (scrolled past) are skipped before decoding, and the
 * least recently drawn textures are dropped once the cache holds more than its pixel budget.
 * All methods except the worker's internals run on the render thread.
 */
public final class ScreenshotTextures {
    /** Upper bound for one texture's longest side, also for zooming into 8K screenshots. */
    public static final int MAX_SIDE = 4096;
    /** About 128 MB of RGBA. */
    private static final long PIXEL_BUDGET = 32L * 1024 * 1024;
    private static final long KEEP_VISIBLE_MS = 1_500L;
    private static final long SKIP_STALE_MS = 400L;

    private static final AtomicInteger IDS = new AtomicInteger();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "CraftProxy-Screenshots");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });

    public enum Status {LOADING, READY, FAILED}

    public static final class Handle {
        private final String key;
        private volatile Status status = Status.LOADING;
        private volatile long lastUsed;
        private Identifier texture;
        private int width;
        private int height;
        private int sourceWidth;
        private int sourceHeight;

        private Handle(String key) {
            this.key = key;
        }

        public Status status() {
            return status;
        }

        public boolean ready() {
            return status == Status.READY;
        }

        public Identifier texture() {
            return texture;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public int sourceWidth() {
            return sourceWidth;
        }

        public int sourceHeight() {
            return sourceHeight;
        }
    }

    private final Map<String, Handle> cache = new LinkedHashMap<>(64, 0.75F, true);
    private long pixels;
    private volatile boolean closed;

    /** Sizes are rounded up to a few buckets so window resizes do not reload everything. */
    private static int bucket(int maxSide) {
        int step = maxSide <= 512 ? 64 : 256;
        return Math.min(MAX_SIDE, Math.max(64, (maxSide + step - 1) / step * step));
    }

    /** The image scaled to fit {@code maxSide} real pixels; starts loading it if needed. */
    public Handle get(ScreenshotFiles.Shot shot, int maxSide) {
        String key = shot.key() + "#" + bucket(maxSide);
        long now = System.currentTimeMillis();
        Handle handle = cache.get(key);
        if (handle == null) {
            handle = new Handle(key);
            cache.put(key, handle);
            load(handle, shot, bucket(maxSide));
        }
        handle.lastUsed = now;
        evict(now);
        return handle;
    }

    /** A loaded size of the image if one exists (any size), without loading anything. */
    public Handle anyReady(ScreenshotFiles.Shot shot) {
        String prefix = shot.key() + "#";
        Handle best = null;
        for (Handle handle : cache.values()) {
            if (handle.ready() && handle.key.startsWith(prefix) && (best == null || handle.width > best.width)) best = handle;
        }
        return best;
    }

    private void load(Handle handle, ScreenshotFiles.Shot shot, int maxSide) {
        POOL.execute(() -> {
            if (closed || System.currentTimeMillis() - handle.lastUsed > SKIP_STALE_MS) {
                // Scrolled out of view before its turn: forget it, the next draw requests it again.
                Minecraft.getInstance().execute(() -> {
                    if (cache.get(handle.key) == handle) cache.remove(handle.key);
                });
                return;
            }
            NativeImage image = null;
            int width = 0, height = 0, sourceW = 0, sourceH = 0;
            try {
                ImageCodec.Decoded decoded = ImageCodec.decode(Files.readAllBytes(shot.path()), maxSide);
                BufferedImage scaled = decoded.image();
                width = scaled.getWidth();
                height = scaled.getHeight();
                sourceW = decoded.sourceWidth();
                sourceH = decoded.sourceHeight();
                image = Textures.fromArgb(scaled.getRGB(0, 0, width, height, null, 0, width), width, height);
            } catch (Throwable e) {
                System.err.println("[CraftProxy] Could not load screenshot " + shot.name() + ": " + e.getMessage());
            }
            NativeImage result = image;
            int w = width, h = height, sw = sourceW, sh = sourceH;
            Minecraft.getInstance().execute(() -> finish(handle, result, w, h, sw, sh));
        });
    }

    private void finish(Handle handle, NativeImage image, int width, int height, int sourceW, int sourceH) {
        if (image == null) {
            handle.status = Status.FAILED;
            return;
        }
        if (closed || cache.get(handle.key) != handle) {
            image.close();
            return;
        }
        Identifier id = CraftProxy.id("screenshot/" + IDS.incrementAndGet());
        Textures.register(id, image, "craftproxy_screenshot");
        handle.texture = id;
        handle.width = width;
        handle.height = height;
        handle.sourceWidth = sourceW;
        handle.sourceHeight = sourceH;
        handle.status = Status.READY;
        pixels += (long) width * height;
        evict(System.currentTimeMillis());
    }

    private void evict(long now) {
        if (pixels <= PIXEL_BUDGET) return;
        Iterator<Handle> it = cache.values().iterator();
        while (pixels > PIXEL_BUDGET && it.hasNext()) {
            Handle handle = it.next();
            if (now - handle.lastUsed < KEEP_VISIBLE_MS) break;
            it.remove();
            drop(handle);
        }
    }

    private void drop(Handle handle) {
        if (handle.status == Status.READY && handle.texture != null) {
            Textures.release(handle.texture);
            pixels -= (long) handle.width * handle.height;
        }
        handle.status = Status.FAILED;
        handle.texture = null;
    }

    /** Frees every texture of a file, e.g. after it was deleted or overwritten. */
    public void forget(ScreenshotFiles.Shot shot) {
        String prefix = shot.key() + "#";
        Iterator<Handle> it = cache.values().iterator();
        while (it.hasNext()) {
            Handle handle = it.next();
            if (handle.key.startsWith(prefix)) {
                it.remove();
                drop(handle);
            }
        }
    }

    /** Frees everything; textures that are still loading are discarded when they arrive. */
    public void close() {
        closed = true;
        for (Handle handle : cache.values()) drop(handle);
        cache.clear();
        pixels = 0;
    }
}
