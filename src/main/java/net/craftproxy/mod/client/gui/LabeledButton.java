package net.craftproxy.mod.client.gui;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.IntSupplier;

/**
 * Wide menu button in the CraftProxy style: label on the left, icon on the right and an
 * optional counter badge. Used for the button column in the title and pause menu.
 */
public class LabeledButton extends Button {
    private static final int ICON_SIZE = 12;

    private final Identifier icon;
    private final Icon glyph;
    private final Anim hover = new Anim();
    private IntSupplier badge = () -> 0;

    public LabeledButton(int x, int y, int w, int h, Component label, Identifier icon, Icon glyph, OnPress onPress) {
        super(x, y, w, h, label, onPress, DEFAULT_NARRATION);
        this.icon = icon;
        this.glyph = glyph;
    }

    public LabeledButton badge(IntSupplier badge) {
        this.badge = badge;
        return this;
    }

    /** Width that fits the widest of the labels plus padding and icon. */
    public static int widthFor(Font font, Component... labels) {
        int max = 0;
        for (Component label : labels) max = Math.max(max, font.width(label));
        return Math.max(84, max + 10 + 8 + ICON_SIZE + 8);
    }

    //? if >=26.4 {
    /*@Override
    protected void extractContents(GuiGraphicsExtractor graphics) {
        draw(new Gfx(graphics));
    }
    *///?} else if >=26.1 {
    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        draw(new Gfx(graphics));
    }
    //?} else if >=1.21.9 {
    /*@Override
    protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        draw(new Gfx(graphics));
    }
    *///?} else {
    /*@Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        draw(new Gfx(graphics));
    }
    *///?}

    private void draw(Gfx g) {
        Font font = Minecraft.getInstance().font;
        float t = hover.update(this.active && (this.isHovered() || this.isFocused()));
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();

        int bg = this.active ? Theme.mix(0xD0111318, 0xF01E2330, t) : 0x90111318;
        int border = this.active ? Theme.mix(Theme.withAlpha(Theme.BORDER_STRONG, 0xC0), Theme.ACCENT, t) : 0x50343A47;
        UiRender.card(g, x, y, w, h, 4, bg, border);

        // Accent bar on the left grows in while hovered.
        if (t > 0.01F) {
            int barH = Math.round((h - 8) * t);
            UiRender.roundRect(g, x + 2, y + (h - barH) / 2, 2, barH, 1, Theme.ACCENT);
        }

        int fg = this.active ? Theme.mix(Theme.TEXT_SECONDARY, Theme.TEXT, t) : Theme.TEXT_MUTED;
        int iconX = x + w - 8 - ICON_SIZE;
        int iconY = y + (h - ICON_SIZE) / 2;
        String label = UiRender.ellipsize(font, getMessage().getString(), iconX - x - 14);
        UiRender.text(g, font, label, x + 8 + Math.round(t * 2), y + (h - 8) / 2 + 1, fg);

        if (glyph != null) {
            int scale = Math.max(1, ICON_SIZE / Math.max(glyph.width, glyph.height));
            glyph.drawCentered(g, iconX + ICON_SIZE / 2, iconY + ICON_SIZE / 2, scale, fg);
        } else if (icon != null) {
            g.blit(icon, iconX, iconY, 0.0F, 0.0F, ICON_SIZE, ICON_SIZE, 16, 16, 16, 16);
            if (!this.active) UiRender.fill(g, iconX, iconY, iconX + ICON_SIZE, iconY + ICON_SIZE, 0x99111318);
        }

        if (this.active) {
            UiRender.countBadge(g, font, badge.getAsInt(), x + w + 3, y - 3);
        }
    }
}
