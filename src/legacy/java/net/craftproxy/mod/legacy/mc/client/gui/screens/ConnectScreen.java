package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.craftproxy.mod.legacy.mc.client.Minecraft;
import net.craftproxy.mod.legacy.mc.client.multiplayer.ServerData;
import net.craftproxy.mod.legacy.mc.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.GuiConnecting;

public final class ConnectScreen {
    private ConnectScreen() {
    }

    public static void startConnecting(TitleScreen parent, Minecraft minecraft, ServerAddress address, ServerData server, boolean quickPlay) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        mc.displayGuiScreen(new GuiConnecting(parent.wrapped(), mc,
                new net.minecraft.client.multiplayer.ServerData(server.name, server.ip, false)));
    }
}
