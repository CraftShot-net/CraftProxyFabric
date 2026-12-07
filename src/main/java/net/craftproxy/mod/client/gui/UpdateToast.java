package net.craftproxy.mod.client.gui;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

/**
 * Says once that a new CraftProxy version was downloaded and is installed when the game closes.
 * Render thread only.
 */
public class UpdateToast extends CraftToast {
    private final String title;
    private final String body;

    private UpdateToast(String version) {
        this.title = Component.translatable("toast.craftproxy.update.title").getString();
        this.body = Component.translatable("toast.craftproxy.update.body", version).getString();
    }

    public static void show(String version) {
        ClientCompat.addToast(new UpdateToast(version));
    }

    @Override
    protected void draw(Gfx g, Font font, long elapsedMs) {
        int w = width();
        int h = height();

        UiRender.shadow(g, 0, 0, w, h, 5, 2);
        UiRender.card(g, 0, 0, w, h, 5, Theme.WINDOW, Theme.BORDER_STRONG);

        UiRender.roundRect(g, 7, 6, 20, 20, 4, Theme.ACCENT);
        Icon.SPARKLE.drawCentered(g, 17, 16, 1, Theme.TEXT_ON_ACCENT);

        int textX = 37;
        int right = w - 8;
        UiRender.text(g, font, Component.literal(UiRender.ellipsize(font, title, right - textX))
                .withStyle(s -> s.withBold(true)), textX, 6, Theme.TEXT);
        UiRender.text(g, font, UiRender.ellipsize(font, body, right - textX), textX, 18, Theme.TEXT_SECONDARY);

        float remaining = 1.0F - Math.min(1.0F, elapsedMs / (float) DISPLAY_TIME_MS);
        int barW = Math.round((w - 12) * remaining);
        if (barW > 0) {
            UiRender.fill(g, 6, h - 2, 6 + barW, h - 1, Theme.withAlpha(Theme.ACCENT, 0x70));
        }
    }
}
