package net.craftproxy.mod.client.ui;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.layout.Space;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/**
 * Rounded input field: the screen draws the frame through {@link #draw}, while a borderless
 * vanilla {@link EditBox} (added as a widget by the screen) handles caret, selection and clipboard.
 */
public class UiTextField {
    public final EditBox box;
    private final Icon icon;
    private final Font font;
    /** Shown while the field is empty; drawn here because the box draws its own hint with a shadow. */
    private String hint;
    public int x, y, w, h;
    private final Anim focus = new Anim();

    public UiTextField(Font font, int maxLength, Component hint, Icon icon) {
        this.icon = icon;
        this.box = new EditBox(font, 0, 0, 10, 10, hint);
        this.box.setMaxLength(maxLength);
        this.box.setBordered(false);
        this.font = font;
        this.hint = hint.getString();
        this.box.setTextColor(Theme.TEXT);
        //? if >=1.21.11 {
        this.box.setTextShadow(false);
        //?}
    }

    public void setBounds(int x, int y, int w, int h) {
        boolean resized = w != this.w;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        int textX = x + 6 + (icon != null ? icon.width + 5 : 0);
        this.box.setX(textX);
        this.box.setY(y + (h - 8) / 2);
        this.box.setWidth(Math.max(10, x + w - 6 - textX));
        // The box scrolls long text for the width it has when the text is set, and only starts over when it was empty
        String text = getValue();
        if (resized && !text.isEmpty()) {
            setValue("");
            setValue(text);
        }
    }

    public void setHint(Component hint) {
        this.hint = hint.getString();
    }

    public String getValue() {
        return box.getValue();
    }

    public void setValue(String value) {
        box.setValue(value);
    }

    public boolean isFocused() {
        return box.isFocused();
    }

    public boolean contains(double mx, double my) {
        return ClientCompat.isVisible(box) && UiRender.inside(mx, my, x, y, w, h);
    }

    public void setVisible(boolean visible) {
        box.setVisible(visible);
        if (!visible) box.setFocused(false);
    }

    public void draw(Gfx g, int mx, int my) {
        if (!ClientCompat.isVisible(box)) return;
        float f = focus.update(box.isFocused());
        boolean hovered = contains(mx, my);
        int border = Theme.mix(hovered ? Theme.BORDER_STRONG : Theme.BORDER, Theme.ACCENT, f);
        UiRender.card(g, x, y, w, h, Space.RADIUS_M, Theme.INPUT, border);
        if (icon != null) {
            icon.draw(g, x + 6, y + (h - icon.height) / 2, 1, Theme.mix(Theme.TEXT_MUTED, Theme.ACCENT_HOVER, f));
        }
        if (box.getValue().isEmpty() && !box.isFocused()) {
            UiRender.text(g, font, UiRender.ellipsize(font, hint, box.getWidth()), box.getX(), box.getY(), Theme.TEXT_MUTED);
        }
    }
}
