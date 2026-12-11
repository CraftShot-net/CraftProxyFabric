package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.SkinData;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Post;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.craftshot.CraftShotLinks;
import net.craftproxy.mod.client.craftshot.CraftShotNotifications;
import net.craftproxy.mod.client.craftshot.CraftShotTelemetry;
import net.craftproxy.mod.client.gui.WardrobePreviewWidget;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.social.WorldInvites;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.EmojiPicker;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * In-game CraftShot: feed, explore, the screenshots of the current server, notifications, search and
 * profiles, next to a rail on the left. On wide screens a post opens in a panel on the right while the
 * list stays; on narrow ones it replaces the list (Escape goes back).
 * <p>
 * Posts are shared objects ({@link #canonical}), so liking in the detail panel updates the card in the list.
 */
public class CraftShotScreen extends UiScreen {
    static final String PREFIX = "screen.craftproxy.craftshot.";
    /** One header row for the window: logo over the rail, back + title (or the feed tabs) over the content. */
    private static final int HEADER_H = 30;
    /** Title row of the post panel beside the list. */
    private static final int DETAIL_BAR_H = 22;
    private static final int RAIL_ITEM_H = 22;
    /** The detail panel opens beside the list from this content width on. */
    private static final int WIDE_MIN = 560;
    private static final long HEART_MS = 750L;
    private static final long DOUBLE_CLICK_MS = 300L;

    private static CraftShotScreen INSTANCE;

    public static CraftShotScreen get() {
        if (INSTANCE == null) INSTANCE = new CraftShotScreen();
        return INSTANCE;
    }

    /** Opens the screen where the player left it. */
    public static void open() {
        CraftShotScreen screen = get();
        if (ClientCompat.currentScreen() != screen) ClientCompat.setScreen(screen);
    }

    /** Opens a post (toast click, link in a message). */
    public static void openPost(String guid) {
        open();
        get().showPost(guid, null);
    }

    /** Opens a player's profile (click on a name anywhere in the mod). */
    public static void openProfile(String username) {
        open();
        get().showProfile(username);
    }

    /** Drops everything of the previous account (account switch). */
    public static void forget() {
        INSTANCE = null;
    }

    /** The entries of the rail on the left. */
    enum Rail {
        FEED(Icon.HOME), EXPLORE(Icon.COMPASS), SERVER(Icon.SERVER), NOTIFICATIONS(Icon.BELL), SEARCH(Icon.SEARCH), PROFILE(Icon.USER);

        final Icon icon;

        Rail(Icon icon) {
            this.icon = icon;
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    // --- Navigation ---
    private final Map<Rail, CraftShotView> roots = new EnumMap<>(Rail.class);
    private final Deque<CraftShotView> stack = new ArrayDeque<>();
    private Rail rail = Rail.FEED;
    /** Post in the right panel (wide screens only). */
    private CraftShotPostView detail;

    // --- Shared state ---
    private final Map<String, Post> posts = new HashMap<>();
    private final Map<String, Integer> galleryIndex = new HashMap<>();
    private final Map<String, Long> heartAt = new HashMap<>();
    /** Sizes of loaded images whose post came without one (older uploads). */
    private final Map<String, int[]> loadedSizes = new HashMap<>();
    private final Set<String> busy = new HashSet<>();
    private String lastImageClick;
    private long lastImageClickAt;

    // --- Layout ---
    private int wx, wy, ww, wh, railW;
    int contentX, contentW, bodyY, bodyH;

    // --- Widgets ---
    final Hits hits = new Hits();
    final Anim.Group<String> hover = new Anim.Group<>();
    UiTextField searchField;
    UiTextField commentField;
    UiTextField composeField;
    private UiTextField promptField;
    private final Set<UiTextField> usedFields = new HashSet<>();
    private final List<UiTextField> fields = new ArrayList<>();
    private UiButton closeButton;
    private UiButton websiteButton;
    private UiButton composeButton;
    final EmojiPicker emojiPicker = new EmojiPicker();
    private WardrobePreviewWidget model;
    private boolean modelUsed;
    private Supplier<SkinData> modelSkin = () -> null;
    private Supplier<Identifier> modelCape = () -> null;

    // --- Overlays ---
    private CraftShotViewer viewer;
    private Prompt prompt;
    private double lastMouseX, lastMouseY;

    /** Single-line text prompt over the screen (caption, bio). */
    private record Prompt(Component title, int maxLength, Consumer<String> onSave) {
    }

    private CraftShotScreen() {
        super(Component.translatable(PREFIX + "title"));
    }

    static MutableComponent tr(String key, Object... args) {
        return Component.translatable(PREFIX + key, args);
    }

    static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    Font font() {
        return this.font;
    }

    int guiScale() {
        return Math.max(1, (int) Math.ceil(Minecraft.getInstance().getWindow().getGuiScale()));
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================

    @Override
    protected void init() {
        super.init();
        ww = Math.min(860, this.width - 12);
        wh = Math.min(500, this.height - 12);
        wx = (this.width - ww) / 2;
        wy = (this.height - wh) / 2;
        railW = ww >= 520 ? 124 : 30;
        contentX = wx + railW;
        contentW = ww - railW;
        bodyY = wy + HEADER_H;
        bodyH = wy + wh - bodyY;

        String search = searchField != null ? searchField.getValue() : "";
        String comment = commentField != null ? commentField.getValue() : "";
        String compose = composeField != null ? composeField.getValue() : "";
        String promptText = promptField != null ? promptField.getValue() : "";
        fields.clear();
        searchField = field(new UiTextField(this.font, 32, tr("search.hint"), Icon.SEARCH), search);
        commentField = field(new UiTextField(this.font, 1000, tr("comment.hint"), null), comment);
        composeField = field(new UiTextField(this.font, 500, tr("compose.hint"), Icon.PENCIL), compose);
        promptField = field(new UiTextField(this.font, 500, Component.empty(), Icon.PENCIL), promptText);
        searchField.box.setResponder(value -> {
            if (stack.peek() instanceof CraftShotSearchView search2) search2.queryChanged(value);
        });

        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, () -> ClientCompat.setScreen(null));
        websiteButton = UiButton.icon(Icon.WORLD, UiButton.Style.GHOST, trs("open_website"), () -> openLink(currentWebUrl()));
        composeButton = new UiButton(railW > 40 ? tr("compose.button") : null, Icon.PLUS, UiButton.Style.PRIMARY, this::openComposeMenu)
                .tooltip(() -> trs("compose.button"));

        model = new WardrobePreviewWidget(66, 104, this.minecraft.getEntityModels(), () -> modelSkin.get(), () -> modelCape.get());
        ClientCompat.setVisible(model, false);
        this.addRenderableWidget(model);

        if (stack.isEmpty()) selectQuietly(Rail.FEED);
        emojiPicker.close();
    }

    private UiTextField field(UiTextField field, String value) {
        field.setValue(value);
        field.setVisible(false);
        this.addRenderableWidget(field.box);
        fields.add(field);
        return field;
    }

    @Override
    public void removed() {
        super.removed();
        model = null;
        // Closed or covered by another screen: the views end here
        CraftShotTelemetry.stopAll();
    }

    // =====================================================================================
    // Navigation
    // =====================================================================================

    CraftShotView top() {
        return stack.peek();
    }

    private CraftShotView root(Rail rail) {
        return roots.computeIfAbsent(rail, r -> switch (r) {
            case FEED -> new CraftShotFeedView(this, CraftShotFeedView.Kind.FEED);
            case EXPLORE -> new CraftShotFeedView(this, CraftShotFeedView.Kind.EXPLORE);
            case SERVER -> new CraftShotFeedView(this, CraftShotFeedView.Kind.SERVER);
            case NOTIFICATIONS -> new CraftShotNotificationsView(this);
            case SEARCH -> new CraftShotSearchView(this);
            case PROFILE -> new CraftShotProfileView(this, currentUsername());
        });
    }

    void select(Rail target) {
        UiButton.playClick();
        selectQuietly(target);
    }

    private void selectQuietly(Rail target) {
        if (target == rail && stack.size() == 1 && stack.peek() == roots.get(target)) {
            CraftShotView view = stack.peek();
            if (view.scroll.offset() > 0) view.scroll.scrollToTop();
            else view.refresh();
            return;
        }
        rail = target;
        stack.clear();
        CraftShotView view = root(target);
        stack.push(view);
        view.shown();
        emojiPicker.close();
    }

    void push(CraftShotView view) {
        stack.push(view);
        view.shown();
        emojiPicker.close();
    }

    boolean back() {
        if (stack.size() <= 1) return false;
        stack.pop();
        stack.peek().shown();
        emojiPicker.close();
        return true;
    }

    boolean wide() {
        return contentW >= WIDE_MIN;
    }

    /** Opens a post: beside the list on wide screens, otherwise instead of it. {@code known} may be null. */
    void showPost(String guid, Post known) {
        if (guid == null) return;
        if (wide() && detail != null && guid.equals(detail.guid)) return;
        CraftShotTelemetry.event(guid, "detail_view");
        CraftShotPostView view = new CraftShotPostView(this, guid, known != null ? canonical(known) : posts.get(guid));
        if (wide()) {
            detail = view;
            view.shown();
        } else {
            push(view);
        }
        emojiPicker.close();
    }

    void closeDetail() {
        detail = null;
        commentField.setValue("");
    }

    boolean isDetail(CraftShotPostView view) {
        return view == detail;
    }

    void showProfile(String username) {
        if (username == null || username.isBlank()) return;
        if (top() instanceof CraftShotProfileView profile && profile.username.equalsIgnoreCase(username)) return;
        if (username.equalsIgnoreCase(currentUsername())) {
            select(Rail.PROFILE);
            return;
        }
        push(new CraftShotProfileView(this, username));
    }

    /** A name or head on a post opens the profile: counts for the post like on the website. */
    void profileFromPost(Post post, String username) {
        CraftShotTelemetry.event(post.guid, "profile_view_from_post");
        showProfile(username);
    }

    /**
     * Watch time: a post counts as seen while at least half of it is on screen (half the list, for one taller than
     * it). While the full-screen viewer is open only its post counts.
     */
    void trackVisible(Post post, int top, int height, int viewTop, int viewH) {
        if (post == null || viewer != null || height <= 0) return;
        int shown = Math.min(top + height, viewTop + viewH) - Math.max(top, viewTop);
        if (shown * 2 >= Math.min(height, viewH)) CraftShotTelemetry.seen(post.guid);
    }

    void showPeople(String title, Supplier<CompletableFuture<List<User>>> loader) {
        push(new CraftShotPeopleView(this, title, loader));
    }

    void showLikes(Post post) {
        showPeople(trs("likes.title"), () -> CraftShotApi.likes(post.guid));
    }

    void showCompose() {
        if (top() instanceof CraftShotComposeView) return;
        push(new CraftShotComposeView(this));
    }

    /** "New post": screenshots (the usual post) or text. */
    private void openComposeMenu() {
        ContextMenu menu = new ContextMenu();
        menu.add(trs("compose.menu_screenshots"), Icon.IMAGE, this::openScreenshotPicker);
        menu.add(trs("compose.menu_text"), Icon.PENCIL, this::showCompose);
        menu(menu, composeButton.x, composeButton.y - 44);
    }

    /** The screenshot manager in pick mode: a click selects, posting comes back here and opens the post. */
    void openScreenshotPicker() {
        UiButton.playClick();
        ScreenshotsScreen.openForPost(this);
    }

    String currentUsername() {
        return this.minecraft != null ? this.minecraft.getUser().getName() : Minecraft.getInstance().getUser().getName();
    }

    private String currentWebUrl() {
        if (detail != null) return CraftShotLinks.postUrl(detail.guid);
        CraftShotView view = top();
        if (view instanceof CraftShotPostView post) return CraftShotLinks.postUrl(post.guid);
        if (view instanceof CraftShotProfileView profile) return CraftShotLinks.profileUrl(profile.username);
        return net.craftproxy.mod.client.config.Endpoints.craftShot();
    }

    // =====================================================================================
    // Shared posts and actions
    // =====================================================================================

    /** The one shared object for this post; a fresher copy updates it. */
    Post canonical(Post post) {
        if (post == null) return null;
        Post known = posts.get(post.guid);
        if (known == null) {
            posts.put(post.guid, post);
            return post;
        }
        if (known != post) known.update(post);
        return known;
    }

    List<Post> canonical(List<Post> list) {
        List<Post> result = new ArrayList<>(list.size());
        for (Post post : list) result.add(canonical(post));
        return result;
    }

    void forgetPost(Post post) {
        posts.remove(post.guid);
        for (CraftShotView view : roots.values()) {
            if (view instanceof CraftShotFeedView feed) feed.remove(post);
            if (view instanceof CraftShotProfileView profile) profile.remove(post);
        }
        for (CraftShotView view : stack) {
            if (view instanceof CraftShotFeedView feed) feed.remove(post);
            if (view instanceof CraftShotProfileView profile) profile.remove(post);
        }
        if (detail != null && post.guid.equals(detail.guid)) closeDetail();
        if (top() instanceof CraftShotPostView view && post.guid.equals(view.guid)) back();
    }

    /** Runs {@code call} once per key at a time and shows a notice when it fails. */
    <T> void run(String key, Supplier<CompletableFuture<T>> call, Consumer<T> done) {
        if (!busy.add(key)) return;
        call.get().whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            busy.remove(key);
            if (error != null) {
                failed(error);
                return;
            }
            if (done != null) done.accept(result);
        }));
    }

    /** A text field has the keyboard: single-key shortcuts stay off. */
    boolean typing() {
        return this.getFocused() instanceof net.minecraft.client.gui.components.EditBox box && box.isFocused() && ClientCompat.isVisible(box);
    }

    boolean isBusy(String key) {
        return busy.contains(key);
    }

    void failed(Throwable error) {
        CraftShotApi.ApiException failure = CraftShotApi.failure(error);
        String key = failure == null || failure.status == 0 ? "error.network"
                : failure.status == 429 ? "error.rate_limited"
                : failure.status == 404 ? "error.gone"
                : failure.status == 401 ? "error.signed_out" : "error.failed";
        notice(tr(key), Icon.CLOSE, Theme.DANGER);
    }

    void notice(Component text, Icon icon, int color) {
        showNotice(text, icon, color);
    }

    void tooltip(String... lines) {
        showTooltip(lines);
    }

    void menu(ContextMenu menu, int x, int y) {
        openContextMenu(menu, x, y);
    }

    void dialog(UiDialog dialog) {
        openDialog(dialog);
    }

    void button(Gfx g, UiButton button, int mx, int my) {
        drawButton(g, button, mx, my);
    }

    void toggleLike(Post post, boolean onlyLike) {
        if (post.liked && onlyLike) {
            heartAt.put(post.guid, System.currentTimeMillis());
            return;
        }
        boolean want = !post.liked;
        // Shown right away; the answer corrects it
        post.liked = want;
        post.likes = Math.max(0, post.likes + (want ? 1 : -1));
        if (want) heartAt.put(post.guid, System.currentTimeMillis());
        run("like:" + post.guid, () -> CraftShotApi.like(post.guid, want), result -> {
            post.liked = result.liked();
            post.likes = result.likes();
        });
    }

    void toggleRepost(Post post) {
        if (post.own) {
            notice(tr("repost.own"), Icon.INFO, Theme.ACCENT);
            return;
        }
        run("repost:" + post.guid, () -> CraftShotApi.repost(post.guid), result -> {
            post.reposted = result.reposted();
            post.reposts = result.count();
            notice(tr(result.reposted() ? "repost.done" : "repost.undone"), Icon.REPOST, Theme.SUCCESS);
        });
    }

    void toggleSave(Post post) {
        run("save:" + post.guid, () -> CraftShotApi.save(post.guid), result -> {
            post.saved = result.bookmarked();
            notice(tr(result.bookmarked() ? "save.done" : "save.undone"), Icon.BOOKMARK, Theme.SUCCESS);
        });
    }

    void copy(String text) {
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        notice(Component.translatable("screen.craftproxy.social.notice.copied"), Icon.COPY, Theme.ACCENT);
    }

    /** Sends the post's link as a direct message: the player picks the chat in the social screen. */
    void sharePost(Post post) {
        CraftShotTelemetry.event(post.guid, "share");
        SocialScreen.shareText(post.url != null ? post.url : CraftShotLinks.postUrl(post.guid));
    }

    /** Links to CraftShot posts open in game, everything else in the browser after the vanilla confirmation. */
    void openLink(String url) {
        String guid = CraftShotLinks.postGuid(url);
        if (guid != null) {
            showPost(guid, null);
            return;
        }
        UiButton.playClick();
        ClientCompat.openLink(this, url);
    }

    void openPostMenu(Post post, int x, int y) {
        ContextMenu menu = new ContextMenu();
        menu.add(trs("menu.open"), Icon.IMAGE, () -> showPost(post.guid, post));
        menu.add(trs("menu.send"), Icon.SEND, () -> sharePost(post));
        menu.add(trs("menu.copy_link"), Icon.COPY, () -> {
            CraftShotTelemetry.event(post.guid, "share");
            copy(post.url);
        });
        menu.add(trs("menu.open_browser"), Icon.WORLD, () -> openLink(post.url));
        if (post.author != null) menu.add(trs("menu.profile", post.author.username()), Icon.USER, () -> profileFromPost(post, post.author.username()));
        if (post.server != null) {
            String block = joinBlockReason(post.server);
            menu.add(trs("menu.join_server"), Icon.PLAY, block == null, block, () -> joinServer(post.server, null));
        }
        if (post.own) {
            menu.separator();
            if (!post.isText()) {
                menu.add(trs("menu.edit_caption"), Icon.PENCIL, () -> editCaption(post));
                if (post.server != null) {
                    menu.add(trs(post.server_hidden ? "menu.show_server" : "menu.hide_server"), Icon.LOCK, () -> toggleServer(post));
                }
            }
            menu.danger(trs("menu.delete"), Icon.TRASH, () -> confirmDelete(post));
        } else {
            menu.separator();
            menu.danger(trs("menu.report"), Icon.FLAG, () -> report("post", post.guid, trs("report.post")));
        }
        menu(menu, x, y);
    }

    void report(String type, String key, String title) {
        ContextMenu menu = new ContextMenu().header(title);
        for (ChatService.ReportReason reason : ChatService.ReportReason.values()) {
            menu.add(Component.translatable("screen.craftproxy.social.report.reason." + reason.key()).getString(), Icon.FLAG,
                    () -> run("report:" + type + key, () -> CraftShotApi.report(type, key, reason),
                            ignored -> notice(Component.translatable("screen.craftproxy.social.notice.reported"), Icon.CHECK, Theme.SUCCESS)));
        }
        menu((int) lastMouseX, (int) lastMouseY, menu);
    }

    private void menu(int x, int y, ContextMenu menu) {
        openContextMenu(menu, x, y);
    }

    private void confirmDelete(Post post) {
        dialog(new UiDialog(tr("delete.title"), tr("delete.message"), tr("delete.confirm"), true,
                () -> run("delete:" + post.guid, () -> CraftShotApi.deletePost(post.guid), ignored -> {
                    forgetPost(post);
                    notice(tr("delete.done"), Icon.TRASH, Theme.SUCCESS);
                })));
    }

    private void editCaption(Post post) {
        prompt(tr("caption.title"), post.text, 500, value -> run("caption:" + post.guid,
                () -> CraftShotApi.editCaption(post.guid, value), caption -> {
                    post.text = caption;
                    notice(tr("caption.saved"), Icon.CHECK, Theme.SUCCESS);
                }));
    }

    private void toggleServer(Post post) {
        boolean hide = !post.server_hidden;
        run("server:" + post.guid, () -> CraftShotApi.serverVisibility(post.guid, hide), hidden -> {
            post.server_hidden = hidden;
            notice(tr(hidden ? "server.hidden" : "server.shown", post.server), Icon.LOCK, Theme.SUCCESS);
        });
    }

    /** Why the player cannot join this server right now, or {@code null}. */
    String joinBlockReason(String server) {
        if (server == null) return trs("join.none");
        String current = FriendManager.currentServerAddress();
        if (current != null && current.replaceFirst(":25565$", "").equalsIgnoreCase(server.replaceFirst(":25565$", ""))) {
            return trs("join.already_there");
        }
        return null;
    }

    void joinServer(String server, String friend) {
        if (joinBlockReason(server) != null) return;
        if (this.minecraft.level != null) {
            Component message = friend != null
                    ? Component.translatable("screen.craftproxy.social.join_server.message", server, friend)
                    : tr("join.message", server);
            dialog(new UiDialog(Component.translatable("screen.craftproxy.social.join_server.title"), message,
                    Component.translatable("screen.craftproxy.social.join.confirm"), false, () -> WorldInvites.joinServer(server, server)));
        } else {
            WorldInvites.joinServer(server, server);
        }
    }

    /** Opens the direct messages with this player (friends only: the chat only knows friends). */
    void message(User user) {
        if (isFriend(user.id())) SocialScreen.openChat(user.id());
    }

    boolean isFriend(int userId) {
        if (!FriendManager.isInitialized()) return false;
        for (FriendManager.UserDto friend : FriendManager.getInstance().getCachedFriends()) {
            if (friend.id() == userId) return true;
        }
        return false;
    }

    void prompt(Component title, String value, int maxLength, Consumer<String> onSave) {
        promptField.box.setMaxLength(maxLength);
        promptField.setValue(value == null ? "" : value);
        prompt = new Prompt(title, maxLength, onSave);
        promptField.setVisible(true);
        this.setFocused(promptField.box);
    }

    private void closePrompt(boolean save) {
        Prompt current = prompt;
        prompt = null;
        promptField.setVisible(false);
        if (save && current != null) current.onSave().accept(promptField.getValue().strip());
    }

    void openViewer(Post post, int index) {
        if (post.images().isEmpty()) return;
        this.setFocused(null);
        viewer = new CraftShotViewer(this, post, index);
    }

    void closeViewer() {
        viewer = null;
    }

    // =====================================================================================
    // Text fields and the 3D model, placed by the views every frame
    // =====================================================================================

    /** Shows {@code field} at this place for the current frame. */
    void place(Gfx g, UiTextField field, int x, int y, int w, int h, int mx, int my) {
        field.setBounds(x, y, w, h);
        usedFields.add(field);
        if (ClientCompat.isVisible(field.box)) field.draw(g, mx, my);
    }

    /** Shows the 3D player at this place for the current frame. */
    void placeModel(int x, int y, Supplier<SkinData> skin, Supplier<Identifier> cape) {
        if (model == null) return;
        model.setX(x);
        model.setY(y);
        modelSkin = skin;
        modelCape = cape;
        modelUsed = true;
    }

    int modelW() {
        return model != null ? model.getWidth() : 66;
    }

    int modelH() {
        return model != null ? model.getHeight() : 104;
    }

    private void applyWidgets() {
        if (prompt != null) {
            // Only the prompt's field: the others would be drawn over the prompt
            usedFields.clear();
            usedFields.add(promptField);
        }
        for (UiTextField field : fields) {
            boolean want = usedFields.contains(field);
            if (ClientCompat.isVisible(field.box) != want) field.setVisible(want);
        }
        if (model != null) ClientCompat.setVisible(model, modelUsed && viewer == null && prompt == null);
    }

    // =====================================================================================
    // Drawing
    // =====================================================================================

    private boolean blocking() {
        return viewer != null || prompt != null;
    }

    @Override
    protected void drawBackdrop(Gfx g, int mouseX, int mouseY) {
        if (mouseX != lastFrameMouseX || mouseY != lastFrameMouseY) {
            lastFrameMouseX = mouseX;
            lastFrameMouseY = mouseY;
            CraftShotTelemetry.activity();
        }
        int mx = blocking() || emojiPicker.isOpen() && emojiPicker.contains(mouseX, mouseY) ? -10000 : mouseX;
        int my = blocking() || emojiPicker.isOpen() && emojiPicker.contains(mouseX, mouseY) ? -10000 : mouseY;
        hits.clear();
        usedFields.clear();
        modelUsed = false;

        drawWindow(g, wx, wy, ww, wh);

        CraftShotView view = top();
        boolean split = detail != null && wide();
        if (detail != null && !wide()) {
            // The window got narrow: the panel becomes a page
            CraftShotPostView moved = detail;
            detail = null;
            push(moved);
            view = moved;
        }
        int detailW = split ? Math.max(250, Math.min(330, contentW * 46 / 100)) : 0;
        int listW = contentW - detailW;

        drawHeader(g, view, mx, my);
        drawRail(g, mx, my);

        if (view != null) {
            hits.clip(contentX, bodyY, listW, bodyH);
            view.draw(g, contentX, bodyY, listW, bodyH, mx, my);
            hits.clearClip();
        }
        if (split) {
            int dx = contentX + listW;
            UiRender.fill(g, dx, bodyY, dx + 1, wy + wh - 1, Theme.BORDER);
            drawDetailBar(g, dx + 1, bodyY, detailW - 2, mx, my);
            int panelY = bodyY + DETAIL_BAR_H;
            hits.clip(dx + 1, panelY, detailW - 2, bodyH - DETAIL_BAR_H);
            detail.draw(g, dx + 1, panelY, detailW - 2, bodyH - DETAIL_BAR_H - 1, mx, my);
            hits.clearClip();
        }
        // Drawn here and not as an overlay, so its vanilla edit box (drawn after this) stays on top of it
        if (prompt != null) drawPrompt(g, mouseX, mouseY);
        applyWidgets();
        if (viewer != null) CraftShotTelemetry.seen(viewer.guid());
        CraftShotTelemetry.endFrame();
    }

    private int lastFrameMouseX = -1, lastFrameMouseY = -1;

    /**
     * One row for the whole window, so the content gets the height (in game the GUI is often only 240 to 360
     * pixels high): the logo over the rail; back, the title of the page (the tabs on the feed) and refresh over
     * the content; the website and close on the right.
     */
    private void drawHeader(Gfx g, CraftShotView view, int mx, int my) {
        if (railW > 40) {
            Icon.CAMERA.draw(g, wx + 11, wy + 11, 1, Theme.ACCENT_HOVER);
            UiRender.text(g, this.font, tr("title").withStyle(s -> s.withBold(true)), wx + 24, wy + 11, Theme.TEXT);
        } else {
            Icon.CAMERA.drawCentered(g, wx + railW / 2, wy + HEADER_H / 2, 1, Theme.ACCENT_HOVER);
        }
        UiRender.fill(g, wx + railW, wy + 1, wx + railW + 1, wy + HEADER_H - 1, Theme.BORDER);

        closeButton.bounds(wx + ww - 24, wy + 6, 18, 18);
        websiteButton.bounds(closeButton.x - 20, wy + 6, 18, 18);
        drawButton(g, websiteButton, mx, my);
        drawButton(g, closeButton, mx, my);
        hits.add(websiteButton.x, websiteButton.y, websiteButton.w, websiteButton.h, () -> websiteButton.click(websiteButton.x + 1, websiteButton.y + 1));
        hits.add(closeButton.x, closeButton.y, closeButton.w, closeButton.h, () -> closeButton.click(closeButton.x + 1, closeButton.y + 1));

        if (view != null) {
            // Refresh
            int rx = websiteButton.x - 24;
            boolean hovered = UiRender.inside(mx, my, rx, wy + 6, 18, 18);
            if (hovered) {
                UiRender.roundRect(g, rx, wy + 6, 18, 18, 3, Theme.SURFACE_HOVER);
                showTooltip(trs("refresh"));
            }
            Icon.RESET.drawCentered(g, rx + 9, wy + 15, 1, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
            hits.add(rx, wy + 6, 18, 18, () -> {
                UiButton.playClick();
                view.refresh();
                if (detail != null) detail.refresh();
            });

            // Back and title
            int tx = contentX + 10;
            if (stack.size() > 1) {
                int bx = contentX + 5;
                boolean backHovered = UiRender.inside(mx, my, bx, wy + 6, 18, 18);
                if (backHovered) {
                    UiRender.roundRect(g, bx, wy + 6, 18, 18, 3, Theme.SURFACE_HOVER);
                    showTooltip(trs("back"));
                }
                Icon.CHEVRON_LEFT.drawCentered(g, bx + 9, wy + 15, 1, backHovered ? Theme.TEXT : Theme.TEXT_SECONDARY);
                hits.add(bx, wy + 6, 18, 18, () -> {
                    UiButton.playClick();
                    back();
                });
                tx = bx + 24;
            }
            view.drawTitle(g, tx, wy, rx - 6 - tx, HEADER_H, mx, my);
        }
        UiRender.divider(g, wx + 1, wx + ww - 1, wy + HEADER_H - 1, Theme.BORDER);
    }

    private void drawRail(Gfx g, int mx, int my) {
        int x = wx + 1;
        int y = wy + HEADER_H;
        UiRender.fill(g, x, y, x + railW - 1, wy + wh - 1, Theme.SIDEBAR);
        UiRender.fill(g, x + railW - 1, y, x + railW, wy + wh - 1, Theme.BORDER);
        boolean labels = railW > 40;
        int iy = y + 6;
        for (Rail entry : Rail.values()) {
            boolean active = entry == rail;
            boolean hovered = UiRender.inside(mx, my, x + 4, iy, railW - 9, RAIL_ITEM_H - 2);
            float t = hover.update("rail:" + entry.key(), hovered);
            int bg = active ? Theme.SURFACE_ACTIVE : Theme.withAlpha(Theme.SURFACE_HOVER, Math.round(255 * t));
            UiRender.roundRect(g, x + 4, iy, railW - 9, RAIL_ITEM_H - 2, 4, bg);
            if (active) UiRender.roundRect(g, x + 4, iy + 5, 2, RAIL_ITEM_H - 12, 1, Theme.ACCENT);
            // "This server" without a server has nothing to show: dimmed, the tooltip says why
            boolean idle = entry == Rail.SERVER && FriendManager.currentServerAddress() == null;
            int color = active ? Theme.TEXT : idle ? Theme.TEXT_MUTED : Theme.mix(Theme.TEXT_SECONDARY, Theme.TEXT, t);
            entry.icon.drawCentered(g, x + 16, iy + (RAIL_ITEM_H - 2) / 2, 1, active ? Theme.ACCENT_HOVER : color);
            int badge = entry == Rail.NOTIFICATIONS ? CraftShotNotifications.unread() : 0;
            String label = trs("rail." + entry.key());
            if (labels) {
                int badgeW = badge > 0 ? UiRender.countBadge(g, this.font, badge, x + railW - 9, iy + 5) + 4 : 0;
                int room = railW - 27 - 8 - badgeW;
                String shown = UiRender.ellipsize(this.font, label, room);
                UiRender.text(g, this.font, shown, x + 27, iy + 6, color);
                if (hovered && idle) showTooltip(trs("empty.no_server"));
                else if (hovered && !shown.equals(label)) showTooltip(label);
            } else {
                if (badge > 0) UiRender.roundRect(g, x + 20, iy + 3, 5, 5, 2, Theme.DANGER);
                if (hovered) showTooltip(idle ? new String[]{label, trs("empty.no_server")} : new String[]{label});
            }
            Rail target = entry;
            hits.add(x + 4, iy, railW - 9, RAIL_ITEM_H - 2, () -> select(target));
            iy += RAIL_ITEM_H;
        }
        int bw = railW - 13;
        composeButton.bounds(x + 6, wy + wh - 26, bw, 18);
        drawButton(g, composeButton, mx, my);
        hits.add(composeButton.x, composeButton.y, composeButton.w, composeButton.h, () -> composeButton.click(composeButton.x + 1, composeButton.y + 1));
    }

    /** Title row of the post panel: the post's kind, "open as page" and close (Escape closes it too). */
    private void drawDetailBar(Gfx g, int x, int y, int w, int mx, int my) {
        UiRender.text(g, this.font, detail.title(), x + 10, y + 7, Theme.TEXT_SECONDARY);
        int cx = x + w - 20;
        boolean hovered = UiRender.inside(mx, my, cx, y + 2, 18, 18);
        if (hovered) {
            UiRender.roundRect(g, cx, y + 2, 18, 18, 3, Theme.SURFACE_HOVER);
            showTooltip(trs("detail.close"));
        }
        Icon.CLOSE.drawCentered(g, cx + 9, y + 11, 1, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
        hits.add(cx, y + 2, 18, 18, () -> {
            UiButton.playClick();
            closeDetail();
        });
        int ox = cx - 20;
        boolean oHovered = UiRender.inside(mx, my, ox, y + 2, 18, 18);
        if (oHovered) {
            UiRender.roundRect(g, ox, y + 2, 18, 18, 3, Theme.SURFACE_HOVER);
            showTooltip(trs("detail.expand"));
        }
        Icon.GRID.drawCentered(g, ox + 9, y + 11, 1, oHovered ? Theme.TEXT : Theme.TEXT_MUTED);
        hits.add(ox, y + 3, 18, 18, () -> {
            // Full width as a page of its own
            CraftShotPostView moved = detail;
            detail = null;
            push(moved);
        });
        UiRender.divider(g, x, x + w, y + DETAIL_BAR_H - 1, Theme.DIVIDER);
    }

    @Override
    protected void drawForeground(Gfx g, int mouseX, int mouseY) {
        if (emojiPicker.isOpen()) emojiPicker.draw(g, this.font, mouseX, mouseY);
    }

    @Override
    protected boolean foregroundContains(double mouseX, double mouseY) {
        return emojiPicker.contains(mouseX, mouseY);
    }

    @Override
    protected void drawOverlay(Gfx g, int mouseX, int mouseY) {
        if (viewer != null) viewer.draw(g, mouseX, mouseY, this.width, this.height);
    }

    private int promptX, promptY;
    private static final int PROMPT_W = 260, PROMPT_H = 74;

    private void drawPrompt(Gfx g, int mx, int my) {
        promptX = (this.width - PROMPT_W) / 2;
        promptY = (this.height - PROMPT_H) / 2;
        UiRender.fill(g, 0, 0, this.width, this.height, 0x90000000);
        UiRender.shadow(g, promptX, promptY, PROMPT_W, PROMPT_H, 5, 4);
        UiRender.card(g, promptX, promptY, PROMPT_W, PROMPT_H, 5, Theme.WINDOW, Theme.BORDER_STRONG);
        UiRender.text(g, this.font, prompt.title().copy().withStyle(s -> s.withBold(true)), promptX + 12, promptY + 10, Theme.TEXT);
        promptField.setBounds(promptX + 12, promptY + 24, PROMPT_W - 24, 18);
        promptField.draw(g, mx, my);
        String count = promptField.getValue().length() + " / " + prompt.maxLength();
        UiRender.textRight(g, this.font, count, promptX + PROMPT_W - 12, promptY + 10, Theme.TEXT_MUTED);
        int bw = (PROMPT_W - 24 - 6) / 2;
        cancelPrompt.bounds(promptX + 12, promptY + PROMPT_H - 26, bw, 18).draw(g, this.font, mx, my);
        savePrompt.bounds(promptX + 12 + bw + 6, promptY + PROMPT_H - 26, bw, 18).draw(g, this.font, mx, my);
    }

    private final UiButton cancelPrompt = new UiButton(Component.translatable("gui.cancel"), null, UiButton.Style.SECONDARY, () -> closePrompt(false));
    private final UiButton savePrompt = new UiButton(Component.translatable("screen.craftproxy.craftshot.save"), Icon.CHECK, UiButton.Style.PRIMARY, () -> closePrompt(true));

    // =====================================================================================
    // Post cards (feeds, profiles)
    // =====================================================================================

    static final int CARD_PAD = 8;
    private static final int CARD_HEADER_H = 30;
    private static final int REPOST_LINE_H = 13;
    private static final int ACTIONS_H = 20;
    private static final int FEED_TEXT_LINES = 5;

    /** The image box of a card: 16:9, but never so high that header, image and actions do not fit on screen together. */
    int imageHeight(int w) {
        return Math.min(w * 9 / 16, maxCardImageHeight());
    }

    private int maxCardImageHeight() {
        return Math.max(90, bodyH - 16 - CARD_HEADER_H - ACTIONS_H - 4 - 2 * CraftShotText.LINE_H);
    }

    /** Card width in a list {@code available} wide: narrower on low screens, so the image keeps a sensible shape. */
    int cardWidth(int available) {
        int w = Math.min(CraftShotFeedView.CARD_MAX_W, available - 24);
        return Math.min(w, Math.max(300, maxCardImageHeight() * 16 / 9 + 2));
    }

    /** Height of a post card of width {@code w}. */
    int cardHeight(Post post, int w) {
        int h = post.reposted_by != null ? REPOST_LINE_H : 0;
        h += CARD_HEADER_H;
        List<CraftShotText.Line> lines = CraftShotText.layout(this.font, post.text, w - CARD_PAD * 2);
        if (!lines.isEmpty()) h += Math.min(lines.size(), FEED_TEXT_LINES) * CraftShotText.LINE_H + (lines.size() > FEED_TEXT_LINES ? 10 : 0) + 6;
        if (post.voice) h += 22;
        if (!post.images().isEmpty()) h += imageHeight(w - 2);
        return h + ACTIONS_H + 4;
    }

    /** Starts loading the card image ahead of time, so it is ready when scrolled into view. */
    void prefetch(Post post, int w) {
        if (post.images().isEmpty()) return;
        int index = Math.min(galleryIndex.getOrDefault(post.guid, 0), post.images().size() - 1);
        ChatImages.remote(post.images().get(index).thumb(), (w - 2) * guiScale());
    }

    /** Draws a post card; returns its height. Click targets are only registered while visible. */
    int drawCard(Gfx g, Post post, int x, int y, int w, int mx, int my) {
        int h = cardHeight(post, w);
        boolean hovered = UiRender.inside(mx, my, x, y, w, h);
        // The post open in the panel beside the list stays marked, so the list keeps its place
        boolean open = detail != null && post.guid.equals(detail.guid);
        UiRender.card(g, x, y, w, h, 5, Theme.SURFACE, open ? Theme.ACCENT : hovered ? Theme.BORDER_STRONG : Theme.BORDER);
        // The whole card opens the post; the parts below register their own targets on top
        hits.add(x, y, w, h, (cx, cy) -> showPost(post.guid, post), (cx, cy) -> openPostMenu(post, cx, cy));

        int cy = y;
        if (post.reposted_by != null) {
            Icon.REPOST.draw(g, x + CARD_PAD, cy + 5, 1, Theme.TEXT_MUTED);
            String by = trs("card.reposted_by", post.reposted_by.username());
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, by, w - 30), x + CARD_PAD + 11, cy + 5, Theme.TEXT_MUTED);
            String name = post.reposted_by.username();
            hits.add(x + CARD_PAD + 11, cy + 4, Math.min(w - 30, this.font.width(by)), 10, () -> showProfile(name));
            cy += REPOST_LINE_H;
        }
        drawPostHeader(g, post, x, cy, w, mx, my);
        cy += CARD_HEADER_H;

        List<CraftShotText.Line> lines = CraftShotText.layout(this.font, post.text, w - CARD_PAD * 2);
        if (!lines.isEmpty()) {
            cy += CraftShotText.draw(this, g, lines, x + CARD_PAD, cy, Theme.TEXT, FEED_TEXT_LINES, mx, my);
            if (lines.size() > FEED_TEXT_LINES) {
                UiRender.text(g, this.font, trs("card.more"), x + CARD_PAD, cy, Theme.TEXT_MUTED);
                cy += 10;
            }
            cy += 6;
        }
        if (post.voice) {
            cy += drawVoice(g, post, x + CARD_PAD, cy, mx, my);
        }
        if (!post.images().isEmpty()) {
            int ih = imageHeight(w - 2);
            drawGallery(g, post, x + 1, cy, w - 2, ih, mx, my, false);
            cy += ih;
        }
        drawActions(g, post, x, cy, w, mx, my);
        return h;
    }

    int drawVoice(Gfx g, Post post, int x, int y, int mx, int my) {
        String label = trs("card.voice");
        int w = this.font.width(label) + 22;
        boolean hovered = UiRender.inside(mx, my, x, y, w, 16);
        UiRender.roundRect(g, x, y, w, 16, 4, hovered ? Theme.ACCENT_HOVER : Theme.ACCENT_DIM);
        Icon.PLAY.draw(g, x + 6, y + 6, 1, Theme.TEXT);
        UiRender.text(g, this.font, label, x + 15, y + 4, Theme.TEXT);
        hits.add(x, y, w, 16, () -> openLink(post.url));
        if (hovered) showTooltip(trs("card.voice_tooltip"));
        return 22;
    }

    /** Head, name, time and server of a post. */
    void drawPostHeader(Gfx g, Post post, int x, int y, int w, int mx, int my) {
        User author = post.author;
        String name = author != null ? author.username() : "?";
        Identifier skin = author != null ? SkinManager.getSkin(name, author.uuid()).get().texture() : null;
        UiRender.head(g, skin, x + CARD_PAD, y + 7, 18, Theme.SURFACE);
        hits.add(x + CARD_PAD, y + 7, 18, 18, () -> profileFromPost(post, name));

        Component nameText = Component.literal(name).withStyle(s -> s.withBold(true));
        int nameW = Math.min(this.font.width(nameText), w - 60);
        boolean nameHovered = UiRender.inside(mx, my, x + 31, y + 6, nameW, 10);
        UiRender.text(g, this.font, nameText, x + 31, y + 7, nameHovered ? Theme.ACCENT_HOVER : Theme.TEXT);
        hits.add(x + 31, y + 6, nameW, 10, () -> profileFromPost(post, name));

        String meta = ago(post.created_at);
        UiRender.text(g, this.font, meta, x + 31, y + 18, Theme.TEXT_MUTED);
        if (post.server != null) {
            int sx = x + 31 + this.font.width(meta + " · ");
            UiRender.text(g, this.font, "·", x + 31 + this.font.width(meta + " "), y + 18, Theme.TEXT_MUTED);
            String server = UiRender.ellipsize(this.font, post.server, x + w - 30 - sx);
            boolean serverHovered = UiRender.inside(mx, my, sx, y + 17, this.font.width(server), 10);
            UiRender.text(g, this.font, server, sx, y + 18, serverHovered ? Theme.ACCENT_HOVER : Theme.TEXT_SECONDARY);
            if (post.server_hidden) Icon.LOCK.draw(g, sx + this.font.width(server) + 3, y + 18, 1, Theme.TEXT_MUTED);
            if (serverHovered) {
                String block = joinBlockReason(post.server);
                showTooltip(post.server_hidden ? trs("server.only_you") : block != null ? block : trs("join.tooltip", post.server));
            }
            String serverAddress = post.server;
            hits.add(sx, y + 17, this.font.width(server), 10, (cx, cy) -> {
                if (joinBlockReason(serverAddress) == null) joinServer(serverAddress, null);
            }, (cx, cy) -> menu(new ContextMenu().header(serverAddress)
                    .add(Component.translatable("screen.craftproxy.social.menu.copy_server").getString(), Icon.COPY, () -> copy(serverAddress)), cx, cy));
        }

        // More menu
        int mxBtn = x + w - 20;
        boolean moreHovered = UiRender.inside(mx, my, mxBtn, y + 8, 14, 16);
        if (moreHovered) UiRender.roundRect(g, mxBtn, y + 8, 14, 16, 3, Theme.SURFACE_HOVER);
        Icon.MORE.drawCentered(g, mxBtn + 7, y + 16, 1, moreHovered ? Theme.TEXT : Theme.TEXT_MUTED);
        hits.add(mxBtn, y + 8, 14, 16, (cx, cy) -> openPostMenu(post, cx, cy), (cx, cy) -> openPostMenu(post, cx, cy));
    }

    /**
     * The images of a post: cropped to the box in the feed ({@code fit} false), or whole on the detail page.
     * Double click likes, arrows and dots page through a gallery, a click opens the full-screen view.
     */
    void drawGallery(Gfx g, Post post, int x, int y, int w, int h, int mx, int my, boolean fit) {
        List<CraftShotApi.Image> images = post.images();
        int index = Math.min(galleryIndex.getOrDefault(post.guid, 0), images.size() - 1);
        CraftShotApi.Image image = images.get(index);
        ChatImages.Handle handle = ChatImages.remote(fit ? image.full() : image.thumb(), Math.min(ChatImages.MAX_SIDE, Math.max(w, h) * guiScale()));
        UiRender.fill(g, x, y, x + w, y + h, 0xFF0B0D11);
        if (handle.ready()) {
            if (image.pixelWidth() <= 0 && handle.sourceWidth() > 0) loadedSizes.put(image.guid(), new int[]{handle.sourceWidth(), handle.sourceHeight()});
            if (fit) {
                float scale = Math.min(w / (float) handle.sourceWidth(), h / (float) handle.sourceHeight());
                int iw = Math.max(1, Math.round(handle.sourceWidth() * scale));
                int ih = Math.max(1, Math.round(handle.sourceHeight() * scale));
                g.blit(handle.texture(), x + (w - iw) / 2, y + (h - ih) / 2, 0.0F, 0.0F, iw, ih, handle.width(), handle.height(), handle.width(), handle.height());
            } else {
                UiRender.imageCover(g, handle.texture(), handle.width(), handle.height(), x, y, w, h);
            }
        } else if (handle.status() == ChatImages.Status.FAILED) {
            Icon.IMAGE.drawCentered(g, x + w / 2, y + h / 2, 2, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
        }
        // Prefetch the neighbours of a gallery
        if (images.size() > 1) {
            ChatImages.remote((fit ? images.get((index + 1) % images.size()).full() : images.get((index + 1) % images.size()).thumb()),
                    Math.min(ChatImages.MAX_SIDE, Math.max(w, h) * guiScale()));
        }

        boolean hovered = UiRender.inside(mx, my, x, y, w, h);
        hits.add(x, y, w, h, (cx, cy) -> imageClicked(post, index), (cx, cy) -> openPostMenu(post, cx, cy));

        if (images.size() > 1) {
            // Dots and counter
            int dots = Math.min(images.size(), 10);
            int dx = x + w / 2 - (dots * 6) / 2;
            for (int i = 0; i < dots; i++) {
                UiRender.roundRect(g, dx + i * 6, y + h - 8, 4, 4, 2, i == index ? 0xFFFFFFFF : 0x80FFFFFF);
            }
            String counter = (index + 1) + "/" + images.size();
            int cw = this.font.width(counter) + 8;
            UiRender.roundRect(g, x + w - cw - 5, y + 5, cw, 12, 4, 0xB0000000);
            UiRender.text(g, this.font, counter, x + w - cw - 1, y + 7, Theme.TEXT);
            if (hovered) {
                galleryArrow(g, post, x + 4, y + h / 2 - 9, -1, mx, my);
                galleryArrow(g, post, x + w - 22, y + h / 2 - 9, 1, mx, my);
            }
        }

        Long at = heartAt.get(post.guid);
        if (at != null) {
            long age = System.currentTimeMillis() - at;
            if (age > HEART_MS) {
                heartAt.remove(post.guid);
            } else {
                float t = age / (float) HEART_MS;
                float pop = Anim.easeOutCubic(Math.min(1.0F, t * 3.0F));
                int scale = 3 + Math.round(3 * pop);
                float savedAlpha = UiRender.alpha;
                UiRender.alpha = savedAlpha * (t < 0.6F ? 1.0F : 1.0F - (t - 0.6F) / 0.4F);
                Icon.HEART_FILLED.drawCentered(g, x + w / 2 + 1, y + h / 2 + 1, scale, 0x80000000);
                Icon.HEART_FILLED.drawCentered(g, x + w / 2, y + h / 2, scale, Theme.DANGER_HOVER);
                UiRender.alpha = savedAlpha;
            }
        }
    }

    private void galleryArrow(Gfx g, Post post, int x, int y, int step, int mx, int my) {
        boolean hovered = UiRender.inside(mx, my, x, y, 18, 18);
        UiRender.roundRect(g, x, y, 18, 18, 9, hovered ? 0xE0FFFFFF : 0xA0FFFFFF);
        (step < 0 ? Icon.CHEVRON_LEFT : Icon.CHEVRON_RIGHT).drawCentered(g, x + 9, y + 9, 1, 0xFF111318);
        hits.add(x, y, 18, 18, () -> stepGallery(post, step));
    }

    void stepGallery(Post post, int step) {
        int size = post.images().size();
        if (size < 2) return;
        galleryIndex.put(post.guid, Math.floorMod(galleryIndex.getOrDefault(post.guid, 0) + step, size));
    }

    int galleryIndex(Post post) {
        return Math.min(galleryIndex.getOrDefault(post.guid, 0), Math.max(0, post.images().size() - 1));
    }

    void setGalleryIndex(Post post, int index) {
        galleryIndex.put(post.guid, index);
    }

    /** One click opens the image, a second one quickly after likes it (like double tap). */
    private void imageClicked(Post post, int index) {
        long now = System.currentTimeMillis();
        if (post.guid.equals(lastImageClick) && now - lastImageClickAt < DOUBLE_CLICK_MS) {
            lastImageClick = null;
            pendingOpen = null;
            toggleLike(post, true);
            return;
        }
        lastImageClick = post.guid;
        lastImageClickAt = now;
        pendingOpen = () -> openViewer(post, index);
        pendingOpenAt = now;
    }

    /** The single-click action of an image waits until a double click can no longer come. */
    private Runnable pendingOpen;
    private long pendingOpenAt;

    @Override
    public void tick() {
        super.tick();
        CraftShotTelemetry.tick();
        if (pendingOpen != null && System.currentTimeMillis() - pendingOpenAt >= DOUBLE_CLICK_MS) {
            Runnable action = pendingOpen;
            pendingOpen = null;
            action.run();
        }
    }

    /** Width and height of an image without a size in the post, once it has loaded; else {@code null}. */
    int[] loadedSize(CraftShotApi.Image image) {
        return image.guid() == null ? null : loadedSizes.get(image.guid());
    }

    void showHeart(Post post) {
        heartAt.put(post.guid, System.currentTimeMillis());
    }

    Long heartStarted(Post post) {
        return heartAt.get(post.guid);
    }

    /** Like, comment, repost, send; save on the right. */
    void drawActions(Gfx g, Post post, int x, int y, int w, int mx, int my) {
        int ax = x + CARD_PAD - 3;
        int ay = y + 2;
        ax = actionButton(g, "like", post.liked ? Icon.HEART_FILLED : Icon.HEART, post.liked ? Theme.DANGER_HOVER : Theme.TEXT_SECONDARY,
                post.likes, ax, ay, mx, my, trs(post.liked ? "action.unlike" : "action.like"), () -> toggleLike(post, false),
                post.likes > 0 ? () -> showLikes(post) : null);
        ax = actionButton(g, "comment", Icon.CHAT, Theme.TEXT_SECONDARY, post.comments, ax, ay, mx, my, trs("action.comment"),
                () -> showPost(post.guid, post), null);
        ax = actionButton(g, "repost", Icon.REPOST, post.reposted ? Theme.SUCCESS_HOVER : Theme.TEXT_SECONDARY, post.reposts, ax, ay, mx, my,
                trs(post.reposted ? "action.unrepost" : "action.repost"), () -> toggleRepost(post), null);
        actionButton(g, "send", Icon.SEND, Theme.TEXT_SECONDARY, -1, ax, ay, mx, my, trs("action.send"), () -> sharePost(post), null);
        actionButton(g, "save", post.saved ? Icon.BOOKMARK_FILLED : Icon.BOOKMARK, post.saved ? Theme.ACCENT_HOVER : Theme.TEXT_SECONDARY, -1,
                x + w - CARD_PAD - 14, ay, mx, my, trs(post.saved ? "action.unsave" : "action.save"), () -> toggleSave(post), null);
    }

    /** Icon with an optional count; returns the x after it. A click on the count opens {@code onCount}. */
    private int actionButton(Gfx g, String key, Icon icon, int color, int count, int x, int y, int mx, int my, String tooltip,
                             Runnable onClick, Runnable onCount) {
        String label = count > 0 ? compact(count) : "";
        int iconW = icon.width + 8;
        int w = iconW + (label.isEmpty() ? 0 : this.font.width(label) + 3);
        boolean hovered = UiRender.inside(mx, my, x, y, iconW, 16);
        if (hovered) {
            UiRender.roundRect(g, x, y, iconW, 16, 3, Theme.SURFACE_HOVER);
            showTooltip(tooltip);
        }
        icon.drawCentered(g, x + iconW / 2, y + 8, 1, hovered ? Theme.mix(color, Theme.TEXT, 0.4F) : color);
        hits.add(x, y, iconW, 16, () -> {
            UiButton.playClick();
            onClick.run();
        });
        if (!label.isEmpty()) {
            int lx = x + iconW;
            boolean countHovered = onCount != null && UiRender.inside(mx, my, lx, y, this.font.width(label) + 3, 16);
            UiRender.text(g, this.font, label, lx, y + 4, countHovered ? Theme.TEXT : Theme.TEXT_SECONDARY);
            if (onCount != null) {
                hits.add(lx, y, this.font.width(label) + 3, 16, onCount);
                if (countHovered) showTooltip(trs("action.likes_list"));
            }
        }
        return x + w + 6;
    }

    static String compact(int count) {
        if (count < 1000) return Integer.toString(count);
        if (count < 10_000) return String.format(Locale.ROOT, "%.1fk", count / 1000.0).replace(".0k", "k");
        return (count / 1000) + "k";
    }

    /** "now", "5 min", "3 h", "2 d", then the date. */
    static String ago(String iso) {
        Instant then = parseTime(iso);
        if (then == null) return "";
        try {
            long seconds = Math.max(0, Duration.between(then, Instant.now()).getSeconds());
            if (seconds < 60) return trs("time.now");
            if (seconds < 3600) return trs("time.minutes", seconds / 60);
            if (seconds < 86400) return trs("time.hours", seconds / 3600);
            if (seconds < 7 * 86400) return trs("time.days", seconds / 86400);
            return then.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
        } catch (RuntimeException e) {
            return "";
        }
    }

    static String date(String iso) {
        Instant then = parseTime(iso);
        if (then == null) return "";
        return then.atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag(CraftShotApi.language())));
    }

    /** ISO 8601 with an offset or Z; a time without a zone counts as UTC. */
    private static Instant parseTime(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return java.time.OffsetDateTime.parse(iso).toInstant();
        } catch (RuntimeException ignored) {
        }
        try {
            return java.time.LocalDateTime.parse(iso.replace(' ', 'T')).toInstant(java.time.ZoneOffset.UTC);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    // --- People rows (lists, search, likes) ---

    static final int PERSON_H = 26;

    /** A player row with head, name and a follow button; a click opens the profile. */
    void drawPerson(Gfx g, User user, int x, int y, int w, int mx, int my, Runnable onFollowChanged) {
        boolean hovered = UiRender.inside(mx, my, x, y, w, PERSON_H);
        float t = hover.update("person:" + user.id() + ":" + y, hovered);
        if (t > 0.01F) UiRender.roundRect(g, x, y + 1, w, PERSON_H - 2, 4, Theme.withAlpha(Theme.SURFACE_HOVER, Math.round(255 * t)));
        Identifier skin = SkinManager.getSkin(user.username(), user.uuid()).get().texture();
        UiRender.head(g, skin, x + 5, y + 4, 18, Theme.WINDOW);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, user.username(), w - 100), x + 30, y + 9, Theme.TEXT);
        hits.add(x, y, w, PERSON_H, (cx, cy) -> showProfile(user.username()), (cx, cy) -> menu(new ContextMenu().header(user.username())
                .add(trs("menu.profile", user.username()), Icon.USER, () -> showProfile(user.username()))
                .also(m -> {
                    if (isFriend(user.id())) m.add(Component.translatable("screen.craftproxy.social.menu.message").getString(), Icon.CHAT, () -> message(user));
                })
                .add(Component.translatable("screen.craftproxy.social.menu.copy_name").getString(), Icon.COPY, () -> copy(user.username())), cx, cy));
        if (user.id() != CraftShotApi.myUserId() && user.following() != null) {
            boolean following = user.isFollowed();
            Component label = tr(following ? "profile.following" : "profile.follow");
            int bw = UiButton.widthFor(this.font, label, null);
            int bx = x + w - bw - 5;
            boolean bHovered = UiRender.inside(mx, my, bx, y + 5, bw, 16);
            int bg = following ? (bHovered ? Theme.SURFACE_ACTIVE : Theme.SURFACE) : (bHovered ? Theme.ACCENT_HOVER : Theme.ACCENT);
            UiRender.card(g, bx, y + 5, bw, 16, 3, bg, following ? Theme.BORDER_STRONG : 0);
            UiRender.textCentered(g, this.font, label.getString(), bx + bw / 2, y + 9, following ? Theme.TEXT_SECONDARY : Theme.TEXT_ON_ACCENT);
            hits.add(bx, y + 5, bw, 16, () -> {
                UiButton.playClick();
                run("follow:" + user.username(), () -> CraftShotApi.follow(user.username(), !following), result -> {
                    if (onFollowChanged != null) onFollowChanged.run();
                });
            });
        }
    }

    /** Centered muted text; returns its height. */
    int drawEmpty(Gfx g, String text, int x, int y, int w) {
        List<net.minecraft.util.FormattedCharSequence> lines = this.font.split(Component.literal(text), Math.max(40, w - 40));
        for (int i = 0; i < lines.size(); i++) {
            int lw = this.font.width(lines.get(i));
            UiRender.text(g, this.font, lines.get(i), x + (w - lw) / 2, y + i * 10, Theme.TEXT_MUTED);
        }
        return lines.size() * 10;
    }

    /** A centered primary button under an empty state, so it leads somewhere. */
    void drawCta(Gfx g, Component label, Icon icon, int x, int y, int w, int mx, int my, Runnable action) {
        int bw = UiButton.widthFor(this.font, label, icon);
        int bx = x + (w - bw) / 2;
        boolean hovered = UiRender.inside(mx, my, bx, y, bw, 18);
        UiRender.roundRect(g, bx, y, bw, 18, 4, hovered ? Theme.ACCENT_HOVER : Theme.ACCENT);
        int contentW = this.font.width(label) + (icon != null ? icon.width + 4 : 0);
        int cx = bx + (bw - contentW) / 2;
        if (icon != null) {
            icon.draw(g, cx, y + 9 - icon.height / 2, 1, Theme.TEXT_ON_ACCENT);
            cx += icon.width + 4;
        }
        UiRender.text(g, this.font, label, cx, y + 5, Theme.TEXT_ON_ACCENT);
        hits.add(bx, y, bw, 18, () -> {
            UiButton.playClick();
            action.run();
        });
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    @Override
    protected boolean onEscape() {
        if (viewer != null) {
            closeViewer();
            return true;
        }
        if (prompt != null) {
            closePrompt(false);
            return true;
        }
        if (emojiPicker.isOpen()) {
            emojiPicker.close();
            return true;
        }
        CraftShotView view = top();
        if (detail != null && detail.key(InputConstants.KEY_ESCAPE)) return true;
        if (view != null && view.key(InputConstants.KEY_ESCAPE)) return true;
        if (detail != null) {
            closeDetail();
            return true;
        }
        return back();
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        CraftShotTelemetry.activity();
        lastMouseX = mx;
        lastMouseY = my;
        // The mouse's back button: closes the panel, else one page back
        if (button == 3 && viewer == null && prompt == null && !hasOverlay()) {
            if (detail != null) closeDetail();
            else back();
            return true;
        }
        if (viewer != null) {
            viewer.click(mx, my, button);
            return true;
        }
        if (prompt != null) {
            if (cancelPrompt.click(mx, my) || savePrompt.click(mx, my)) return true;
            if (promptField.box.isMouseOver(mx, my)) return false;
            if (clickField(promptField, mx, my)) return true;
            if (!UiRender.inside(mx, my, promptX, promptY, PROMPT_W, PROMPT_H)) closePrompt(false);
            return true;
        }
        if (emojiPicker.isOpen()) {
            if (emojiPicker.contains(mx, my)) {
                emojiPicker.click(mx, my);
                return true;
            }
            emojiPicker.close();
        }
        for (UiTextField field : fields) {
            if (ClientCompat.isVisible(field.box) && field.box.isMouseOver(mx, my)) return false;
            if (ClientCompat.isVisible(field.box) && clickField(field, mx, my)) return true;
        }
        if (model != null && ClientCompat.isVisible(model) && model.isMouseOver(mx, my)) return false;
        if (detail != null && detail.clicked(mx, my, button)) return true;
        CraftShotView view = top();
        if (view != null && view.clicked(mx, my, button)) return true;
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        if (detail != null && detail.dragged(my)) return true;
        CraftShotView view = top();
        return view != null && view.dragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        if (detail != null) detail.released();
        CraftShotView view = top();
        if (view != null) view.released();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        CraftShotTelemetry.activity();
        if (viewer != null || prompt != null) return true;
        if (emojiPicker.isOpen() && emojiPicker.scroll(mx, my, amount)) return true;
        if (detail != null && detail.scrolled(mx, my, amount)) return true;
        CraftShotView view = top();
        return view != null && view.scrolled(mx, my, amount);
    }

    @Override
    protected boolean onKey(int key) {
        CraftShotTelemetry.activity();
        if (viewer != null) return viewer.key(key);
        if (prompt != null) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                closePrompt(true);
                return true;
            }
            return false;
        }
        if (detail != null && detail.key(key)) return true;
        CraftShotView view = top();
        return view != null && view.key(key);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
