package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.client.gui.components.AbstractWidget;
import net.craftproxy.mod.legacy.mc.client.gui.components.Button;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

/** Puts a button of the mod into the button list of one of Minecraft's screens. */
public final class WidgetButton extends GuiButton {
    /** Far away from the ids Minecraft and other mods use. */
    private static final int ID = 0x43500000;

    public final AbstractWidget widget;

    public WidgetButton(AbstractWidget widget) {
        super(ID, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight(), "");
        this.widget = widget;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        hovered = widget.isMouseOver(mouseX, mouseY);
        widget.render(new GuiGraphics(), mouseX, mouseY, 0);
    }

    @Override
    public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
        return widget.active && widget.isMouseOver(mouseX, mouseY);
    }

    public void press() {
        if (widget instanceof Button button) button.press();
    }
}
