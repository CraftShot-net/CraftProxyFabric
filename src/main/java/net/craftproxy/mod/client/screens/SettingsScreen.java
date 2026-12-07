package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.screenshots.ScreenshotUploads;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Locale;

/**
 * CraftProxy settings: category sidebar on the left, a scrollable list of toggle cards on the right.
 * Changes apply and save immediately; closing returns to the screen it was opened from.
 */
public class SettingsScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.settings.";

    private enum Category {
        PRIVACY("privacy", Icon.LOCK, Toggle.APPEAR_OFFLINE, Toggle.SHOW_MY_BADGE, Toggle.DISCORD_PRESENCE, Toggle.DISCORD_SHOW_SERVER, Toggle.WORLD_GROUPS, Toggle.CRAFTSHOT_TELEMETRY),
        NOTIFICATIONS("notifications", Icon.BELL, Toggle.MESSAGE_TOASTS, Toggle.WORLD_INVITE_TOASTS, Toggle.CRAFTSHOT_TOASTS, Toggle.DESKTOP_NOTIFICATIONS, Toggle.TASKBAR_BADGE),
        COSMETICS("cosmetics", Icon.CAPE, Toggle.SHOW_OWN_CAPE, Toggle.SHOW_OWN_NAMETAG, Toggle.SHOW_OTHER_CAPES, Toggle.SHOW_OTHER_BADGES),
        SCREENSHOTS("screenshots", Icon.CAMERA, Toggle.SCREENSHOT_MANAGER_LINK, Toggle.SCREENSHOT_UPLOAD),
        INTERFACE("interface", Icon.GRID, Toggle.MENU_BUTTONS, Toggle.COMPACT_MENU_BUTTONS),
        UPDATES("updates", Icon.RESET, Toggle.AUTO_UPDATE);

        final String key;
        final Icon icon;
        final Toggle[] toggles;

        Category(String key, Icon icon, Toggle... toggles) {
            this.key = key;
            this.icon = icon;
            this.toggles = toggles;
        }
    }

    private static final int CATEGORY_H = 22;
    private static final int ROW_GAP = 6;
    private static final int SWITCH_W = 22;
    private static final int SWITCH_H = 12;

    private final Screen parent;

    // --- Layout ---
    private int wx, wy, ww, wh;
    private int headerBottom;
    private int catW;
    private int contentX, contentY, contentW, contentH;

    // --- State ---
    private Category activeCategory = Category.PRIVACY;

    // --- Widgets ---
    private UiButton closeButton;
    private final ScrollArea scroll = new ScrollArea();
    private final Hits hits = new Hits();
    private final Anim.Group<String> hover = new Anim.Group<>();
    private final Anim.Group<Toggle> switches = new Anim.Group<>();
    private final Anim categoryIndicator = new Anim();

    public SettingsScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    /** Opens the settings on top of the current screen; closing returns there. */
    public static void open() {
        ClientCompat.setScreen(new SettingsScreen(ClientCompat.currentScreen()));
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    private static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    private static String modVersion() {
        return FabricLoader.getInstance().getModContainer(CraftProxy.MOD_ID)
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("?");
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================

    @Override
    protected void init() {
        super.init();
        this.ww = Math.min(520, this.width - 16);
        this.wh = Math.min(320, this.height - 16);
        this.wx = (this.width - ww) / 2;
        this.wy = (this.height - wh) / 2;
        this.headerBottom = wy + Theme.HEADER_HEIGHT;

        this.catW = ww < 400 ? 100 : 128;
        this.contentX = wx + catW + 12;
        this.contentY = headerBottom + 10;
        this.contentW = wx + ww - 12 - contentX;
        this.contentH = wy + wh - 10 - contentY;

        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, this::onClose)
                .bounds(wx + ww - 24, wy + 6, 18, 18);
    }

    @Override
    public void onClose() {
        ClientCompat.setScreen(parent);
    }

    @Override
    protected boolean onEscape() {
        onClose();
        return true;
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    @Override
    protected int noticeY() {
        int below = wy + wh + 16;
        return below + 9 < this.height ? below : wy + wh - 24;
    }

    @Override
    protected void drawBackdrop(Gfx g, int mx, int my) {
        hits.clear();
        drawWindow(g, wx, wy, ww, wh);
        drawHeader(g, mx, my);
        drawCategories(g, mx, my);
        drawContent(g, mx, my);
    }

    private void drawHeader(Gfx g, int mx, int my) {
        Icon.GEAR.draw(g, wx + 11, wy + 8, 2, Theme.TEXT);
        Component title = tr("header").withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, wx + 32, wy + 11, Theme.TEXT);
        boolean connected = MCTunnelClient.apiToken != null;
        String summary = trs(connected ? "summary.connected" : "summary.not_connected", modVersion());
        int sx = wx + 32 + this.font.width(title) + 8;
        UiRender.roundRect(g, sx, wy + 13, 3, 3, 1, connected ? Theme.ONLINE : Theme.OFFLINE);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, summary, closeButton.x - sx - 16), sx + 7, wy + 11, Theme.TEXT_MUTED);
        drawButton(g, closeButton, mx, my);
        UiRender.divider(g, wx + 1, wx + ww - 1, headerBottom - 1, Theme.BORDER);
    }

    private void drawCategories(Gfx g, int mx, int my) {
        int top = headerBottom;
        int bottom = wy + wh - 1;
        UiRender.roundRect(g, wx + 1, top, catW - 1, bottom - top, 5, Theme.SIDEBAR);
        UiRender.fill(g, wx + 1, top, wx + catW, top + 6, Theme.SIDEBAR);
        UiRender.fill(g, wx + catW - 6, top, wx + catW, bottom, Theme.SIDEBAR);
        UiRender.fill(g, wx + catW, top, wx + catW + 1, bottom, Theme.BORDER);

        UiRender.text(g, this.font, trs("categories").toUpperCase(Locale.ROOT), wx + 10, top + 10, Theme.TEXT_MUTED);

        int x = wx + 6;
        int w = catW - 12;
        int listTop = top + 24;
        Category[] categories = Category.values();

        for (int i = 0; i < categories.length; i++) {
            int y = listTop + i * CATEGORY_H;
            boolean active = categories[i] == activeCategory;
            float t = hover.update("cat:" + categories[i].key, !active && UiRender.inside(mx, my, x, y, w, CATEGORY_H - 2));
            if (t > 0.01F) UiRender.roundRect(g, x, y, w, CATEGORY_H - 2, 4, Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t));
        }

        // Selection highlight slides between categories.
        float indicator = categoryIndicator.update(activeCategory.ordinal(), 18.0F);
        int iy = listTop + Math.round(indicator * CATEGORY_H);
        UiRender.roundRect(g, x, iy, w, CATEGORY_H - 2, 4, Theme.SURFACE_ACTIVE);
        UiRender.roundRect(g, x, iy + 5, 2, CATEGORY_H - 12, 1, Theme.ACCENT);

        for (int i = 0; i < categories.length; i++) {
            Category category = categories[i];
            int y = listTop + i * CATEGORY_H;
            boolean active = category == activeCategory;
            category.icon.drawCentered(g, x + 11, y + (CATEGORY_H - 2) / 2, 1, active ? Theme.ACCENT_HOVER : Theme.TEXT_MUTED);
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, trs("category." + category.key), w - 28), x + 21, y + 6, active ? Theme.TEXT : Theme.TEXT_SECONDARY);
            hits.add(x, y, w, CATEGORY_H - 2, () -> {
                if (category != activeCategory) {
                    UiButton.playClick();
                    activeCategory = category;
                    scroll.scrollToTop();
                }
            });
        }

        // Legal pages, like other mods with online services: CraftProxy's imprint and privacy policy, and CraftShot's for
        // friends, chat, screenshots and in-game CraftShot
        String craftProxy = Endpoints.craftProxyWebsite();
        String[][] links = {
                {trs("legal.imprint"), craftProxy + "/imprint"},
                {trs("legal.privacy_craftproxy"), craftProxy + "/privacy-policy"},
                {trs("legal.privacy_craftshot"), Endpoints.craftShot() + "/privacy-policy?lang=" + CraftShotApi.language()},
        };
        int ly = bottom - 16 - links.length * 11;
        for (String[] link : links) {
            String label = UiRender.ellipsize(this.font, link[0], catW - 16);
            int lw = this.font.width(label);
            boolean hovered = UiRender.inside(mx, my, wx + 9, ly - 1, lw + 2, 10);
            UiRender.text(g, this.font, label, wx + 10, ly, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
            if (hovered) {
                UiRender.fill(g, wx + 10, ly + 9, wx + 10 + lw, ly + 10, Theme.TEXT);
                showTooltip(link[1]);
            }
            String url = link[1];
            hits.add(wx + 9, ly - 1, lw + 2, 10, () -> {
                UiButton.playClick();
                ClientCompat.openLink(this, url);
            });
            ly += 11;
        }
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, "CraftProxy " + modVersion(), catW - 16), wx + 10, bottom - 14, Theme.withAlpha(Theme.TEXT_MUTED, 0xA0));
    }

    private void drawContent(Gfx g, int mx, int my) {
        Component title = tr("category." + activeCategory.key).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, contentX + 2, contentY + 2, Theme.TEXT);

        int top = contentY + 18;
        scroll.setBounds(contentX, top, contentW, contentY + contentH - top);

        int rowW = contentW - 6;
        int textW = rowW - 20 - SWITCH_W - 12;
        int total = 0;
        for (Toggle toggle : activeCategory.toggles) total += rowHeight(toggle, textW) + ROW_GAP;
        scroll.setContentHeight(Math.max(0, total - ROW_GAP + 2));
        scroll.update();

        scroll.begin(g);
        hits.clip(scroll.x, scroll.y, scroll.w, scroll.h);
        boolean inList = scroll.contains(mx, my);
        int y = top + 1 - scroll.offset();
        for (Toggle toggle : activeCategory.toggles) {
            int h = rowHeight(toggle, textW);
            if (y + h >= top && y <= top + scroll.h) {
                drawRow(g, toggle, contentX, y, rowW, h, textW, inList && UiRender.inside(mx, my, contentX, y, rowW, h));
            }
            y += h + ROW_GAP;
        }
        hits.clearClip();
        scroll.end(g, mx, my);
    }

    private List<FormattedCharSequence> description(Toggle toggle, int textW) {
        return this.font.split(tr("option." + toggle.key + ".description"), textW);
    }

    private int rowHeight(Toggle toggle, int textW) {
        return 10 + 10 + description(toggle, textW).size() * 10 + 6;
    }

    /** Settings that only matter while another one is on. */
    private static boolean isAvailable(Toggle toggle) {
        if (toggle == Toggle.DISCORD_SHOW_SERVER) return ClientSettings.get(Toggle.DISCORD_PRESENCE);
        if (toggle == Toggle.SHOW_MY_BADGE) return !ClientSettings.get(Toggle.APPEAR_OFFLINE);
        if (toggle == Toggle.COMPACT_MENU_BUTTONS) return ClientSettings.get(Toggle.MENU_BUTTONS);
        if (toggle == Toggle.SCREENSHOT_UPLOAD) return !ScreenshotUploads.craftShotModInstalled();
        return true;
    }

    private void drawRow(Gfx g, Toggle toggle, int x, int y, int w, int h, int textW, boolean hovered) {
        boolean available = isAvailable(toggle);
        boolean on = ClientSettings.get(toggle);
        float t = hover.update("row:" + toggle.key, hovered && available);

        UiRender.card(g, x, y, w, h, 5, Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t), Theme.mix(Theme.BORDER, Theme.BORDER_STRONG, t));

        int titleColor = available ? Theme.TEXT : Theme.TEXT_MUTED;
        int descColor = available ? Theme.TEXT_SECONDARY : Theme.withAlpha(Theme.TEXT_MUTED, 0xA0);
        UiRender.text(g, this.font, tr("option." + toggle.key).withStyle(s -> s.withBold(true)), x + 10, y + 9, titleColor);
        int ly = y + 21;
        for (FormattedCharSequence line : description(toggle, textW)) {
            UiRender.text(g, this.font, line, x + 10, ly, descColor);
            ly += 10;
        }

        // Switch: track fills with the accent color while the knob slides right.
        float s = switches.update(toggle, on);
        int sx = x + w - 10 - SWITCH_W;
        int sy = y + (h - SWITCH_H) / 2;
        int track = Theme.mix(Theme.BORDER_STRONG, available ? Theme.ACCENT : Theme.ACCENT_DIM, s);
        if (available && t > 0.01F) track = Theme.shade(track, 0.12F * t);
        UiRender.roundRect(g, sx, sy, SWITCH_W, SWITCH_H, SWITCH_H / 2, track);
        int knob = SWITCH_H - 4;
        int kx = sx + 2 + Math.round(s * (SWITCH_W - 4 - knob));
        UiRender.roundRect(g, kx, sy + 2, knob, knob, knob / 2, available ? Theme.TEXT_ON_ACCENT : Theme.TEXT_MUTED);

        if (available) {
            hits.add(x, y, w, h, () -> {
                UiButton.playClick();
                ClientSettings.set(toggle, !ClientSettings.get(toggle));
            });
        } else {
            if (hovered) showTooltip(trs("option." + toggle.key + ".unavailable"));
        }
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        if (scroll.mouseClicked(mx, my)) return true;
        if (closeButton.click(mx, my)) return true;
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        return scroll.mouseDragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        scroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        return scroll.scroll(mx, my, amount);
    }
}
