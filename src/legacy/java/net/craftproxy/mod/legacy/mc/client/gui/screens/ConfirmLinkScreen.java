package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.craftproxy.mod.legacy.mc.Util;
import net.craftproxy.mod.legacy.mc.client.gui.components.Button;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiConfirmOpenLink;
import net.minecraft.client.gui.GuiScreen;

import java.net.URI;

public final class ConfirmLinkScreen {
    private ConfirmLinkScreen() {
    }

    public static void confirmLinkNow(String url, Screen parent, boolean trusted) {
        GuiScreen back = parent instanceof VanillaScreen vanilla ? vanilla.wrapped() : parent;
        Minecraft.getMinecraft().displayGuiScreen(new GuiConfirmOpenLink((confirmed, id) -> {
            if (confirmed) Util.getPlatform().openUri(URI.create(url));
            Minecraft.getMinecraft().displayGuiScreen(back);
        }, url, 0, trusted));
    }

    public static Button.OnPress confirmLink(String url, Screen parent, boolean trusted) {
        return button -> confirmLinkNow(url, parent, trusted);
    }
}
