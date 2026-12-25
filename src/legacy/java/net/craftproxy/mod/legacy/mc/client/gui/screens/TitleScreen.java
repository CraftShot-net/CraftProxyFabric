package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;

public final class TitleScreen extends VanillaScreen {
    public TitleScreen() {
        this(new GuiMainMenu());
    }

    TitleScreen(GuiScreen wrapped) {
        super(wrapped);
    }
}
