package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** A list of players: followers, following, mutuals, likes. */
class CraftShotPeopleView extends CraftShotView {
    private final String title;
    private final Supplier<CompletableFuture<List<User>>> loader;
    private List<User> users;
    private boolean failed;
    private int generation;

    CraftShotPeopleView(CraftShotScreen s, String title, Supplier<CompletableFuture<List<User>>> loader) {
        super(s);
        this.title = title;
        this.loader = loader;
    }

    @Override
    String title() {
        return title;
    }

    @Override
    void shown() {
        if (users == null) refresh();
    }

    @Override
    void refresh() {
        int gen = ++generation;
        failed = false;
        loader.get().whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (gen != generation) return;
            if (error != null) failed = true;
            else users = result;
        }));
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (users == null) {
            if (failed) s.drawEmpty(g, CraftShotScreen.trs("error.load"), x, y + h / 2 - 5, w);
            else UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
            return;
        }
        drawList(s, this, g, users, x, y, w, h, mx, my, CraftShotScreen.trs("people.empty"), this::refresh);
    }

    /** Shared by the search: a scrolling list of player rows. */
    static void drawList(CraftShotScreen s, CraftShotView view, Gfx g, List<User> users, int x, int y, int w, int h, int mx, int my,
                         String empty, Runnable onFollowChanged) {
        view.scroll.setBounds(x, y, w, h);
        int innerW = Math.min(w - 20, 420);
        int ix = x + (w - innerW) / 2;
        view.scroll.setContentHeight(users.size() * CraftShotScreen.PERSON_H + 16);
        view.scroll.update();
        if (users.isEmpty()) {
            s.drawEmpty(g, empty, x, y + 30, w);
            return;
        }
        view.scroll.begin(g);
        s.hits.clip(x, y, w, h);
        int cy = y + 8 - view.scroll.offset();
        for (User user : users) {
            if (cy + CraftShotScreen.PERSON_H >= y && cy <= y + h) s.drawPerson(g, user, ix, cy, innerW, mx, my, onFollowChanged);
            cy += CraftShotScreen.PERSON_H;
        }
        view.scroll.end(g, mx, my);
    }
}
