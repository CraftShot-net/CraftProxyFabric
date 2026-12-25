package net.craftproxy.mod.legacy.mc.client;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;

public final class Window {
    public double getGuiScale() {
        return GuiGraphics.scale();
    }

    public int getGuiScaledWidth() {
        return new ScaledResolution(Minecraft.getMinecraft()).getScaledWidth();
    }

    public int getGuiScaledHeight() {
        return new ScaledResolution(Minecraft.getMinecraft()).getScaledHeight();
    }
}
