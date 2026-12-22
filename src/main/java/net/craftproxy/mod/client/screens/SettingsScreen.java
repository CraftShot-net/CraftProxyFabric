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
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.voice.MicCapture;
import net.craftproxy.mod.client.voice.Microphones;
import net.craftproxy.mod.client.voice.VoicePlayer;
import net.craftproxy.mod.client.voice.VoiceSettings;
import net.craftproxy.mod.client.voice.Wav;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.util.ArrayList;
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
        NOTIFICATIONS("notifications", Icon.BELL, Toggle.MESSAGE_TOASTS, Toggle.WORLD_INVITE_TOASTS, Toggle.FRIEND_STATUS_TOASTS, Toggle.FRIEND_SERVER_TOASTS, Toggle.CRAFTSHOT_TOASTS, Toggle.DESKTOP_NOTIFICATIONS, Toggle.TASKBAR_BADGE),
        COSMETICS("cosmetics", Icon.CAPE, Toggle.SHOW_OWN_CAPE, Toggle.SHOW_OWN_NAMETAG, Toggle.SHOW_OTHER_CAPES, Toggle.SHOW_OTHER_BADGES),
        SCREENSHOTS("screenshots", Icon.CAMERA, Toggle.SCREENSHOT_MANAGER_LINK, Toggle.SCREENSHOT_UPLOAD),
        INTERFACE("interface", Icon.GRID, Toggle.MENU_BUTTONS, Toggle.COMPACT_MENU_BUTTONS, Toggle.CALL_OVERLAY),
        /** No toggles: microphone choice and test, drawn by {@link #drawVoiceContent}. */
        VOICE("voice", Icon.MIC),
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

    /** Voice settings the search finds; each is a card in {@link #drawVoiceContent}. */
    private static final String[] VOICE_SECTIONS = {"input", "test", "activation", "output"};

    /** A search hit: a toggle, or one of the {@link #VOICE_SECTIONS}. */
    private record Result(Category category, Toggle toggle, String voiceSection) {
        String titleKey() {
            return toggle != null ? "option." + toggle.key : "voice." + voiceSection;
        }

        Object target() {
            return toggle != null ? toggle : voiceSection;
        }
    }

    private static final int CATEGORY_H = 22;
    private static final int LEGAL_LINKS = 3;
    private static final int ROW_GAP = 6;
    private static final int SWITCH_W = 22;
    private static final int SWITCH_H = 12;
    private static final int SEARCH_H = 18;
    private static final long FLASH_MS = 1500;

    private final Screen parent;

    // --- Layout ---
    private int wx, wy, ww, wh;
    private int headerBottom;
    private int catW;
    private int contentX, contentY, contentW, contentH;

    // --- State ---
    private Category activeCategory = Category.PRIVACY;

    /** Setting a clicked search result jumps to: scrolled into view once its category is drawn. */
    private Object jumpTarget;
    /** Setting that briefly lights up after the jump, and since when. */
    private Object flashTarget;
    private long flashAt;

    // --- Widgets ---
    private UiTextField searchField;
    private UiButton clearSearchButton;
    private UiButton closeButton;
    private final ScrollArea scroll = new ScrollArea();
    private final Hits hits = new Hits();
    private final Anim.Group<String> hover = new Anim.Group<>();
    private final Anim.Group<Toggle> switches = new Anim.Group<>();
    private final Anim categoryIndicator = new Anim();

    // --- Voice ---
    private static final int TEST_MS = 5000;
    private static final String TEST_KEY = "craftproxy:mic-test";
    private static final int DEVICE_ROW_H = 20;
    /** Capture devices; {@code null} stands for the system default. */
    private final List<String> devices = new ArrayList<>();
    private MicCapture testCapture;
    /** Threshold slider: where it was drawn, and whether the mouse drags it. */
    private int gateX, gateW;
    private boolean gateDrag;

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

        // Search at the top of the sidebar; the clear button sits inside the field's right end.
        String search = searchField != null ? searchField.getValue() : "";
        searchField = new UiTextField(this.font, 40, tr("search.hint"), Icon.SEARCH);
        searchField.setValue(search);
        searchField.box.setResponder(value -> {
            scroll.scrollToTop();
            if (!value.isBlank() && activeCategory == Category.VOICE) stopTest();
        });
        int fx = wx + 6, fy = headerBottom + 8, fw = catW - 12;
        searchField.setBounds(fx, fy, fw, SEARCH_H);
        searchField.box.setWidth(Math.max(10, searchField.box.getWidth() - 14));
        this.addRenderableWidget(searchField.box);
        clearSearchButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("search.clear"), this::clearSearch)
                .bounds(fx + fw - 17, fy + 2, 14, 14);
    }

    private String query() {
        return searchField == null ? "" : searchField.getValue().trim();
    }

    private boolean searching() {
        return !query().isEmpty();
    }

    private void clearSearch() {
        searchField.setValue("");
        this.setFocused(searchField.box);
    }

    private void selectCategory(Category category) {
        if (category == activeCategory) return;
        if (activeCategory == Category.VOICE) stopTest();
        activeCategory = category;
        if (category == Category.VOICE) refreshDevices();
        scroll.scrollToTop();
    }

    @Override
    public void onClose() {
        ClientCompat.setScreen(parent);
    }

    @Override
    public void removed() {
        super.removed();
        stopTest();
    }

    @Override
    protected boolean onEscape() {
        // Escape first clears a search, then closes.
        if (searching()) {
            searchField.setValue("");
            return true;
        }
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

        searchField.draw(g, mx, my);
        clearSearchButton.visible = !searchField.getValue().isEmpty();
        if (clearSearchButton.visible) drawButton(g, clearSearchButton, mx, my);

        int x = wx + 6;
        int w = catW - 12;
        Category[] categories = Category.values();
        // Small windows and large GUI scales: drop the heading and move the categories closer together,
        // so they never run into the legal links below.
        int legalTop = bottom - 16 - LEGAL_LINKS * 11;
        int listTop = top + 48;
        boolean compact = listTop + categories.length * CATEGORY_H > legalTop - 4;
        if (compact) listTop = top + 32;
        else UiRender.text(g, this.font, trs("categories").toUpperCase(Locale.ROOT), wx + 10, top + 34, Theme.TEXT_MUTED);
        int step = Math.max(12, Math.min(CATEGORY_H, (legalTop - 4 - listTop) / categories.length));
        int rowH = step - (step < CATEGORY_H ? 1 : 2);
        // While searching the results span every category, so none is marked as selected.
        boolean searching = searching();

        for (int i = 0; i < categories.length; i++) {
            int y = listTop + i * step;
            boolean active = !searching && categories[i] == activeCategory;
            float t = hover.update("cat:" + categories[i].key, !active && UiRender.inside(mx, my, x, y, w, rowH));
            if (t > 0.01F) UiRender.roundRect(g, x, y, w, rowH, 4, Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t));
        }

        // Selection highlight slides between categories.
        float indicator = categoryIndicator.update(activeCategory.ordinal(), 18.0F);
        if (!searching) {
            int iy = listTop + Math.round(indicator * step);
            UiRender.roundRect(g, x, iy, w, rowH, 4, Theme.SURFACE_ACTIVE);
            UiRender.roundRect(g, x, iy + rowH / 4, 2, rowH - rowH / 4 * 2, 1, Theme.ACCENT);
        }

        for (int i = 0; i < categories.length; i++) {
            Category category = categories[i];
            int y = listTop + i * step;
            boolean active = !searching && category == activeCategory;
            category.icon.drawCentered(g, x + 11, y + rowH / 2, 1, active ? Theme.ACCENT_HOVER : Theme.TEXT_MUTED);
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, trs("category." + category.key), w - 28), x + 21, y + (rowH - 8) / 2, active ? Theme.TEXT : Theme.TEXT_SECONDARY);
            hits.add(x, y, w, rowH, () -> {
                if (category != activeCategory || searching()) {
                    UiButton.playClick();
                    searchField.setValue("");
                    selectCategory(category);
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
        int ly = legalTop;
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
        if (searching()) {
            drawSearchResults(g, mx, my);
            return;
        }
        Component title = tr("category." + activeCategory.key).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, contentX + 2, contentY + 2, Theme.TEXT);
        if (activeCategory == Category.VOICE) {
            drawVoiceContent(g, mx, my);
            return;
        }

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
            jumpIfTarget(toggle, y - (top + 1 - scroll.offset()), h);
            if (y + h >= top && y <= top + scroll.h) {
                drawRow(g, toggle, contentX, y, rowW, h, textW, inList && UiRender.inside(mx, my, contentX, y, rowW, h));
            }
            y += h + ROW_GAP;
        }
        hits.clearClip();
        scroll.end(g, mx, my);
    }

    // --- Jumping to a setting from the search ---

    /** Scrolls the jump target into the middle of the view once its card is laid out at {@code contentTop}. */
    private void jumpIfTarget(Object setting, int contentTop, int height) {
        if (jumpTarget == null || !jumpTarget.equals(setting)) return;
        jumpTarget = null;
        scroll.center(contentTop, height);
        flashTarget = setting;
        flashAt = System.currentTimeMillis();
    }

    /** 1 right after jumping to {@code setting}, fading to 0. */
    private float flash(Object setting) {
        if (flashTarget == null || !flashTarget.equals(setting)) return 0.0F;
        float t = 1.0F - (System.currentTimeMillis() - flashAt) / (float) FLASH_MS;
        if (t <= 0.0F) {
            flashTarget = null;
            return 0.0F;
        }
        return t;
    }

    /** Accent frame over a card that was just jumped to. */
    private void drawFlash(Gfx g, Object setting, int x, int y, int w, int h) {
        float f = flash(setting);
        if (f > 0.0F) UiRender.roundBorder(g, x, y, w, h, 5, Theme.withAlpha(Theme.ACCENT, Math.round(0xFF * f)));
    }

    // --- Search ---

    /** Every setting whose name, description or category contains all words of the query. */
    private List<Result> searchResults(List<String> terms) {
        List<Result> results = new ArrayList<>();
        for (Category category : Category.values()) {
            if (category == Category.VOICE) {
                for (String section : VOICE_SECTIONS) addIfMatch(results, new Result(category, null, section), terms);
            }
            for (Toggle toggle : category.toggles) addIfMatch(results, new Result(category, toggle, null), terms);
        }
        return results;
    }

    private static void addIfMatch(List<Result> results, Result result, List<String> terms) {
        String haystack = (trs(result.titleKey()) + "\n" + trs(result.titleKey() + ".description") + "\n"
                + trs("category." + result.category.key)).toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!haystack.contains(term)) return;
        }
        results.add(result);
    }

    private static List<String> terms(String query) {
        List<String> terms = new ArrayList<>();
        for (String word : query.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!word.isEmpty()) terms.add(word);
        }
        return terms;
    }

    /** {@code text} with every occurrence of a search term in the accent color and underlined. */
    private static MutableComponent highlighted(String text, List<String> terms) {
        String lower = text.toLowerCase(Locale.ROOT);
        // Lower-casing changed the length (rare characters): the indices would not line up, so no highlight.
        if (lower.length() != text.length()) return Component.literal(text);
        boolean[] marked = new boolean[text.length()];
        for (String term : terms) {
            for (int at = lower.indexOf(term); at >= 0; at = lower.indexOf(term, at + 1)) {
                for (int i = at; i < at + term.length(); i++) marked[i] = true;
            }
        }
        MutableComponent out = Component.empty();
        int start = 0;
        for (int i = 1; i <= text.length(); i++) {
            if (i == text.length() || marked[i] != marked[start]) {
                MutableComponent part = Component.literal(text.substring(start, i));
                if (marked[start]) {
                    part.withStyle(s -> s.withColor(TextColor.fromRgb(Theme.ACCENT_HOVER & 0xFFFFFF)).withUnderlined(true));
                }
                out.append(part);
                start = i;
            }
        }
        return out;
    }

    private void drawSearchResults(Gfx g, int mx, int my) {
        List<String> terms = terms(query());
        List<Result> results = searchResults(terms);
        Component title = tr("search.results", results.size()).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, contentX + 2, contentY + 2, Theme.TEXT);

        int top = contentY + 18;
        scroll.setBounds(contentX, top, contentW, contentY + contentH - top);
        if (results.isEmpty()) {
            List<FormattedCharSequence> lines = this.font.split(tr("search.none", query()), contentW - 20);
            int ty = top + 20;
            for (FormattedCharSequence line : lines) {
                UiRender.text(g, this.font, line, contentX + (contentW - this.font.width(line)) / 2, ty, Theme.TEXT_MUTED);
                ty += 10;
            }
            return;
        }

        int rowW = contentW - 6;
        int textW = rowW - 20 - SWITCH_W - 12;
        List<List<FormattedCharSequence>> descriptions = new ArrayList<>();
        int total = 0;
        for (Result result : results) {
            List<FormattedCharSequence> lines = this.font.split(highlighted(trs(result.titleKey() + ".description"), terms), textW);
            descriptions.add(lines);
            total += searchRowHeight(lines) + ROW_GAP;
        }
        scroll.setContentHeight(Math.max(0, total - ROW_GAP + 2));
        scroll.update();

        scroll.begin(g);
        hits.clip(scroll.x, scroll.y, scroll.w, scroll.h);
        boolean inList = scroll.contains(mx, my);
        int y = top + 1 - scroll.offset();
        for (int i = 0; i < results.size(); i++) {
            Result result = results.get(i);
            List<FormattedCharSequence> lines = descriptions.get(i);
            int h = searchRowHeight(lines);
            if (y + h >= top && y <= top + scroll.h) {
                drawSearchRow(g, result, terms, lines, contentX, y, rowW, h, inList, mx, my);
            }
            y += h + ROW_GAP;
        }
        hits.clearClip();
        scroll.end(g, mx, my);
    }

    private static int searchRowHeight(List<FormattedCharSequence> description) {
        return 8 + 12 + 10 + description.size() * 10 + 6;
    }

    /** A result card: its category above the name, the switch on the right; the rest of the card jumps to the setting. */
    private void drawSearchRow(Gfx g, Result result, List<String> terms, List<FormattedCharSequence> description,
                               int x, int y, int w, int h, boolean inList, int mx, int my) {
        Toggle toggle = result.toggle;
        boolean available = toggle == null || isAvailable(toggle);
        int sx = x + w - 10 - SWITCH_W;
        int sy = y + (h - SWITCH_H) / 2;
        boolean overSwitch = toggle != null && inList && UiRender.inside(mx, my, sx - 4, sy - 4, SWITCH_W + 8, SWITCH_H + 8);
        boolean hovered = inList && UiRender.inside(mx, my, x, y, w, h);
        float t = hover.update("result:" + result.titleKey(), hovered && !overSwitch);

        UiRender.card(g, x, y, w, h, 5, Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t), Theme.mix(Theme.BORDER, Theme.BORDER_STRONG, t));

        result.category.icon.draw(g, x + 10, y + 8, 1, Theme.TEXT_MUTED);
        String category = trs("category." + result.category.key).toUpperCase(Locale.ROOT);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, category, w - 40 - SWITCH_W), x + 10 + result.category.icon.width + 4, y + 8, Theme.TEXT_MUTED);

        int titleColor = available ? Theme.TEXT : Theme.TEXT_MUTED;
        int descColor = available ? Theme.TEXT_SECONDARY : Theme.withAlpha(Theme.TEXT_MUTED, 0xA0);
        UiRender.text(g, this.font, highlighted(trs(result.titleKey()), terms).withStyle(s -> s.withBold(true)), x + 10, y + 20, titleColor);
        int ly = y + 32;
        for (FormattedCharSequence line : description) {
            UiRender.text(g, this.font, line, x + 10, ly, descColor);
            ly += 10;
        }

        hits.add(x, y, w, h, () -> jumpTo(result));
        if (toggle != null) {
            drawSwitch(g, toggle, sx, sy, available, overSwitch ? 1.0F : 0.0F);
            if (available) {
                hits.add(sx - 4, sy - 4, SWITCH_W + 8, SWITCH_H + 8, () -> {
                    UiButton.playClick();
                    ClientSettings.set(toggle, !ClientSettings.get(toggle));
                });
            }
            if (overSwitch && !available) showTooltip(trs("option." + toggle.key + ".unavailable"));
            else if (hovered && !overSwitch) showTooltip(trs("search.jump"));
        } else {
            Icon.CHEVRON_RIGHT.drawCentered(g, x + w - 14, y + h / 2, 1, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
            if (hovered) showTooltip(trs("search.jump"));
        }
    }

    /** Opens the result's category, clears the search and scrolls to the setting, which lights up briefly. */
    private void jumpTo(Result result) {
        UiButton.playClick();
        searchField.setValue("");
        this.setFocused(null);
        selectCategory(result.category);
        jumpTarget = result.target();
    }

    // --- Voice: microphone choice and test ---

    private void refreshDevices() {
        devices.clear();
        devices.add(null);
        devices.addAll(Microphones.list());
    }

    private void stopTest() {
        if (testCapture != null) {
            testCapture.close();
            testCapture = null;
        }
        if (VoicePlayer.isPlaying(TEST_KEY)) VoicePlayer.stop();
    }

    private void startTest() {
        stopTest();
        try {
            testCapture = MicCapture.start(TEST_MS);
        } catch (IOException e) {
            showNotice(tr("voice.mic_unavailable"), Icon.MIC, Theme.DANGER);
        }
    }

    private void drawVoiceContent(Gfx g, int mx, int my) {
        // The test records a few seconds and then plays them back.
        if (testCapture != null && !testCapture.running()) {
            short[] samples = testCapture.finish();
            testCapture = null;
            VoicePlayer.play(TEST_KEY, new Wav.Clip(samples, MicCapture.SAMPLE_RATE));
        }
        if (devices.isEmpty()) refreshDevices();

        int top = contentY + 18;
        scroll.setBounds(contentX, top, contentW, contentY + contentH - top);
        int rowW = contentW - 6;
        int textW = rowW - 20;
        List<FormattedCharSequence> testText = this.font.split(tr("voice.test.description"), textW - 70);
        List<FormattedCharSequence> outputText = this.font.split(tr("voice.output.description"), textW);
        int testH = 10 + 10 + testText.size() * 10 + 4 + 10 + 8;
        List<FormattedCharSequence> gateText = this.font.split(tr("voice.activation.description"), textW);
        int gateH = 10 + 10 + gateText.size() * 10 + 4 + 14 + 8;
        int outputH = 10 + 10 + outputText.size() * 10 + 6;
        int total = 12 + devices.size() * (DEVICE_ROW_H + 2) + 8 + testH + ROW_GAP + gateH + ROW_GAP + outputH;
        scroll.setContentHeight(total);
        scroll.update();

        scroll.begin(g);
        hits.clip(scroll.x, scroll.y, scroll.w, scroll.h);
        boolean inList = scroll.contains(mx, my);
        int x = contentX;
        int y = top + 1 - scroll.offset();
        int contentTop = y;

        jumpIfTarget("input", y - contentTop, 12 + devices.size() * (DEVICE_ROW_H + 2));
        UiRender.text(g, this.font, trs("voice.input").toUpperCase(Locale.ROOT), x + 2, y, flash("input") > 0.0F ? Theme.ACCENT_HOVER : Theme.TEXT_MUTED);
        y += 12;
        String setting = Microphones.selectedSetting();
        boolean settingMissing = setting != null && !devices.contains(setting);
        for (String device : devices) {
            boolean picked = device == null ? (setting == null || settingMissing) : device.equals(setting);
            boolean hovered = inList && UiRender.inside(mx, my, x, y, rowW, DEVICE_ROW_H);
            float t = hover.update("mic:" + device, hovered && !picked);
            int bg = picked ? Theme.SURFACE_ACTIVE : Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t);
            UiRender.card(g, x, y, rowW, DEVICE_ROW_H, 4, bg, picked ? Theme.ACCENT : Theme.BORDER);
            // Radio dot
            UiRender.roundRect(g, x + 8, y + 6, 8, 8, 4, picked ? Theme.ACCENT : Theme.BORDER_STRONG);
            if (picked) UiRender.roundRect(g, x + 10, y + 8, 4, 4, 2, Theme.TEXT_ON_ACCENT);
            String label = device == null
                    ? trs("voice.default", Microphones.displayName(Microphones.systemDefault()))
                    : Microphones.displayName(device);
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, label, rowW - 30), x + 22, y + 6, picked ? Theme.TEXT : Theme.TEXT_SECONDARY);
            if (!picked) {
                hits.add(x, y, rowW, DEVICE_ROW_H, () -> {
                    UiButton.playClick();
                    Microphones.select(device);
                    if (testCapture != null) startTest();
                });
            }
            y += DEVICE_ROW_H + 2;
        }
        if (devices.size() == 1) {
            UiRender.text(g, this.font, trs("voice.no_devices"), x + 2, y + 2, Theme.WARNING);
        }
        y += 8;

        // Test card: title, description, button and a level meter
        jumpIfTarget("test", y - contentTop, testH);
        UiRender.card(g, x, y, rowW, testH, 5, Theme.SURFACE, Theme.BORDER);
        drawFlash(g, "test", x, y, rowW, testH);
        UiRender.text(g, this.font, tr("voice.test").withStyle(st -> st.withBold(true)), x + 10, y + 9, Theme.TEXT);
        int ly = y + 21;
        for (FormattedCharSequence line : testText) {
            UiRender.text(g, this.font, line, x + 10, ly, Theme.TEXT_SECONDARY);
            ly += 10;
        }
        boolean recordingTest = testCapture != null;
        boolean playingTest = VoicePlayer.isPlaying(TEST_KEY);
        String buttonLabel = trs(recordingTest || playingTest ? "voice.test.stop" : "voice.test.start");
        int bw = this.font.width(buttonLabel) + 16;
        int bx = x + rowW - 10 - bw, by = y + 8;
        boolean buttonHovered = inList && UiRender.inside(mx, my, bx, by, bw, 16);
        int buttonColor = recordingTest || playingTest ? Theme.DANGER : Theme.ACCENT;
        UiRender.roundRect(g, bx, by, bw, 16, 3, buttonHovered ? Theme.mix(buttonColor, 0xFFFFFFFF, 0.12F) : buttonColor);
        UiRender.textCentered(g, this.font, buttonLabel, bx + bw / 2, by + 4, Theme.TEXT_ON_ACCENT);
        hits.add(bx, by, bw, 16, () -> {
            UiButton.playClick();
            if (testCapture != null || VoicePlayer.isPlaying(TEST_KEY)) stopTest();
            else startTest();
        });

        int meterY = ly + 4;
        int meterW = rowW - 20;
        float level = recordingTest ? (float) Math.sqrt(testCapture.level()) : 0.0F;
        float progress = recordingTest ? Math.min(1.0F, testCapture.recordedMs() / (float) TEST_MS)
                : playingTest ? VoicePlayer.progress(TEST_KEY) : 0.0F;
        UiRender.roundRect(g, x + 10, meterY, meterW, 6, 3, Theme.INPUT);
        int levelW = Math.round(meterW * level);
        if (levelW > 0) UiRender.roundRect(g, x + 10, meterY, levelW, 6, 3, level > 0.85F ? Theme.WARNING : Theme.SUCCESS);
        // Thin line under the meter: recording, then playback progress.
        UiRender.fill(g, x + 10, meterY + 8, x + 10 + Math.round(meterW * progress), meterY + 9, recordingTest ? Theme.DANGER : Theme.ACCENT);
        String status = recordingTest ? trs("voice.test.recording", (TEST_MS - testCapture.recordedMs() + 999) / 1000)
                : playingTest ? trs("voice.test.playing") : "";
        if (!status.isEmpty()) UiRender.textRight(g, this.font, status, x + rowW - 10, meterY - 10, recordingTest ? Theme.DANGER_HOVER : Theme.ACCENT_HOVER);
        y += testH + ROW_GAP;

        // Voice activation: the threshold on a dB scale; during the test the live level runs under it
        jumpIfTarget("activation", y - contentTop, gateH);
        UiRender.card(g, x, y, rowW, gateH, 5, Theme.SURFACE, Theme.BORDER);
        drawFlash(g, "activation", x, y, rowW, gateH);
        UiRender.text(g, this.font, tr("voice.activation").withStyle(st -> st.withBold(true)), x + 10, y + 9, Theme.TEXT);
        int threshold = VoiceSettings.thresholdDb();
        UiRender.textRight(g, this.font, threshold + " dB", x + rowW - 10, y + 9, Theme.TEXT_SECONDARY);
        ly = y + 21;
        for (FormattedCharSequence line : gateText) {
            UiRender.text(g, this.font, line, x + 10, ly, Theme.TEXT_SECONDARY);
            ly += 10;
        }
        int gx = x + 10, gy = ly + 4, gw = rowW - 20;
        gateX = gx;
        gateW = gw;
        float range = VoiceSettings.MAX_DB - VoiceSettings.MIN_DB;
        int tx = gx + Math.round(gw * (threshold - VoiceSettings.MIN_DB) / range);
        // Below the threshold stays silent (dim), above it is sent (green)
        UiRender.roundRect(g, gx, gy + 3, gw, 8, 4, Theme.INPUT);
        float liveDb = recordingTest ? VoiceSettings.toDb(testCapture.level()) : VoiceSettings.MIN_DB;
        int lx = gx + Math.round(gw * (liveDb - VoiceSettings.MIN_DB) / range);
        if (lx > gx) UiRender.roundRect(g, gx, gy + 3, lx - gx, 8, 4, liveDb >= threshold ? Theme.SUCCESS : Theme.TEXT_MUTED);
        UiRender.fill(g, tx - 1, gy, tx + 1, gy + 14, Theme.TEXT);
        boolean gateHovered = inList && UiRender.inside(mx, my, gx - 3, gy - 2, gw + 6, 18);
        if (gateHovered) showTooltip(trs("voice.activation.tooltip"));
        hits.add(gx - 3, gy - 2, gw + 6, 18, (cx, cy) -> {
            gateDrag = true;
            setGate(cx);
        }, null);
        y += gateH + ROW_GAP;

        // Output: Minecraft already lets the player pick it
        jumpIfTarget("output", y - contentTop, outputH);
        UiRender.card(g, x, y, rowW, outputH, 5, Theme.SURFACE, Theme.BORDER);
        drawFlash(g, "output", x, y, rowW, outputH);
        UiRender.text(g, this.font, tr("voice.output").withStyle(st -> st.withBold(true)), x + 10, y + 9, Theme.TEXT);
        ly = y + 21;
        for (FormattedCharSequence line : outputText) {
            UiRender.text(g, this.font, line, x + 10, ly, Theme.TEXT_SECONDARY);
            ly += 10;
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

        drawSwitch(g, toggle, x + w - 10 - SWITCH_W, y + (h - SWITCH_H) / 2, available, t);
        drawFlash(g, toggle, x, y, w, h);

        if (available) {
            hits.add(x, y, w, h, () -> {
                UiButton.playClick();
                ClientSettings.set(toggle, !ClientSettings.get(toggle));
            });
        } else {
            if (hovered) showTooltip(trs("option." + toggle.key + ".unavailable"));
        }
    }

    /** Switch: the track fills with the accent color while the knob slides right; {@code hover} darkens it. */
    private void drawSwitch(Gfx g, Toggle toggle, int sx, int sy, boolean available, float hover) {
        float s = switches.update(toggle, ClientSettings.get(toggle));
        int track = Theme.mix(Theme.BORDER_STRONG, available ? Theme.ACCENT : Theme.ACCENT_DIM, s);
        if (available && hover > 0.01F) track = Theme.shade(track, 0.12F * hover);
        UiRender.roundRect(g, sx, sy, SWITCH_W, SWITCH_H, SWITCH_H / 2, track);
        int knob = SWITCH_H - 4;
        int kx = sx + 2 + Math.round(s * (SWITCH_W - 4 - knob));
        UiRender.roundRect(g, kx, sy + 2, knob, knob, knob / 2, available ? Theme.TEXT_ON_ACCENT : Theme.TEXT_MUTED);
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        if (scroll.mouseClicked(mx, my)) return true;
        if (closeButton.click(mx, my)) return true;
        if (clearSearchButton.visible && clearSearchButton.click(mx, my)) return true;
        if (clickField(searchField, mx, my)) return true;
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        if (gateDrag) {
            setGate(mx);
            return true;
        }
        return scroll.mouseDragged(my);
    }

    private void setGate(double mx) {
        float t = (float) Math.max(0, Math.min(1, (mx - gateX) / Math.max(1, gateW)));
        VoiceSettings.setThresholdDb(Math.round(VoiceSettings.MIN_DB + t * (VoiceSettings.MAX_DB - VoiceSettings.MIN_DB)));
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        gateDrag = false;
        scroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        return scroll.scroll(mx, my, amount);
    }
}
