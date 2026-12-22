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
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.NavList;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.craftproxy.mod.client.voice.MicCapture;
import net.craftproxy.mod.client.voice.Microphones;
import net.craftproxy.mod.client.voice.VoicePlayer;
import net.craftproxy.mod.client.voice.VoiceSettings;
import net.craftproxy.mod.client.voice.Wav;
import net.craftproxy.mod.platform.Platform;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/**
 * CraftProxy settings: category sidebar on the left, a scrollable list of toggle cards on the right.
 * Changes apply and save immediately; closing returns to the screen it was opened from.
 */
public class SettingsScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.settings.";

    /** Toggles that belong together; {@code key} names the heading above them, or is {@code null} for none. */
    private record Group(String key, Toggle... toggles) {
    }

    private enum Category {
        PRIVACY("privacy", Icon.LOCK,
                new Group("visibility", Toggle.APPEAR_OFFLINE, Toggle.SHOW_MY_BADGE),
                new Group("discord", Toggle.DISCORD_PRESENCE, Toggle.DISCORD_SHOW_SERVER),
                new Group("worlds", Toggle.WORLD_GROUPS),
                new Group("craftshot", Toggle.CRAFTSHOT_TELEMETRY)),
        NOTIFICATIONS("notifications", Icon.BELL,
                new Group("friends", Toggle.MESSAGE_TOASTS, Toggle.WORLD_INVITE_TOASTS, Toggle.FRIEND_STATUS_TOASTS, Toggle.FRIEND_SERVER_TOASTS),
                new Group("craftshot", Toggle.CRAFTSHOT_TOASTS),
                new Group("desktop", Toggle.DESKTOP_NOTIFICATIONS, Toggle.TASKBAR_BADGE)),
        COSMETICS("cosmetics", Icon.CAPE,
                new Group("own", Toggle.SHOW_OWN_CAPE, Toggle.SHOW_OWN_NAMETAG),
                new Group("others", Toggle.SHOW_OTHER_CAPES, Toggle.SHOW_OTHER_BADGES)),
        SCREENSHOTS("screenshots", Icon.CAMERA, new Group(null, Toggle.SCREENSHOT_MANAGER_LINK, Toggle.SCREENSHOT_UPLOAD)),
        INTERFACE("interface", Icon.GRID,
                new Group("menus", Toggle.MENU_BUTTONS, Toggle.COMPACT_MENU_BUTTONS),
                new Group("calls", Toggle.CALL_OVERLAY)),
        /** No toggles: microphone choice and test, drawn by {@link #voiceContent}. */
        VOICE("voice", Icon.MIC),
        UPDATES("updates", Icon.RESET, new Group(null, Toggle.AUTO_UPDATE));

        final String key;
        final Icon icon;
        final Group[] groups;
        /** All toggles of the groups, in order. */
        final Toggle[] toggles;

        Category(String key, Icon icon, Group... groups) {
            this.key = key;
            this.icon = icon;
            this.groups = groups;
            this.toggles = Arrays.stream(groups).flatMap(group -> Arrays.stream(group.toggles())).toArray(Toggle[]::new);
        }
    }

    /** Voice settings the search finds; each is a card in {@link #voiceContent}. */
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

    private static final int SEARCH_H = 20;
    /** From the top of the window to the scrolled list, below the title. */
    private static final int LIST_TOP = 34;
    private static final long FLASH_MS = 1500;

    private final Screen parent;

    // --- Layout ---
    private int wx, wy, ww, wh;
    private int catW;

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
    private final NavList<Category> nav = new NavList<>();

    // --- Voice ---
    private static final int TEST_MS = 5000;
    private static final String TEST_KEY = "craftproxy:mic-test";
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
        String version = Platform.versionOf(CraftProxy.MOD_ID);
        return version == null ? "?" : version;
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

        this.catW = ww < 400 ? 104 : 132;
        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, this::onClose);

        // Search at the top of the sidebar; the clear button sits inside the field's right end.
        String search = searchField != null ? searchField.getValue() : "";
        searchField = new UiTextField(this.font, 40, tr("search.hint"), Icon.SEARCH);
        searchField.setValue(search);
        searchField.box.setResponder(value -> {
            scroll.scrollToTop();
            if (!value.isBlank() && activeCategory == Category.VOICE) stopTest();
        });
        this.addRenderableWidget(searchField.box);
        clearSearchButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("search.clear"), this::clearSearch);
        clearSearchButton.visible = false;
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
        drawWindow(g, wx, wy, ww, wh);
        UiRender.verticalDivider(g, wx + catW, wy + 1, wy + wh - 1, Theme.DIVIDER);
        sidebar().draw(ui, wx, wy, catW, wh);

        int x = wx + catW + Space.L;
        int w = ww - catW - Space.L * 2;
        List<String> terms = terms(query());
        List<Result> results = searchResults(terms);
        ui.draw(titleRow(searching() ? tr("search.results", results.size()) : tr("category." + activeCategory.key), w), x, wy + Space.M, w);

        Node content = searching() ? searchContent(results, terms)
                : activeCategory == Category.VOICE ? voiceContent() : groupsContent();
        ui.scroll(scroll, x, wy + LIST_TOP, w + Space.M, wh - LIST_TOP - Space.M, content);
    }

    /** Title of the page on the left, connection, version and the close button on the right. */
    private Node titleRow(Component title, int w) {
        boolean connected = MCTunnelClient.apiToken != null;
        Component summary = tr(connected ? "summary.connected" : "summary.not_connected", modVersion());
        Node heading = text(title).title().grow();
        Node status = row(dot(connected ? Theme.ONLINE : Theme.OFFLINE), text(summary).small().secondary()).gap(Space.S);
        // Narrow windows have no room for it next to the title.
        boolean fits = heading.width(ui) + status.width(ui) + HEADER_BUTTON + Space.M * 3 <= w;
        return row(heading, fits ? status : null, button(closeButton, HEADER_BUTTON)).pad(Space.XS, 0, 0, 0);
    }

    private Node sidebar() {
        List<NavList.Item<Category>> items = new ArrayList<>();
        for (Category category : Category.values()) {
            items.add(new NavList.Item<>(category, category.icon, trs("category." + category.key)));
        }
        // While searching the results span every category, so none is marked as selected.
        Node categories = nav.node(items, searching() ? null : activeCategory, category -> {
            searchField.setValue("");
            selectCategory(category);
        }).grow();

        // Legal pages, like other mods with online services: CraftProxy's imprint and privacy policy, and CraftShot's for
        // friends, chat, screenshots and in-game CraftShot
        String craftProxy = Endpoints.craftProxyWebsite();
        Node legal = column(
                legalLink("legal.imprint", craftProxy + "/imprint"),
                legalLink("legal.privacy_craftproxy", craftProxy + "/privacy-policy"),
                legalLink("legal.privacy_craftshot", Endpoints.craftShot() + "/privacy-policy?lang=" + CraftShotApi.language()))
                .gap(Space.S).pad(Space.S, 0);
        return column(
                column(text(tr("header")).title()).pad(Space.S, Space.S, 0, Space.S),
                field(searchField, SEARCH_H, clearSearchButton),
                categories,
                legal).gap(Space.M).pad(Space.M);
    }

    private Node legalLink(String key, String url) {
        return link(key, text(tr(key)).small(), url, u -> ClientCompat.openLink(this, url));
    }

    /** The settings of the active category: one card per group. */
    private Node groupsContent() {
        Box page = column().gap(Space.L);
        for (Group group : activeCategory.groups) {
            Box card = card();
            for (Toggle toggle : group.toggles()) {
                if (toggle != group.toggles()[0]) card.add(divider());
                card.add(toggleRow(toggle));
            }
            page.add(column(group.key() == null ? null : heading(text(tr("group." + group.key()))), card));
        }
        return page;
    }

    /** Name, description and switch of a setting. */
    private Node toggleRow(Toggle toggle) {
        boolean available = isAvailable(toggle);
        Box row = row(column(
                text(tr("option." + toggle.key)).bold().color(available ? Theme.TEXT : Theme.TEXT_MUTED),
                text(tr("option." + toggle.key + ".description")).small().wrap().color(descriptionColor(available))).gap(Space.S).grow(),
                toggle(toggle.key, ClientSettings.get(toggle), available))
                .gap(Space.L).pad(Space.L, Space.M).inset(1).background(0, Space.RADIUS_L);
        if (available) row.hover("row:" + toggle.key, Theme.SURFACE_HOVER).onPress(() -> flip(toggle));
        else row.tooltip(trs("option." + toggle.key + ".unavailable"));
        return jumpable(toggle, row);
    }

    private static int descriptionColor(boolean available) {
        return available ? Theme.TEXT_SECONDARY : Theme.withAlpha(Theme.TEXT_MUTED, 0xA0);
    }

    private static void flip(Toggle toggle) {
        ClientSettings.set(toggle, !ClientSettings.get(toggle));
    }

    // --- Jumping to a setting from the search ---

    /** Lets the search jump to {@code node}: scrolls it into the middle of the view and frames it for a moment. */
    private Node jumpable(Object setting, Box node) {
        float flash = flash(setting);
        if (flash > 0.0F) node.border(Theme.withAlpha(Theme.ACCENT, Math.round(0xFF * flash)));
        return node.onPlaced((y, h) -> {
            if (jumpTarget == null || !jumpTarget.equals(setting)) return;
            jumpTarget = null;
            scroll.center(y - scroll.y + scroll.offset(), h);
            flashTarget = setting;
            flashAt = System.currentTimeMillis();
        });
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

    private Node searchContent(List<Result> results, List<String> terms) {
        if (results.isEmpty()) return column(text(tr("search.none", query())).muted().wrap().centered()).pad(Space.L, Space.XL);
        Box page = column().gap(Space.M);
        for (Result result : results) page.add(resultCard(result, terms));
        return page;
    }

    /** A result: its category above the name, the switch on the right; the rest of the card jumps to the setting. */
    private Node resultCard(Result result, List<String> terms) {
        Toggle toggle = result.toggle;
        boolean available = toggle == null || isAvailable(toggle);
        Node category = row(icon(result.category.icon, Theme.TEXT_MUTED), text(tr("category." + result.category.key)).small().muted().grow()).gap(Space.S);
        Node control;
        if (toggle == null) {
            control = icon(Icon.CHEVRON_RIGHT, Theme.TEXT_MUTED);
        } else {
            Box area = row(toggle(toggle.key, ClientSettings.get(toggle), available)).pad(Space.S);
            control = available ? area.onPress(() -> flip(toggle)) : area.tooltip(trs("option." + toggle.key + ".unavailable"));
        }
        return row(column(
                category,
                text(highlighted(trs(result.titleKey()), terms)).bold().color(available ? Theme.TEXT : Theme.TEXT_MUTED),
                text(highlighted(trs(result.titleKey() + ".description"), terms)).small().wrap().color(descriptionColor(available))).gap(Space.S).grow(),
                control)
                .pad(Space.L, Space.M).background(Theme.SURFACE, Space.RADIUS_L).border(Theme.BORDER)
                .hover("result:" + result.titleKey(), Theme.SURFACE_HOVER).tooltip(trs("search.jump")).onPress(() -> jumpTo(result));
    }

    /** Opens the result's category, clears the search and scrolls to the setting, which lights up briefly. */
    private void jumpTo(Result result) {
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

    private Node voiceContent() {
        // The test records a few seconds and then plays them back.
        if (testCapture != null && !testCapture.running()) {
            short[] samples = testCapture.finish();
            testCapture = null;
            VoicePlayer.play(TEST_KEY, new Wav.Clip(samples, MicCapture.SAMPLE_RATE));
        }
        if (devices.isEmpty()) refreshDevices();
        return column(
                column(heading(text(tr("voice.input"))), microphones()),
                voiceCard("test", testButton(), testMeter()),
                voiceCard("activation", text(VoiceSettings.thresholdDb() + " dB").secondary(), thresholdSlider()),
                voiceCard("output", null, null)).gap(Space.L);
    }

    /** Card with name and description of a voice setting; {@code side} next to the name, {@code control} below. */
    private Node voiceCard(String section, Node side, Node control) {
        return jumpable(section, card(
                row(text(tr("voice." + section)).bold().grow(), side),
                text(tr("voice." + section + ".description")).small().secondary().wrap(),
                control).gap(Space.S).pad(Space.L, Space.M));
    }

    private Node microphones() {
        String setting = Microphones.selectedSetting();
        boolean settingMissing = setting != null && !devices.contains(setting);
        Box card = card();
        for (String device : devices) {
            boolean picked = device == null ? (setting == null || settingMissing) : device.equals(setting);
            String label = device == null
                    ? trs("voice.default", Microphones.displayName(Microphones.systemDefault()))
                    : Microphones.displayName(device);
            if (device != devices.get(0)) card.add(divider());
            Box row = row(radio(picked), text(label).color(picked ? Theme.TEXT : Theme.TEXT_SECONDARY).grow())
                    .pad(Space.L, Space.S + Space.XS).inset(1).background(0, Space.RADIUS_L);
            if (!picked) {
                row.hover("mic:" + device, Theme.SURFACE_HOVER).onPress(() -> {
                    Microphones.select(device);
                    if (testCapture != null) startTest();
                });
            }
            card.add(row);
        }
        if (devices.size() == 1) card.add(column(text(tr("voice.no_devices")).color(Theme.WARNING)).pad(Space.L, Space.S));
        return jumpable("input", card);
    }

    private boolean testing() {
        return testCapture != null || VoicePlayer.isPlaying(TEST_KEY);
    }

    private Node testButton() {
        return button("mic-test", tr(testing() ? "voice.test.stop" : "voice.test.start"), null,
                testing() ? UiButton.Style.DANGER : UiButton.Style.PRIMARY, false, null, 16, () -> {
                    if (testing()) stopTest();
                    else startTest();
                });
    }

    /** Level while recording, with a thin line for the progress of recording or playback. */
    private Node testMeter() {
        boolean recording = testCapture != null;
        boolean playing = VoicePlayer.isPlaying(TEST_KEY);
        float level = recording ? (float) Math.sqrt(testCapture.level()) : 0.0F;
        float progress = recording ? Math.min(1.0F, testCapture.recordedMs() / (float) TEST_MS)
                : playing ? VoicePlayer.progress(TEST_KEY) : 0.0F;
        Node status = recording ? text(tr("voice.test.recording", (TEST_MS - testCapture.recordedMs() + 999) / 1000)).small().color(Theme.DANGER_HOVER)
                : playing ? text(tr("voice.test.playing")).small().secondary() : null;
        return column(status, custom(0, 10, (u, x, y, w, h) -> {
            UiRender.roundRect(u.g, x, y, w, 6, 3, Theme.SURFACE_ACTIVE);
            int levelW = Math.round(w * level);
            if (levelW > 0) UiRender.roundRect(u.g, x, y, levelW, 6, 3, level > 0.85F ? Theme.WARNING : Theme.SUCCESS);
            UiRender.fill(u.g, x, y + 8, x + Math.round(w * progress), y + 9, recording ? Theme.DANGER : Theme.ACCENT);
        })).gap(Space.S);
    }

    /** The threshold on a dB scale; during the test the live level runs under it. */
    private Node thresholdSlider() {
        return custom(0, 14, (u, x, y, w, h) -> {
            gateX = x;
            gateW = w;
            float range = VoiceSettings.MAX_DB - VoiceSettings.MIN_DB;
            int threshold = VoiceSettings.thresholdDb();
            int handle = x + Math.round(w * (threshold - VoiceSettings.MIN_DB) / range);
            // Below the threshold stays silent (dim), above it is sent (green)
            UiRender.roundRect(u.g, x, y + 3, w, 8, 4, Theme.SURFACE_ACTIVE);
            float liveDb = testCapture != null ? VoiceSettings.toDb(testCapture.level()) : VoiceSettings.MIN_DB;
            int live = Math.round(w * (liveDb - VoiceSettings.MIN_DB) / range);
            if (live > 0) UiRender.roundRect(u.g, x, y + 3, live, 8, 4, liveDb >= threshold ? Theme.SUCCESS : Theme.TEXT_MUTED);
            UiRender.roundRect(u.g, handle - 1, y, 3, h, 1, Theme.TEXT);
            if (u.hovered(x, y, w, h)) u.tooltip(trs("voice.activation.tooltip"));
            u.hits.add(x - Space.XS, y, w + Space.S, h, (mouseX, mouseY) -> {
                gateDrag = true;
                setGate(mouseX);
            }, null);
        });
    }

    /** Settings that only matter while another one is on. */
    private static boolean isAvailable(Toggle toggle) {
        if (toggle == Toggle.DISCORD_SHOW_SERVER) return ClientSettings.get(Toggle.DISCORD_PRESENCE);
        if (toggle == Toggle.SHOW_MY_BADGE) return !ClientSettings.get(Toggle.APPEAR_OFFLINE);
        if (toggle == Toggle.COMPACT_MENU_BUTTONS) return ClientSettings.get(Toggle.MENU_BUTTONS);
        if (toggle == Toggle.SCREENSHOT_UPLOAD) return !ScreenshotUploads.craftShotModInstalled();
        return true;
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
