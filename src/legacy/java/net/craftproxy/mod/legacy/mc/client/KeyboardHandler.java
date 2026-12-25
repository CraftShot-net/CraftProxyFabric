package net.craftproxy.mod.legacy.mc.client;

import net.minecraft.client.gui.GuiScreen;

public final class KeyboardHandler {
    public String getClipboard() {
        return GuiScreen.getClipboardString();
    }

    public void setClipboard(String text) {
        GuiScreen.setClipboardString(text);
    }
}
