package net.craftproxy.mod.legacy.mc.client.gui.components;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.network.chat.Component;

public class Button extends AbstractWidget {
    /** Nothing reads buttons aloud on this version. */
    protected static final Object DEFAULT_NARRATION = null;

    @FunctionalInterface
    public interface OnPress {
        void onPress(Button button);
    }

    private final OnPress onPress;

    public Button(int x, int y, int width, int height, Component message, OnPress onPress, Object narration) {
        super(x, y, width, height, message);
        this.onPress = onPress;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    public void press() {
        onPress.onPress(this);
    }
}
