package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.craftproxy.mod.legacy.mc.client.Minecraft;
import net.craftproxy.mod.legacy.mc.client.gui.Font;
import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.client.gui.components.AbstractWidget;
import net.craftproxy.mod.legacy.mc.client.gui.components.events.ContainerEventHandler;
import net.craftproxy.mod.legacy.mc.client.gui.components.events.GuiEventListener;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** A Minecraft screen that is written like the ones of newer versions. */
public abstract class Screen extends GuiScreen implements ContainerEventHandler {
    protected final Minecraft minecraft = Minecraft.unrefreshed();
    protected final Component title;
    protected Font font = minecraft.font;

    private final List<AbstractWidget> widgets = new ArrayList<>();
    private GuiEventListener focused;
    private boolean shown;
    private int pressedButton = -1;
    private double lastX, lastY;

    protected Screen(Component title) {
        this.title = title;
    }

    // --- For subclasses ---

    protected void init() {
    }

    public void added() {
    }

    public void removed() {
    }

    public void tick() {
    }

    public void onClose() {
        minecraft.setScreen(null);
    }

    public boolean isPauseScreen() {
        return true;
    }

    public void onFilesDrop(List<Path> paths) {
    }

    public Component getTitle() {
        return title;
    }

    protected <T extends AbstractWidget> T addRenderableWidget(T widget) {
        widgets.add(widget);
        return widget;
    }

    protected void removeWidget(AbstractWidget widget) {
        widgets.remove(widget);
        if (focused == widget) focused = null;
    }

    public List<? extends GuiEventListener> children() {
        return widgets;
    }

    @Override
    public GuiEventListener getFocused() {
        return focused;
    }

    public void setFocused(GuiEventListener listener) {
        if (focused == listener) return;
        if (focused != null) focused.setFocused(false);
        focused = listener;
        if (listener != null) listener.setFocused(true);
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return true;
    }

    @Override
    public boolean isFocused() {
        return true;
    }

    @Override
    public void setFocused(boolean focused) {
    }

    public void renderBackground(GuiGraphics graphics) {
        drawDefaultBackground();
    }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        for (AbstractWidget widget : widgets) widget.render(graphics, mouseX, mouseY, partialTick);
    }

    // --- Input, passed to the widgets ---

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (AbstractWidget widget : new ArrayList<>(widgets)) {
            if (!widget.visible || !widget.mouseClicked(mouseX, mouseY, button)) continue;
            setFocused(widget);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return focused != null && focused.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        return focused != null && focused.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == Keyboard.KEY_ESCAPE) {
            onClose();
            return true;
        }
        return focused != null && focused.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        return focused != null && focused.charTyped(character, modifiers);
    }

    public static boolean hasControlDown() {
        return isCtrlKeyDown();
    }

    public static boolean hasShiftDown() {
        return isShiftKeyDown();
    }

    public static boolean isPaste(int key) {
        return isKeyComboCtrlV(key);
    }

    public static boolean isCopy(int key) {
        return isKeyComboCtrlC(key);
    }

    // --- Called by the game ---

    @Override
    public final void initGui() {
        Keyboard.enableRepeatEvents(true);
        GuiGraphics.updateScale();
        minecraft.refresh();
        if (!shown) {
            shown = true;
            added();
        }
        GuiEventListener before = focused;
        widgets.clear();
        focused = null;
        if (before != null) before.setFocused(false);
        init();
    }

    @Override
    public final void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        shown = false;
        removed();
    }

    @Override
    public final void updateScreen() {
        tick();
    }

    @Override
    public final boolean doesGuiPauseGame() {
        return isPauseScreen();
    }

    @Override
    public final void drawScreen(int mouseX, int mouseY, float partialTicks) {
        render(new GuiGraphics(), mouseX, mouseY, partialTicks);
    }

    @Override
    public final void handleMouseInput() {
        double x = Mouse.getEventX() * (double) width / mc.displayWidth;
        double y = height - Mouse.getEventY() * (double) height / mc.displayHeight - 1;
        int button = Mouse.getEventButton();
        int wheel = Mouse.getEventDWheel();
        if (button >= 0) {
            if (Mouse.getEventButtonState()) {
                pressedButton = button;
                mouseClicked(x, y, button);
            } else {
                pressedButton = -1;
                mouseReleased(x, y, button);
            }
        } else if (pressedButton >= 0 && (x != lastX || y != lastY)) {
            mouseDragged(x, y, pressedButton, x - lastX, y - lastY);
        }
        if (wheel != 0) mouseScrolled(x, y, Integer.signum(wheel));
        lastX = x;
        lastY = y;
    }

    @Override
    public final void handleKeyboardInput() {
        int key = Keyboard.getEventKey();
        char character = Keyboard.getEventCharacter();
        // Some input methods send typed characters without a key
        if (Keyboard.getEventKeyState() || key == 0 && character >= ' ') {
            if (key != 0) keyPressed(key, 0, 0);
            // AltGr reports Ctrl and Alt together and types characters such as @
            boolean shortcut = isCtrlKeyDown() && !isAltKeyDown();
            if (!shortcut && character >= ' ' && character != 127 && mc.currentScreen == this) charTyped(character, 0);
        }
        mc.dispatchKeypresses();
    }
}
