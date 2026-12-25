package net.craftproxy.mod.legacy.mc.client.gui.components.toasts;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;

public interface Toast {
    enum Visibility {
        SHOW, HIDE
    }

    Visibility render(GuiGraphics graphics, ToastComponent toasts, long visibleMs);

    int width();

    int height();
}
