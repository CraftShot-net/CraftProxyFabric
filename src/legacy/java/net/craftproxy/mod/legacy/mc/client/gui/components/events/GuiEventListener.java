package net.craftproxy.mod.legacy.mc.client.gui.components.events;

public interface GuiEventListener {
    boolean isMouseOver(double mouseX, double mouseY);

    boolean isFocused();

    void setFocused(boolean focused);

    default boolean mouseClicked(double mouseX, double mouseY, int button) {
        return false;
    }

    default boolean mouseReleased(double mouseX, double mouseY, int button) {
        return false;
    }

    default boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        return false;
    }

    default boolean keyPressed(int key, int scanCode, int modifiers) {
        return false;
    }

    default boolean charTyped(char character, int modifiers) {
        return false;
    }
}
