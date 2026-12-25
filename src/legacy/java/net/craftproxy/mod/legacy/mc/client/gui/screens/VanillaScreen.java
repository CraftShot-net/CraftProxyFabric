package net.craftproxy.mod.legacy.mc.client.gui.screens;

import net.craftproxy.mod.legacy.mc.client.gui.components.AbstractWidget;
import net.craftproxy.mod.legacy.mc.client.gui.components.Button;
import net.craftproxy.mod.legacy.mc.client.gui.components.EditBox;
import net.craftproxy.mod.legacy.mc.client.gui.components.events.GuiEventListener;
import net.craftproxy.mod.legacy.mc.client.gui.screens.controls.KeyBindsScreen;
import net.craftproxy.mod.legacy.mc.client.gui.screens.inventory.AbstractContainerScreen;
import net.craftproxy.mod.legacy.mc.client.gui.screens.inventory.AbstractSignEditScreen;
import net.craftproxy.mod.legacy.mc.client.gui.screens.inventory.BookEditScreen;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiControls;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Stands for a screen of Minecraft or another mod, so the shared code can ask what is open. Never shown itself. */
public class VanillaScreen extends Screen {
    private static VanillaScreen last;

    private final GuiScreen wrapped;

    public VanillaScreen(GuiScreen wrapped) {
        super(Component.empty());
        this.wrapped = wrapped;
    }

    public GuiScreen wrapped() {
        return wrapped;
    }

    public static Screen of(GuiScreen screen) {
        if (screen == null) return null;
        if (screen instanceof Screen own) return own;
        VanillaScreen known = last;
        if (known != null && known.wrapped == screen) return known;
        VanillaScreen created;
        if (screen instanceof GuiMainMenu) created = new TitleScreen(screen);
        else if (screen instanceof GuiIngameMenu) created = new PauseScreen(screen);
        else if (screen instanceof GuiChat) created = new ChatScreen(screen);
        else if (screen instanceof GuiContainer) created = new AbstractContainerScreen<>(screen);
        else if (screen instanceof GuiEditSign) created = new AbstractSignEditScreen(screen);
        else if (screen instanceof GuiScreenBook) created = new BookEditScreen(screen);
        else if (screen instanceof GuiControls) created = new KeyBindsScreen(screen);
        else created = new VanillaScreen(screen);
        last = created;
        return created;
    }

    @Override
    public void onClose() {
        // Tells the server that a container was closed
        if (wrapped instanceof GuiContainer && mc().thePlayer != null) mc().thePlayer.closeScreen();
        else mc().displayGuiScreen(null);
    }

    private static net.minecraft.client.Minecraft mc() {
        return net.minecraft.client.Minecraft.getMinecraft();
    }

    @Override
    public List<? extends GuiEventListener> children() {
        return buttonWidgets(buttons());
    }

    public List<GuiButton> buttons() {
        return ReflectionHelper.getPrivateValue(GuiScreen.class, wrapped, "buttonList", "field_146292_n");
    }

    /** {@link #children()} only holds copies, so hiding a button has to reach Minecraft's own. */
    public void hideButton(String text) {
        for (GuiButton button : buttons()) {
            if (!(button instanceof WidgetButton) && button.displayString.equals(text)) button.visible = false;
        }
    }

    private static List<AbstractWidget> buttonWidgets(List<GuiButton> buttons) {
        List<AbstractWidget> widgets = new ArrayList<>();
        for (GuiButton button : buttons) {
            if (button instanceof WidgetButton) continue;
            Button widget = new Button(button.xPosition, button.yPosition, button.width, button.height,
                    Component.literal(button.displayString), b -> {
            }, null);
            widget.visible = button.visible;
            widgets.add(widget);
        }
        return widgets;
    }

    /** A focused text field, if the screen has one: then hotkeys must not fire while typing. */
    @Override
    public GuiEventListener getFocused() {
        for (Class<?> type = wrapped.getClass(); type != null && type != GuiScreen.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!GuiTextField.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    if (field.get(wrapped) instanceof GuiTextField text && text.isFocused()) {
                        EditBox box = new EditBox(minecraft.font, 0, 0, 0, 0, Component.empty());
                        box.setFocused(true);
                        return box;
                    }
                } catch (IllegalAccessException | RuntimeException e) {
                    // Not readable: treated as not focused
                }
            }
        }
        return null;
    }
}
