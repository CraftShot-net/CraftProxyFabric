package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Writes a text post; screenshots are posted from the screenshot manager. */
class CraftShotComposeView extends CraftShotView {
    private static final int MAX = 500;

    CraftShotComposeView(CraftShotScreen s) {
        super(s);
    }

    @Override
    String title() {
        return CraftShotScreen.trs("compose.title");
    }

    @Override
    void shown() {
        s.composeField.box.setMaxLength(MAX);
        s.setFocused(s.composeField.box);
        s.composeField.box.setFocused(true);
    }

    private boolean canPost() {
        return !s.composeField.getValue().isBlank() && !s.isBusy("textpost");
    }

    private void post() {
        if (!canPost()) return;
        String text = s.composeField.getValue().strip();
        UiButton.playClick();
        s.run("textpost", () -> CraftShotApi.textPost(text), post -> {
            s.composeField.setValue("");
            s.notice(CraftShotScreen.tr("compose.done"), Icon.CHECK, Theme.SUCCESS);
            s.back();
            s.showPost(post.guid, s.canonical(post));
        });
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        int innerW = Math.min(w - 20, 440);
        int ix = x + (w - innerW) / 2;
        int cy = y + 12;
        String me = s.currentUsername();
        UiRender.head(g, SkinManager.getSkin(me, null).get().texture(), ix, cy, 20, Theme.WINDOW);
        UiRender.text(g, s.font(), Component.literal(me).withStyle(st -> st.withBold(true)), ix + 26, cy + 6, Theme.TEXT);
        cy += 28;
        s.place(g, s.composeField, ix, cy, innerW, 20, mx, my);
        cy += 24;
        String value = s.composeField.getValue();
        UiRender.textRight(g, s.font(), value.length() + " / " + MAX, ix + innerW, cy, value.length() > MAX - 30 ? Theme.WARNING : Theme.TEXT_MUTED);

        // Preview, wrapped like in the feed
        if (!value.isBlank()) {
            UiRender.text(g, s.font(), CraftShotScreen.trs("compose.preview"), ix, cy, Theme.TEXT_MUTED);
            cy += 14;
            List<CraftShotText.Line> lines = CraftShotText.layout(s.font(), value, innerW - 16);
            int ph = Math.min(lines.size(), 12) * CraftShotText.LINE_H + 12;
            UiRender.card(g, ix, cy, innerW, ph, 4, Theme.SURFACE, Theme.BORDER);
            CraftShotText.draw(s, g, lines, ix + 8, cy + 6, Theme.TEXT, 12, -10000, -10000);
            cy += ph + 10;
        } else {
            cy += 14;
            s.drawEmpty(g, CraftShotScreen.trs("compose.screenshots_hint"), ix, cy, innerW);
            cy += 30;
        }

        boolean can = canPost();
        Component label = CraftShotScreen.tr("compose.post");
        int bw = UiButton.widthFor(s.font(), label, Icon.SEND);
        int bx = ix + innerW - bw;
        boolean hovered = can && UiRender.inside(mx, my, bx, cy, bw, 18);
        UiRender.roundRect(g, bx, cy, bw, 18, 4, can ? (hovered ? Theme.ACCENT_HOVER : Theme.ACCENT) : Theme.SURFACE);
        Icon.SEND.draw(g, bx + 7, cy + 9 - Icon.SEND.height / 2, 1, can ? Theme.TEXT_ON_ACCENT : Theme.TEXT_MUTED);
        UiRender.text(g, s.font(), label, bx + 7 + Icon.SEND.width + 4, cy + 5, can ? Theme.TEXT_ON_ACCENT : Theme.TEXT_MUTED);
        s.hits.add(bx, cy, bw, 18, this::post);
    }

    @Override
    boolean key(int key) {
        if (s.composeField.isFocused() && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
            post();
            return true;
        }
        return false;
    }
}
