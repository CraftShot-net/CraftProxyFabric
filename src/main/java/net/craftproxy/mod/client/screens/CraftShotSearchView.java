package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.Minecraft;

import java.util.List;

/** Finds players by name; searches a moment after typing stops. */
class CraftShotSearchView extends CraftShotView {
    private static final long DEBOUNCE_MS = 300L;

    private String query = "";
    private String requested = "";
    private long changedAt;
    private List<User> results = List.of();
    private boolean loading;
    private boolean failed;

    CraftShotSearchView(CraftShotScreen s) {
        super(s);
    }

    @Override
    String title() {
        return CraftShotScreen.trs("rail.search");
    }

    @Override
    void shown() {
        s.setFocused(s.searchField.box);
        s.searchField.box.setFocused(true);
    }

    @Override
    void refresh() {
        requested = "";
    }

    void queryChanged(String value) {
        query = value.strip();
        changedAt = System.currentTimeMillis();
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        int innerW = Math.min(w - 20, 420);
        int ix = x + (w - innerW) / 2;
        s.place(g, s.searchField, ix, y + 8, innerW, 20, mx, my);
        if (!query.equals(requested) && System.currentTimeMillis() - changedAt >= DEBOUNCE_MS) search();
        int listY = y + 34;
        if (query.length() < 2) {
            s.drawEmpty(g, CraftShotScreen.trs("search.hint_long"), x, listY + 20, w);
            return;
        }
        if (loading && results.isEmpty()) {
            UiRender.spinner(g, x + w / 2, listY + 24, Theme.TEXT_MUTED);
            return;
        }
        if (failed) {
            s.drawEmpty(g, CraftShotScreen.trs("error.load"), x, listY + 20, w);
            return;
        }
        CraftShotPeopleView.drawList(s, this, g, results, x, listY, w, h - 34, mx, my, CraftShotScreen.trs("search.none", query), () -> requested = "");
    }

    private void search() {
        String q = query;
        requested = q;
        if (q.length() < 2) {
            results = List.of();
            return;
        }
        loading = true;
        failed = false;
        CraftShotApi.search(q).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (!q.equals(requested)) return;
            loading = false;
            if (error != null) failed = true;
            else results = result;
        }));
    }
}
