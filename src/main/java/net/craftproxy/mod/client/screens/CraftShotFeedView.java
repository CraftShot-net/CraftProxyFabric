package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Post;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Feed (for you / following), explore, or the screenshots of the server the player is on: cards with infinite scroll. */
class CraftShotFeedView extends CraftShotView {
    enum Kind {FEED, EXPLORE, SERVER}

    static final int CARD_MAX_W = 440;
    private static final int GAP = 8;
    /** Load the next page this far before the end. */
    private static final int LOAD_AHEAD = 900;

    private final Kind kind;
    private boolean following;
    private final List<Post> posts = new ArrayList<>();
    private int page;
    private boolean hasMore = true;
    private boolean loading;
    private boolean failed;
    private int generation;
    private String server;

    CraftShotFeedView(CraftShotScreen s, Kind kind) {
        super(s);
        this.kind = kind;
    }

    @Override
    String title() {
        return CraftShotScreen.trs(switch (kind) {
            case FEED -> "rail.feed";
            case EXPLORE -> "rail.explore";
            case SERVER -> "rail.server";
        });
    }

    @Override
    void shown() {
        if (kind == Kind.SERVER && !java.util.Objects.equals(server, currentServer())) {
            refresh();
        } else if (page == 0 && !loading) {
            loadMore();
        }
    }

    @Override
    void refresh() {
        generation++;
        posts.clear();
        page = 0;
        hasMore = true;
        loading = false;
        failed = false;
        server = kind == Kind.SERVER ? currentServer() : null;
        scroll.scrollToTop();
        loadMore();
    }

    private static String currentServer() {
        String address = FriendManager.currentServerAddress();
        return address == null || address.isBlank() ? null : address;
    }

    private String filter() {
        return switch (kind) {
            case FEED -> following ? "following" : "foryou";
            case EXPLORE -> "explore";
            case SERVER -> "server";
        };
    }

    private void loadMore() {
        if (loading || !hasMore) return;
        if (kind == Kind.SERVER && server == null) {
            hasMore = false;
            return;
        }
        loading = true;
        failed = false;
        int requested = page + 1;
        int gen = generation;
        CraftShotApi.feed(filter(), requested, server).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (gen != generation) return;
            loading = false;
            if (error != null) {
                failed = true;
                return;
            }
            page = requested;
            hasMore = result.has_more();
            for (Post post : s.canonical(result.list())) {
                // A page boundary can repeat a post when new ones came in meanwhile
                if (posts.stream().noneMatch(p -> p.guid.equals(post.guid))) posts.add(post);
            }
        }));
    }

    void remove(Post post) {
        posts.removeIf(p -> p.guid.equals(post.guid));
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        scroll.setBounds(x, y, w, h);
        int cardW = s.cardWidth(w);
        int cx = x + (w - cardW) / 2;

        int content = GAP;
        int[] heights = new int[posts.size()];
        for (int i = 0; i < posts.size(); i++) {
            heights[i] = s.cardHeight(posts.get(i), cardW);
            content += heights[i] + GAP;
        }
        int footer = 46;
        scroll.setContentHeight(content + footer);
        scroll.update();

        int top = scroll.offset();
        if (hasMore && !loading && !failed && top + h > content - LOAD_AHEAD) loadMore();

        scroll.begin(g);
        int cy = y + GAP - top;
        for (int i = 0; i < posts.size(); i++) {
            Post post = posts.get(i);
            int ch = heights[i];
            if (cy + ch >= y && cy <= y + h) {
                s.drawCard(g, post, cx, cy, cardW, mx, my);
                s.trackVisible(post, cy, ch, y, h);
            } else if (cy > y + h && cy < y + h * 2 + 200) {
                s.prefetch(post, cardW);
            }
            cy += ch + GAP;
        }
        drawFooter(g, x, cy, w, mx, my);
        scroll.end(g, mx, my);
    }

    private void drawFooter(Gfx g, int x, int y, int w, int mx, int my) {
        if (loading) {
            UiRender.spinner(g, x + w / 2, y + 16, Theme.TEXT_MUTED);
        } else if (failed) {
            String text = CraftShotScreen.trs("error.load_retry");
            int tw = s.font().width(text);
            boolean hovered = UiRender.inside(mx, my, x + (w - tw) / 2 - 4, y + 8, tw + 8, 14);
            UiRender.textCentered(g, s.font(), text, x + w / 2, y + 11, hovered ? Theme.TEXT : Theme.ACCENT_HOVER);
            s.hits.add(x + (w - tw) / 2 - 4, y + 8, tw + 8, 14, this::loadMore);
        } else if (posts.isEmpty()) {
            String key = switch (kind) {
                case FEED -> following ? "empty.following" : "empty.feed";
                case EXPLORE -> "empty.explore";
                case SERVER -> server == null ? "empty.no_server" : "empty.server";
            };
            int th = s.drawEmpty(g, CraftShotScreen.trs(key, server == null ? "" : server), x, y + 20, w);
            // Lead on instead of ending in a dead end
            if (kind == Kind.FEED) {
                s.drawCta(g, CraftShotScreen.tr("rail.explore"), net.craftproxy.mod.client.ui.Icon.COMPASS, x, y + 30 + th, w, mx, my,
                        () -> s.select(CraftShotScreen.Rail.EXPLORE));
            } else if (kind == Kind.SERVER && server != null) {
                s.drawCta(g, CraftShotScreen.tr("compose.menu_screenshots"), net.craftproxy.mod.client.ui.Icon.IMAGE, x, y + 30 + th, w, mx, my,
                        s::openScreenshotPicker);
            }
        } else if (!hasMore) {
            UiRender.textCentered(g, s.font(), CraftShotScreen.trs("feed.end"), x + w / 2, y + 12, Theme.TEXT_MUTED);
        }
    }

    /** The feed's tabs sit in the window header in place of the title (the rail already says "Feed"). */
    @Override
    void drawTitle(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (kind != Kind.FEED) {
            super.drawTitle(g, x, y, w, h, mx, my);
            return;
        }
        String[] labels = {CraftShotScreen.trs("feed.for_you"), CraftShotScreen.trs("feed.following")};
        int tx = x - 6;
        for (int i = 0; i < 2; i++) {
            boolean active = following == (i == 1);
            int tw = s.font().width(labels[i]) + 14;
            boolean hovered = UiRender.inside(mx, my, tx, y + 5, tw, h - 10);
            if (hovered && !active) UiRender.roundRect(g, tx, y + 6, tw, h - 12, 4, Theme.SURFACE_HOVER);
            Component label = Component.literal(labels[i]).withStyle(st -> active ? UiFont.bold(st) : st);
            UiRender.text(g, s.font(), label, tx + (tw - s.font().width(label)) / 2, y + (h - 8) / 2,
                    active ? Theme.TEXT : hovered ? Theme.TEXT_SECONDARY : Theme.TEXT_MUTED);
            if (active) UiRender.roundRect(g, tx + 5, y + h - 3, tw - 10, 2, 1, Theme.ACCENT);
            boolean want = i == 1;
            s.hits.add(tx, y + 5, tw, h - 10, () -> {
                if (following == want) {
                    if (scroll.offset() > 0) scroll.scrollToTop();
                    return;
                }
                UiButton.playClick();
                following = want;
                refresh();
            });
            tx += tw + 2;
        }
    }
}
