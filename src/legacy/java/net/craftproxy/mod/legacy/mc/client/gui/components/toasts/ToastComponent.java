package net.craftproxy.mod.legacy.mc.client.gui.components.toasts;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;

import java.util.ArrayDeque;
import java.util.Deque;

/** Toasts in the top right corner; this Minecraft version has none of its own. */
public final class ToastComponent {
    private static final int SLOTS = 5;
    private static final long SLIDE_MS = 600;

    private static final class Slot {
        final Toast toast;
        final long shownAt;
        long hiddenAt = -1;

        Slot(Toast toast, long now) {
            this.toast = toast;
            this.shownAt = now;
        }
    }

    private final Deque<Toast> queue = new ArrayDeque<>();
    private final Slot[] slots = new Slot[SLOTS];

    public synchronized void addToast(Toast toast) {
        queue.add(toast);
    }

    public synchronized void render(GuiGraphics graphics, int screenWidth) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i] == null && !queue.isEmpty()) slots[i] = new Slot(queue.poll(), now);
            Slot slot = slots[i];
            if (slot == null) continue;
            boolean hiding = slot.hiddenAt >= 0;
            float t = Math.min(1, (now - (hiding ? slot.hiddenAt : slot.shownAt)) / (float) SLIDE_MS);
            if (hiding && t >= 1) {
                slots[i] = null;
                continue;
            }
            float visible = hiding ? 1 - t * t : 1 - (1 - t) * (1 - t);
            graphics.pose().pushPose();
            graphics.pose().translate(screenWidth - slot.toast.width() * visible, i * slot.toast.height(), 0);
            Toast.Visibility wanted = slot.toast.render(graphics, this, Math.max(0, now - slot.shownAt - SLIDE_MS));
            graphics.pose().popPose();
            if (wanted == Toast.Visibility.HIDE && !hiding) slot.hiddenAt = now;
        }
    }
}
