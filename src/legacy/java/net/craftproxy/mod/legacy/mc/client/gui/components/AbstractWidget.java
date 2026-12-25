package net.craftproxy.mod.legacy.mc.client.gui.components;

import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.client.gui.components.events.GuiEventListener;
import net.craftproxy.mod.legacy.mc.network.chat.Component;

public abstract class AbstractWidget implements GuiEventListener {
    protected int width;
    protected int height;
    public boolean active = true;
    public boolean visible = true;
    private int x;
    private int y;
    private Component message;
    private Tooltip tooltip;
    private boolean hovered;
    private boolean focused;

    protected AbstractWidget(int x, int y, int width, int height, Component message) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.message = message;
    }

    protected abstract void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick);

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        hovered = visible && isMouseOver(mouseX, mouseY);
        if (visible) renderWidget(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return visible && mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
    }

    public boolean isHovered() {
        return hovered;
    }

    @Override
    public boolean isFocused() {
        return focused;
    }

    @Override
    public void setFocused(boolean focused) {
        this.focused = focused;
    }

    public int getX() {
        return x;
    }

    public void setX(int x) {
        this.x = x;
    }

    public int getY() {
        return y;
    }

    public void setY(int y) {
        this.y = y;
    }

    public void setPosition(int x, int y) {
        this.x = x;
        this.y = y;
    }

    public int getWidth() {
        return width;
    }

    public void setWidth(int width) {
        this.width = width;
    }

    public int getHeight() {
        return height;
    }

    public Component getMessage() {
        return message;
    }

    public void setMessage(Component message) {
        this.message = message;
    }

    public Tooltip getTooltip() {
        return tooltip;
    }

    public void setTooltip(Tooltip tooltip) {
        this.tooltip = tooltip;
    }
}
