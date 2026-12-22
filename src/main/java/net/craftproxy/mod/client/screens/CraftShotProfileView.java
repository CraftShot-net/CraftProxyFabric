package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.SkinData;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Post;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Profile;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * A player's profile: 3D model with the skin history, status with a join button, follow / message,
 * bio, earlier names, links, counts, and the posts / likes / saved tabs as a grid.
 */
class CraftShotProfileView extends CraftShotView {
    private static final String[] TABS = {"posts", "likes", "saved"};
    private static final int TABS_H = 24;
    private static final int GRID_GAP = 4;
    private static final int SKIN_SIZE = 16;

    final String username;
    private Profile profile;
    private boolean failed;
    private int tab;
    private final List<Post> posts = new ArrayList<>();
    private int page;
    private boolean hasMore = true;
    private boolean loading;
    private boolean tabFailed;
    private boolean tabHidden;
    private int generation;
    /** Skin shown on the model: -1 = the current one. */
    private int skinIndex = -1;

    CraftShotProfileView(CraftShotScreen s, String username) {
        super(s);
        this.username = username;
    }

    @Override
    String title() {
        return profile != null ? profile.user.username() : username;
    }

    @Override
    void shown() {
        if (profile == null) refresh();
    }

    @Override
    void refresh() {
        failed = false;
        CraftShotApi.profile(username).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) {
                if (profile == null) failed = true;
                else s.failed(error);
                return;
            }
            profile = result;
            if (skinIndex >= sizeOf(profile.skins)) skinIndex = -1;
        }));
        reloadTab();
    }

    private static int sizeOf(List<?> list) {
        return list == null ? 0 : list.size();
    }

    private void reloadTab() {
        generation++;
        posts.clear();
        page = 0;
        hasMore = true;
        loading = false;
        tabFailed = false;
        tabHidden = false;
        loadMore();
    }

    private void loadMore() {
        if (loading || !hasMore) return;
        loading = true;
        tabFailed = false;
        int gen = generation;
        int requested = page + 1;
        CraftShotApi.profilePosts(username, TABS[tab], requested).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (gen != generation) return;
            loading = false;
            if (error != null) {
                CraftShotApi.ApiException failure = CraftShotApi.failure(error);
                if (failure != null && failure.status == 403) {
                    tabHidden = true;
                    hasMore = false;
                } else {
                    tabFailed = true;
                }
                return;
            }
            page = requested;
            hasMore = result.has_more();
            if (Boolean.TRUE.equals(result.hidden())) tabHidden = true;
            for (Post post : s.canonical(result.list())) {
                if (posts.stream().noneMatch(p -> p.guid.equals(post.guid))) posts.add(post);
            }
        }));
    }

    void remove(Post post) {
        posts.removeIf(p -> p.guid.equals(post.guid));
    }

    private boolean self() {
        return profile != null && profile.self;
    }

    // =====================================================================================

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (profile == null) {
            if (failed) s.drawEmpty(g, CraftShotScreen.trs("profile.not_found", username), x, y + h / 2 - 5, w);
            else UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
            return;
        }
        scroll.setBounds(x, y, w, h);
        int innerW = Math.min(w - 20, 560);
        int ix = x + (w - innerW) / 2;
        int headerH = headerHeight(innerW);
        int cols = innerW >= 380 ? 3 : 2;
        int tile = (innerW - GRID_GAP * (cols - 1)) / cols;
        int rows = (posts.size() + cols - 1) / cols;
        int gridH = rows * (tile + GRID_GAP);
        int content = headerH + TABS_H + 6 + gridH + 46;
        scroll.setContentHeight(content);
        scroll.update();
        if (hasMore && !loading && !tabFailed && scroll.offset() + h > content - 600) loadMore();

        scroll.begin(g);
        int cy = y - scroll.offset();
        drawHeader(g, ix, cy, innerW, mx, my);
        cy += headerH;
        drawTabs(g, ix, cy, innerW, mx, my);
        cy += TABS_H + 6;
        for (int i = 0; i < posts.size(); i++) {
            int tx = ix + (i % cols) * (tile + GRID_GAP);
            int ty = cy + (i / cols) * (tile + GRID_GAP);
            if (ty + tile >= y && ty <= y + h) drawTile(g, posts.get(i), tx, ty, tile, mx, my);
        }
        cy += gridH;
        drawFooter(g, ix, cy, innerW, mx, my);
        scroll.end(g, mx, my);
    }

    // --- Header ---

    private int textX(int x) {
        return x + s.modelW() + 14;
    }

    private int bioLinesWidth(int x, int w) {
        return x + w - textX(x);
    }

    private int headerHeight(int w) {
        int right = 6 + 12 + 12 + 14 + 22 + 6;
        List<CraftShotText.Line> bio = CraftShotText.layout(s.font(), profile.bio, bioLinesWidth(0, w));
        right += bio.size() * CraftShotText.LINE_H + (bio.isEmpty() ? 0 : 6);
        if (profile.mutuals != null && profile.mutuals.count() > 0 && !profile.self) right += 14;
        if (profile.earlier_names != null && !profile.earlier_names.isEmpty()) right += 12;
        if (profile.links != null && !profile.links.isEmpty()) right += 16;
        int left = 6 + s.modelH() + (sizeOf(profile.skins) > 1 ? SKIN_SIZE + 10 : 4);
        return Math.max(left, right) + 8;
    }

    private void drawHeader(Gfx g, int x, int y, int w, int mx, int my) {
        // Model and skin history
        int modelY = y + 6;
        Supplier<SkinData> skin = modelSkin();
        Identifier cape = profile.cape != null ? capeTexture() : null;
        if (modelY >= scroll.y && modelY + s.modelH() <= scroll.y + scroll.h) {
            s.placeModel(x, modelY, skin, () -> cape);
        }
        UiRender.card(g, x, modelY, s.modelW(), s.modelH(), 5, Theme.SURFACE, Theme.BORDER);
        drawSkins(g, x, modelY + s.modelH() + 6, mx, my);

        int tx = textX(x);
        int tw = x + w - tx;
        int cy = y + 6;
        // Name + verified
        Component name = Component.literal(profile.user.username()).withStyle(st -> UiFont.bold(st));
        UiRender.text(g, s.font(), name, tx, cy, Theme.TEXT);
        int after = tx + s.font().width(name) + 4;
        if (profile.verified) {
            Icon.CHECK.draw(g, after, cy, 1, Theme.ACCENT_HOVER);
            after += 12;
        }
        if (profile.follows_you && !profile.self) UiRender.pill(g, s.font(), CraftShotScreen.trs("profile.follows_you"), after, cy - 1, Theme.SURFACE_ACTIVE, Theme.TEXT_SECONDARY);
        cy += 12;

        // Status
        drawStatus(g, tx, cy, tw, mx, my);
        cy += 12;

        // Counts
        int cx = tx;
        cx = count(g, cx, cy, profile.counts != null ? profile.counts.posts() : 0, "profile.posts", null, mx, my);
        cx = count(g, cx, cy, profile.counts != null ? profile.counts.followers() : 0, "profile.followers", "followers", mx, my);
        count(g, cx, cy, profile.counts != null ? profile.counts.following() : 0, "profile.following_count", "following", mx, my);
        cy += 14;

        // Buttons
        drawButtons(g, tx, cy, tw, mx, my);
        cy += 22;

        // Mutuals
        if (profile.mutuals != null && profile.mutuals.count() > 0 && !profile.self) {
            drawMutuals(g, tx, cy, tw, mx, my);
            cy += 14;
        }

        // Bio
        List<CraftShotText.Line> bio = CraftShotText.layout(s.font(), profile.bio, tw);
        if (!bio.isEmpty()) {
            cy += 2;
            cy += CraftShotText.draw(s, g, bio, tx, cy, Theme.TEXT_SECONDARY, 0, mx, my) + 4;
        }

        // Earlier names
        if (profile.earlier_names != null && !profile.earlier_names.isEmpty()) {
            String text = CraftShotScreen.trs("profile.earlier_names", String.join(", ", profile.earlier_names));
            String shown = UiRender.ellipsize(s.font(), text, tw);
            UiRender.text(g, s.font(), shown, tx, cy, Theme.TEXT_MUTED);
            if (!shown.equals(text) && UiRender.inside(mx, my, tx, cy - 1, tw, 10)) s.tooltip(text);
            cy += 12;
        }

        // Links
        if (profile.links != null && !profile.links.isEmpty()) {
            int lx = tx;
            for (CraftShotApi.Link link : profile.links) {
                String label = link.label() != null && !link.label().isBlank() ? link.label() : link.type();
                int lw = s.font().width(label) + 12;
                if (lx + lw > tx + tw) break;
                boolean hovered = UiRender.inside(mx, my, lx, cy, lw, 13);
                UiRender.roundRect(g, lx, cy, lw, 13, 4, hovered ? Theme.SURFACE_ACTIVE : Theme.SURFACE);
                UiRender.text(g, s.font(), label, lx + 6, cy + 3, hovered ? Theme.TEXT : Theme.ACCENT_HOVER);
                if (link.url() != null) {
                    s.hits.add(lx, cy, lw, 13, () -> s.openLink(link.url()));
                    if (hovered) s.tooltip(link.url());
                } else if (link.value() != null) {
                    s.hits.add(lx, cy, lw, 13, () -> s.copy(link.value()));
                    if (hovered) s.tooltip(link.value(), CraftShotScreen.trs("profile.click_copy"));
                }
                lx += lw + 4;
            }
        }
    }

    private Identifier capeTexture() {
        ChatImages.Handle handle = ChatImages.remote(profile.cape, 64);
        return handle.ready() ? handle.texture() : null;
    }

    private Supplier<SkinData> modelSkin() {
        List<CraftShotApi.Skin> skins = profile.skins;
        if (skinIndex >= 0 && skinIndex < sizeOf(skins)) {
            CraftShotApi.Skin skin = skins.get(skinIndex);
            ChatImages.Handle handle = ChatImages.remote(skin.url(), 64);
            if (handle.ready()) {
                SkinData data = new SkinData(handle.texture(), skin.slim());
                return () -> data;
            }
        }
        return SkinManager.getSkin(profile.user.username(), profile.user.uuid());
    }

    private void drawSkins(Gfx g, int x, int y, int mx, int my) {
        List<CraftShotApi.Skin> skins = profile.skins;
        if (sizeOf(skins) < 2) return;
        int perRow = Math.max(1, (s.modelW() + 2) / (SKIN_SIZE + 2));
        int count = Math.min(skins.size(), perRow);
        for (int i = 0; i < count; i++) {
            CraftShotApi.Skin skin = skins.get(i);
            int sx = x + i * (SKIN_SIZE + 2);
            boolean active = i == (skinIndex < 0 ? 0 : skinIndex);
            boolean hovered = UiRender.inside(mx, my, sx, y, SKIN_SIZE, SKIN_SIZE);
            ChatImages.Handle handle = ChatImages.remote(skin.url(), 64);
            if (handle.ready()) UiRender.head(g, handle.texture(), sx, y, SKIN_SIZE, Theme.SURFACE);
            else UiRender.roundRect(g, sx, y, SKIN_SIZE, SKIN_SIZE, 2, Theme.SURFACE);
            if (active || hovered) UiRender.roundBorder(g, sx - 1, y - 1, SKIN_SIZE + 2, SKIN_SIZE + 2, 2, active ? Theme.ACCENT : Theme.BORDER_STRONG);
            if (hovered) s.tooltip(CraftShotScreen.trs(i == 0 ? "profile.skin_current" : "profile.skin_old"));
            int index = i;
            s.hits.add(sx, y, SKIN_SIZE, SKIN_SIZE, () -> {
                UiButton.playClick();
                skinIndex = index == 0 ? -1 : index;
            });
        }
    }

    private void drawStatus(Gfx g, int x, int y, int w, int mx, int my) {
        if (profile.online) {
            UiRender.statusDot(g, x + 3, y + 4, 5, Theme.ONLINE, Theme.WINDOW);
            if (profile.server != null) {
                String text = CraftShotScreen.trs("profile.playing_on", profile.server);
                String block = s.joinBlockReason(profile.server);
                String joinLabel = CraftShotScreen.trs("profile.join");
                int jw = s.font().width(joinLabel) + 10;
                String shown = UiRender.ellipsize(s.font(), text, w - 10 - (block == null ? jw + 6 : 0));
                UiRender.text(g, s.font(), shown, x + 10, y, Theme.TEXT_SECONDARY);
                if (block == null) {
                    int jx = x + 10 + s.font().width(shown) + 6;
                    boolean hovered = UiRender.inside(mx, my, jx, y - 2, jw, 12);
                    UiRender.roundRect(g, jx, y - 2, jw, 12, 3, hovered ? Theme.SUCCESS_HOVER : Theme.SUCCESS);
                    UiRender.text(g, s.font(), joinLabel, jx + 5, y, Theme.TEXT);
                    String server = profile.server;
                    String friend = profile.user.username();
                    s.hits.add(jx, y - 2, jw, 12, () -> s.joinServer(server, friend));
                }
            } else {
                UiRender.text(g, s.font(), CraftShotScreen.trs(profile.in_game ? "profile.in_game" : "profile.online"), x + 10, y, Theme.TEXT_SECONDARY);
            }
        } else {
            UiRender.statusDot(g, x + 3, y + 4, 5, Theme.OFFLINE, Theme.WINDOW);
            String text = profile.last_active_at != null
                    ? CraftShotScreen.trs("profile.last_active", CraftShotScreen.ago(profile.last_active_at))
                    : CraftShotScreen.trs("profile.joined", CraftShotScreen.date(profile.joined_at));
            UiRender.text(g, s.font(), UiRender.ellipsize(s.font(), text, w - 10), x + 10, y, Theme.TEXT_MUTED);
        }
    }

    private int count(Gfx g, int x, int y, int value, String key, String list, int mx, int my) {
        String number = CraftShotScreen.compact(value);
        String label = CraftShotScreen.trs(key);
        int nw = s.font().width(Component.literal(number).withStyle(st -> UiFont.bold(st)));
        int w = nw + 3 + s.font().width(label);
        boolean hovered = list != null && UiRender.inside(mx, my, x, y - 1, w, 10);
        UiRender.text(g, s.font(), Component.literal(number).withStyle(st -> UiFont.bold(st)), x, y, Theme.TEXT);
        UiRender.text(g, s.font(), label, x + nw + 3, y, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
        if (list != null) {
            String title = CraftShotScreen.trs("people." + list, profile.user.username());
            s.hits.add(x, y - 1, w, 10, () -> s.showPeople(title, () -> CraftShotApi.people(username, list)));
        }
        return x + w + 12;
    }

    private void drawButtons(Gfx g, int x, int y, int w, int mx, int my) {
        int bx = x;
        if (profile.self) {
            bx = button(g, bx, y, CraftShotScreen.tr("profile.edit_bio"), Icon.PENCIL, false, mx, my, this::editBio);
            bx = button(g, bx, y, CraftShotScreen.tr("profile.edit_website"), Icon.WORLD, false, mx, my, () -> s.openLink(profile.profile_url));
        } else {
            boolean following = profile.following;
            bx = button(g, bx, y, CraftShotScreen.tr(following ? "profile.following" : "profile.follow"),
                    following ? Icon.CHECK : Icon.USER_ADD, !following, mx, my, this::toggleFollow);
            if (s.isFriend(profile.user.id())) {
                bx = button(g, bx, y, CraftShotScreen.tr("profile.message"), Icon.CHAT, false, mx, my, () -> s.message(profile.user));
            }
        }
        // More
        boolean hovered = UiRender.inside(mx, my, bx, y, 18, 16);
        UiRender.card(g, bx, y, 18, 16, 3, hovered ? Theme.SURFACE_ACTIVE : Theme.SURFACE, Theme.BORDER_STRONG);
        Icon.MORE.drawCentered(g, bx + 9, y + 8, 1, hovered ? Theme.TEXT : Theme.TEXT_SECONDARY);
        s.hits.add(bx, y, 18, 16, (px, py) -> moreMenu(px, py), (px, py) -> moreMenu(px, py));
    }

    private int button(Gfx g, int x, int y, Component label, Icon icon, boolean primary, int mx, int my, Runnable action) {
        int w = UiButton.widthFor(s.font(), label, icon);
        boolean hovered = UiRender.inside(mx, my, x, y, w, 16);
        int bg = primary ? (hovered ? Theme.ACCENT_HOVER : Theme.ACCENT) : (hovered ? Theme.SURFACE_ACTIVE : Theme.SURFACE);
        UiRender.card(g, x, y, w, 16, 3, bg, primary ? 0 : Theme.BORDER_STRONG);
        int fg = primary ? Theme.TEXT_ON_ACCENT : Theme.TEXT;
        int textW = s.font().width(label);
        int contentW = textW + (icon != null ? icon.width + 4 : 0);
        int cx = x + (w - contentW) / 2;
        if (icon != null) {
            icon.draw(g, cx, y + 8 - icon.height / 2, 1, fg);
            cx += icon.width + 4;
        }
        UiRender.text(g, s.font(), label, cx, y + 4, fg);
        s.hits.add(x, y, w, 16, () -> {
            UiButton.playClick();
            action.run();
        });
        return x + w + 4;
    }

    private void moreMenu(int px, int py) {
        ContextMenu menu = new ContextMenu().header(profile.user.username());
        menu.add(CraftShotScreen.trs("menu.copy_link"), Icon.COPY, () -> s.copy(profile.profile_url));
        menu.add(CraftShotScreen.trs("menu.open_browser"), Icon.WORLD, () -> s.openLink(profile.profile_url));
        menu.add(Component.translatable("screen.craftproxy.social.menu.copy_name").getString(), Icon.COPY, () -> s.copy(profile.user.username()));
        if (!profile.self) {
            menu.add(CraftShotScreen.trs("people.mutuals_menu"), Icon.GROUP, () -> s.showPeople(CraftShotScreen.trs("people.mutuals", profile.user.username()),
                    () -> CraftShotApi.people(username, "mutuals")));
            menu.separator();
            menu.danger(CraftShotScreen.trs("menu.report"), Icon.FLAG, () -> s.report("profile", profile.user.username(), CraftShotScreen.trs("report.profile")));
        }
        s.menu(menu, px, py);
    }

    private void drawMutuals(Gfx g, int x, int y, int w, int mx, int my) {
        List<User> users = profile.mutuals.users() != null ? profile.mutuals.users() : List.of();
        int hx = x;
        for (int i = 0; i < Math.min(3, users.size()); i++) {
            User user = users.get(i);
            UiRender.head(g, SkinManager.getSkin(user.username(), user.uuid()).get().texture(), hx, y - 1, 10, Theme.WINDOW);
            hx += 8;
        }
        if (!users.isEmpty()) hx += 6;
        String first = users.isEmpty() ? "" : users.get(0).username();
        int others = profile.mutuals.count() - (users.isEmpty() ? 0 : 1);
        String text = others > 0 ? CraftShotScreen.trs("profile.mutuals_many", first, others) : CraftShotScreen.trs("profile.mutuals_one", first);
        String shown = UiRender.ellipsize(s.font(), text, x + w - hx);
        boolean hovered = UiRender.inside(mx, my, x, y - 1, hx - x + s.font().width(shown), 10);
        UiRender.text(g, s.font(), shown, hx, y, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
        s.hits.add(x, y - 1, hx - x + s.font().width(shown), 10, () -> s.showPeople(CraftShotScreen.trs("people.mutuals", profile.user.username()),
                () -> CraftShotApi.people(username, "mutuals")));
    }

    private void toggleFollow() {
        boolean want = !profile.following;
        s.run("follow:" + username, () -> CraftShotApi.follow(username, want), result -> {
            profile.following = result.following();
            if (profile.counts != null) profile.counts = new CraftShotApi.Counts(result.followers(), profile.counts.following(), profile.counts.posts());
        });
    }

    private void editBio() {
        s.prompt(CraftShotScreen.tr("profile.bio_title"), profile.bio, 160, value -> s.run("bio", () -> CraftShotApi.setBio(value), bio -> {
            profile.bio = bio;
            s.notice(CraftShotScreen.tr("profile.bio_saved"), Icon.CHECK, Theme.SUCCESS);
        }));
    }

    // --- Tabs and grid ---

    private void drawTabs(Gfx g, int x, int y, int w, int mx, int my) {
        List<Integer> visible = new ArrayList<>();
        visible.add(0);
        if (profile.likes_visible || profile.self) visible.add(1);
        if (profile.self) visible.add(2);
        if (!visible.contains(tab)) tab = 0;
        int tabW = Math.min(110, w / visible.size());
        int tx = x + (w - tabW * visible.size()) / 2;
        UiRender.divider(g, x, x + w, y, Theme.DIVIDER);
        for (int index : visible) {
            boolean active = index == tab;
            boolean hovered = UiRender.inside(mx, my, tx, y, tabW, TABS_H);
            String label = CraftShotScreen.trs("profile.tab." + TABS[index]);
            UiRender.textCentered(g, s.font(), label, tx + tabW / 2, y + 8, active ? Theme.TEXT : hovered ? Theme.TEXT_SECONDARY : Theme.TEXT_MUTED);
            if (active) UiRender.roundRect(g, tx + tabW / 2 - 16, y + 1, 32, 2, 1, Theme.ACCENT);
            s.hits.add(tx, y, tabW, TABS_H, () -> {
                if (tab == index) return;
                UiButton.playClick();
                tab = index;
                reloadTab();
            });
            tx += tabW;
        }
    }

    private void drawTile(Gfx g, Post post, int x, int y, int size, int mx, int my) {
        boolean hovered = UiRender.inside(mx, my, x, y, size, size);
        if (!post.images().isEmpty()) {
            CraftShotApi.Image image = post.images().get(0);
            ChatImages.Handle handle = ChatImages.remote(image.thumb(), Math.min(ChatImages.MAX_SIDE, size * s.guiScale() * 2));
            UiRender.fill(g, x, y, x + size, y + size, 0xFF0A0A0A);
            if (handle.ready()) UiRender.imageCover(g, handle.texture(), handle.width(), handle.height(), x, y, size, size);
            else UiRender.spinner(g, x + size / 2, y + size / 2, Theme.TEXT_MUTED);
            if (post.images().size() > 1) Icon.GRID.draw(g, x + size - 12, y + 4, 1, Theme.TEXT);
        } else {
            UiRender.fill(g, x, y, x + size, y + size, Theme.SURFACE);
            List<CraftShotText.Line> lines = CraftShotText.layout(s.font(), post.text, size - 12);
            int max = Math.max(1, (size - 12) / CraftShotText.LINE_H);
            CraftShotText.draw(s, g, lines, x + 6, y + 6, Theme.TEXT_SECONDARY, max, -10000, -10000);
        }
        UiRender.roundCorners(g, x, y, size, size, 4, Theme.WINDOW);
        if (hovered) {
            UiRender.fill(g, x, y, x + size, y + size, 0x50000000);
            String likes = CraftShotScreen.compact(post.likes);
            String comments = CraftShotScreen.compact(post.comments);
            int total = Icon.HEART_FILLED.width + 3 + s.font().width(likes) + 10 + Icon.CHAT.width + 3 + s.font().width(comments);
            int sx = x + (size - total) / 2;
            int sy = y + size / 2 - 4;
            Icon.HEART_FILLED.draw(g, sx, sy, 1, Theme.TEXT);
            sx += Icon.HEART_FILLED.width + 3;
            UiRender.text(g, s.font(), likes, sx, sy, Theme.TEXT);
            sx += s.font().width(likes) + 10;
            Icon.CHAT.draw(g, sx, sy, 1, Theme.TEXT);
            sx += Icon.CHAT.width + 3;
            UiRender.text(g, s.font(), comments, sx, sy, Theme.TEXT);
        }
        s.hits.add(x, y, size, size, (px, py) -> s.showPost(post.guid, post), (px, py) -> s.openPostMenu(post, px, py));
    }

    private void drawFooter(Gfx g, int x, int y, int w, int mx, int my) {
        if (loading) {
            UiRender.spinner(g, x + w / 2, y + 16, Theme.TEXT_MUTED);
        } else if (tabFailed) {
            String text = CraftShotScreen.trs("error.load_retry");
            int tw = s.font().width(text);
            UiRender.textCentered(g, s.font(), text, x + w / 2, y + 11, Theme.ACCENT_HOVER);
            s.hits.add(x + (w - tw) / 2 - 4, y + 8, tw + 8, 14, this::loadMore);
        } else if (tabHidden) {
            s.drawEmpty(g, CraftShotScreen.trs("profile.likes_hidden"), x, y + 14, w);
        } else if (posts.isEmpty()) {
            s.drawEmpty(g, CraftShotScreen.trs("profile.empty." + TABS[tab].toLowerCase(Locale.ROOT)), x, y + 14, w);
        }
    }
}
