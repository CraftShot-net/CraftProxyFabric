package net.craftproxy.mod.legacy.mc.client.gui.screens.inventory;

import net.craftproxy.mod.legacy.mc.client.gui.screens.VanillaScreen;
import net.minecraft.client.gui.GuiScreen;

/** @param <T> the menu type of newer versions, unused */
public final class AbstractContainerScreen<T> extends VanillaScreen {
    public AbstractContainerScreen(GuiScreen wrapped) {
        super(wrapped);
    }
}
