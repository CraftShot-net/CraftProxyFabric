package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Notification;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.craftshot.CraftShotNotifications;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The CraftShot inbox: likes, comments, mentions, follows, reposts. Opening it marks everything read. */
class CraftShotNotificationsView extends CraftShotView {
    private static final int THUMB = 28;

    private final List<Notification> items = new ArrayList<>();
    private int page;
    private boolean hasMore = true;
    private boolean loading;
    private boolean failed;
    private int generation;

    CraftShotNotificationsView(CraftShotScreen s) {
        super(s);
    }

    @Override
    String title() {
        return CraftShotScreen.trs("rail.notifications");
    }

    @Override
    void shown() {
        refresh();
    }

    @Override
    void refresh() {
        generation++;
        items.clear();
        page = 0;
        hasMore = true;
        loading = false;
        failed = false;
        loadMore();
    }

    private void loadMore() {
        if (loading || !hasMore) return;
        loading = true;
        failed = false;
        int gen = generation;
        int requested = page + 1;
        CraftShotApi.notifications(requested).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (gen != generation) return;
            loading = false;
            if (error != null) {
                failed = true;
                return;
            }
            page = requested;
            hasMore = result.has_more();
            if (result.notifications() != null) items.addAll(result.notifications());
            if (requested == 1 && result.unread() > 0) {
                CraftShotNotifications.markAllRead();
                CraftShotApi.markNotificationsRead();
            }
        }));
    }

    private List<FormattedCharSequence> lines(Notification n, int w) {
        return s.font().split(message(n), w);
    }

    private Component message(Notification n) {
        List<User> actors = n.actors() == null ? List.of() : n.actors();
        String first = actors.isEmpty() ? "?" : actors.get(0).username();
        Component name = Component.literal(first).withStyle(st -> UiFont.bold(st));
        String type = n.type() == null ? "system" : n.type();
        Component who = actors.size() > 1 || n.others() > 0
                ? CraftShotScreen.tr("inbox.and_others", name, Math.max(n.others(), actors.size() - 1))
                : name;
        Component text = switch (type) {
            case "like", "comment", "mention", "follow", "repost" -> CraftShotScreen.tr("inbox." + type, who);
            default -> Component.literal(n.text() == null ? "" : n.text());
        };
        if (("comment".equals(type) || "mention".equals(type)) && n.text() != null && !n.text().isBlank()) {
            text = text.copy().append(Component.literal(": " + n.text()).withStyle(st -> st.withColor(Theme.TEXT_MUTED & 0xFFFFFF)));
        }
        return text;
    }

    private int rowHeight(Notification n, int textW) {
        return Math.max(THUMB + 10, Math.min(3, lines(n, textW).size()) * 10 + 18);
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        scroll.setBounds(x, y, w, h);
        int innerW = Math.min(w - 20, 460);
        int ix = x + (w - innerW) / 2;
        int textW = innerW - 30 - THUMB - 14;
        int content = 6;
        for (Notification n : items) content += rowHeight(n, textW);
        scroll.setContentHeight(content + 46);
        scroll.update();
        if (hasMore && !loading && !failed && scroll.offset() + h > content - 400) loadMore();

        scroll.begin(g);
        int cy = y + 6 - scroll.offset();
        for (Notification n : items) {
            int rh = rowHeight(n, textW);
            if (cy + rh >= y && cy <= y + h) drawRow(g, n, ix, cy, innerW, rh, textW, mx, my);
            cy += rh;
        }
        if (loading) UiRender.spinner(g, x + w / 2, cy + 16, Theme.TEXT_MUTED);
        else if (failed) s.drawEmpty(g, CraftShotScreen.trs("error.load"), x, cy + 12, w);
        else if (items.isEmpty()) s.drawEmpty(g, CraftShotScreen.trs("inbox.empty"), x, cy + 20, w);
        scroll.end(g, mx, my);
    }

    private void drawRow(Gfx g, Notification n, int x, int y, int w, int h, int textW, int mx, int my) {
        boolean hovered = UiRender.inside(mx, my, x, y, w, h - 2);
        if (hovered) UiRender.roundRect(g, x, y, w, h - 2, 4, Theme.SURFACE_HOVER);
        else if (!n.read()) UiRender.roundRect(g, x, y, w, h - 2, 4, Theme.withAlpha(Theme.ACCENT_DIM, 70));
        List<User> actors = n.actors() == null ? List.of() : n.actors();
        User actor = actors.isEmpty() ? null : actors.get(0);
        if (actor != null) {
            UiRender.head(g, SkinManager.getSkin(actor.username(), actor.uuid()).get().texture(), x + 6, y + 6, 20, Theme.WINDOW);
            s.hits.add(x + 6, y + 6, 20, 20, () -> s.showProfile(actor.username()));
        } else {
            Icon.BELL.drawCentered(g, x + 16, y + 16, 1, Theme.TEXT_MUTED);
        }
        Icon badge = switch (n.type() == null ? "" : n.type()) {
            case "like" -> Icon.HEART_FILLED;
            case "comment" -> Icon.CHAT;
            case "mention" -> Icon.USER;
            case "follow" -> Icon.USER_ADD;
            case "repost" -> Icon.REPOST;
            default -> null;
        };
        if (badge != null) {
            UiRender.roundRect(g, x + 19, y + 19, 11, 11, 5, Theme.WINDOW);
            badge.drawCentered(g, x + 25, y + 25, 1, "like".equals(n.type()) ? Theme.DANGER_HOVER : Theme.ACCENT_HOVER);
        }
        List<FormattedCharSequence> lines = lines(n, textW);
        int ty = y + 6;
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            UiRender.text(g, s.font(), lines.get(i), x + 34, ty, Theme.TEXT);
            ty += 10;
        }
        UiRender.text(g, s.font(), CraftShotScreen.ago(n.created_at()), x + 34, ty + 2, Theme.TEXT_MUTED);
        if (n.thumb() != null) {
            int tx = x + w - THUMB - 6;
            ChatImages.Handle handle = ChatImages.remote(n.thumb(), THUMB * s.guiScale() * 2);
            UiRender.fill(g, tx, y + 5, tx + THUMB, y + 5 + THUMB, Theme.SURFACE);
            if (handle.ready()) UiRender.imageCover(g, handle.texture(), handle.width(), handle.height(), tx, y + 5, THUMB, THUMB);
            UiRender.roundCorners(g, tx, y + 5, THUMB, THUMB, 3, hovered ? Theme.SURFACE_HOVER : Theme.WINDOW);
        }
        s.hits.add(x, y, w, h - 2, () -> open(n, actor));
        // Keep the head click on top
        if (actor != null) s.hits.add(x + 6, y + 6, 20, 20, () -> s.showProfile(actor.username()));
    }

    private void open(Notification n, User actor) {
        if (n.post_guid() != null) s.showPost(n.post_guid(), null);
        else if (actor != null) s.showProfile(actor.username());
    }
}
