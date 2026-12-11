package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.chat.Emojis;
import net.craftproxy.mod.client.chat.LinkPreviews;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.craftshot.CraftShotLinks;
import net.craftproxy.mod.client.craftshot.CraftShotNotifications;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.compat.FileDialogs;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.images.ClipboardImages;
import net.craftproxy.mod.client.images.ImageCodec;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.managers.FriendManager.WorldInviteDto;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.craftproxy.mod.client.social.WorldInvites;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.EmojiPicker;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ImageViewer;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.utils.SkinManager;
import net.craftproxy.mod.client.voice.CallSession;
import net.craftproxy.mod.client.voice.Calls;
import net.craftproxy.mod.client.voice.MicCapture;
import net.craftproxy.mod.client.voice.VoicePlayer;
import net.craftproxy.mod.client.voice.Wav;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Social hub: friend list with search, requests, world invites and group chats on the left, the chat
 * with the selected friend or group on the right. Right-clicking a friend or group opens a context menu.
 * Creating and managing a group happens in the chat pane ({@link GroupView}).
 */
public class SocialScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.social.";
    private static final Identifier FRIENDS_ICON = CraftProxy.id("textures/gui/icon_friends.png");

    private static SocialScreen INSTANCE;

    public static SocialScreen getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new SocialScreen();
        }
        return INSTANCE;
    }

    /** Opens the social screen with the conversation {@code friendId} (a friend or a group key) selected (toast click). */
    public static void openChat(int friendId) {
        SocialScreen screen = getInstance();
        if (ClientCompat.currentScreen() != screen) {
            ClientCompat.setScreen(screen);
        }
        screen.openConversation(friendId);
    }

    /**
     * Opens the social screen to send {@code image} (a screenshot) in a chat: the player picks the friend
     * or group, and the image waits in that chat's composer like any attached image (a DM, not a public post).
     */
    public static void shareImage(Path image) {
        SocialScreen screen = getInstance();
        if (ClientCompat.currentScreen() != screen) {
            ClientCompat.setScreen(screen);
        }
        screen.startShare(image);
    }

    /**
     * Opens the social screen to send {@code text} (a CraftShot post link) in a chat: the player picks the friend
     * or group, and the text waits in that chat's composer.
     */
    public static void shareText(String text) {
        SocialScreen screen = getInstance();
        if (ClientCompat.currentScreen() != screen) {
            ClientCompat.setScreen(screen);
        }
        screen.startShare(null);
        screen.pendingShareText = text;
    }

    private void startShare(Path image) {
        if (chatField == null) return;
        closeGroupView();
        stopEditing();
        clearTextSelection();
        if (selectedFriendId >= 0) drafts.put(selectedFriendId, chatField.getValue());
        selectedFriendId = -1;
        pendingShare = image;
        pendingShareText = null;
    }

    // --- Layout constants ---
    private static final int SECTION_H = 18;
    private static final int FRIEND_H = 26;
    private static final int INVITE_H = 32;
    private static final int EMPTY_H = 40;
    private static final int ADD_H = 58;
    private static final int CHIP_H = 14;
    private static final int CHAT_HEADER_H = 36;
    /** Sender name above the first bubble of a run in group chats. */
    private static final int SENDER_H = 11;
    /** Row of reaction chips under a bubble. */
    private static final int REACTION_H = 14;
    private static final int GROUP_ROW_H = 22;
    private static final int COMPOSER_H = 20;
    private static final int ATTACH_STRIP_H = 38;
    private static final int ATTACH_TILE = 32;
    /** Bar above the composer while a message is selected or edited. */
    private static final int MESSAGE_BAR_H = 18;
    /** Link preview card under a message text. */
    private static final int CARD_MAX_W = 220;
    private static final int CARD_THUMB = 36;
    /** Largest single image preview in a message; several images become square tiles. */
    private static final int THUMB_MAX_W = 150;
    private static final int THUMB_MAX_H = 110;
    private static final int TILE = 54;
    /** Voice message player inside a bubble. */
    private static final int VOICE_W = 130;
    private static final int VOICE_H = 20;
    /** Shorter recordings are a slip of the mouse, not a message. */
    private static final int MIN_VOICE_MS = 500;
    /** Bar under the chat header while a call or ring is going on. */
    private static final int CALL_H = 30;
    /** A call log entry in the chat. */
    private static final int CALL_LINE_H = 14;
    private static final int SEARCH_BAR_H = 20;
    private static final int HIT_CHAT_H = 16;
    /** Files larger than this are not even read (the upload limit is far lower). */
    private static final long MAX_IMAGE_FILE_BYTES = 64L * 1024 * 1024;
    private static final long GROUP_WINDOW_MS = 3 * 60 * 1000L;
    private static final long STATUS_REFRESH_INTERVAL_MS = 5000L;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    // --- Data ---
    private final List<UserDto> friends = new CopyOnWriteArrayList<>();
    private final List<UserDto> requests = new CopyOnWriteArrayList<>();
    private final List<WorldInviteDto> worldInvites = new CopyOnWriteArrayList<>();
    private final Map<String, Boolean> onlineStatusByName = new ConcurrentHashMap<>();
    private final Map<String, String> lastSeenByName = new ConcurrentHashMap<>();
    /** Since when an online friend gave no input (CraftProxy only); absent while active. */
    private final Map<String, Instant> afkSinceByName = new ConcurrentHashMap<>();
    /** Server an online friend plays on, as far as they share it. */
    private final Map<String, String> serverByName = new ConcurrentHashMap<>();
    private final Map<String, Long> statusFetchAtMillis = new ConcurrentHashMap<>();
    private final Set<String> inFlightStatusFetches = ConcurrentHashMap.newKeySet();

    private Consumer<List<UserDto>> friendsListener;
    private Consumer<List<UserDto>> requestsListener;
    private Consumer<List<WorldInviteDto>> worldInvitesListener;
    private Consumer<Integer> chatListener;

    // --- State ---
    private int selectedFriendId = -1;
    /** CraftProxy players on this server shown in the "here" section, by CraftShot user id. */
    private final Map<Integer, ModBadgeManager.BadgeUser> hereById = new HashMap<>();
    // The search field doubles as "add friend" input after the add button focused it.
    private boolean addHintMode;
    private boolean scrollChatToBottom = true;
    private int lastMessageCount = -1;
    private final Set<String> collapsedSections = new HashSet<>();
    /** Chip above the chat list; remembered across restarts. */
    private ChatFilter chatFilter = ClientSettings.getChoice(FILTER_KEY, ChatFilter.ALL);
    /** Sidebar shrunk to a narrow rail of chat avatars, so the chat gets the room; remembered across restarts. */
    private boolean sidebarCollapsed = ClientSettings.getChoice(SIDEBAR_KEY, SidebarMode.EXPANDED) == SidebarMode.COLLAPSED;
    private final Map<Integer, String> drafts = new HashMap<>();
    // Images waiting for the next message, per conversation like the drafts.
    private final Map<Integer, List<ChatAttachment>> pendingImages = new HashMap<>();
    private int preparingImages;
    private boolean uploading;
    private int lastContentH = -1;
    private ImageViewer viewer;
    private boolean composerHasImageButton;
    /** Text selected with the mouse inside one message: [min(anchor, focus), max(anchor, focus)) of its text. */
    private String selMessageId;
    private int selAnchor;
    private int selFocus;
    private boolean selecting;
    /** Link under the mouse when the press started; opened on release unless the mouse dragged a selection. */
    private String pressLink;
    private String lastClickMessage;
    private int lastClickOffset;
    private long lastClickAt;
    private int clickCount;
    /** Where the selectable text of each visible message was drawn this frame. */
    private final Map<String, TextBox> textBoxes = new HashMap<>();
    /** Own message whose text is in the composer for editing; the draft it replaced waits in {@link #editDraft}. */
    private ChatMessage editingMessage;
    private String editDraft;
    private boolean savingEdit;
    /** Emoji for the composer, or for reacting to {@link #reactingTo}. */
    private final EmojiPicker emojiPicker = new EmojiPicker();
    /** Where the last click went, so menus opened from a menu entry appear there too. */
    private double lastMouseX, lastMouseY;
    /** Screenshot waiting for the player to pick the chat it goes to (from the screenshot manager). */
    private Path pendingShare;
    /** Text (a post link) waiting for the player to pick a chat, see {@link #shareText}. */
    private String pendingShareText;

    // --- Search ---
    /** Search bar under the chat header: the hits of the open chat (newest first) and the one shown. */
    private boolean chatSearchOpen;
    private String chatSearchQuery = "";
    private List<ChatMessage> searchHits = List.of();
    private int searchIndex = -1;
    private boolean searchLoading;
    private int searchGeneration;
    /** Message the chat scrolls to as soon as it is laid out (a search hit, maybe still loading). */
    private String jumpTo;
    /** Hit to show when the running chat search returns (opened from the sidebar results). */
    private String searchFocus;
    /** Results of the sidebar search across all chats. */
    private String globalQuery = "";
    private List<ChatMessage> globalHits = List.of();
    private boolean globalLoading;
    private int globalGeneration;
    /** Typing waits this long before it searches. */
    private static final long SEARCH_DELAY_MS = 300;
    private String typedChatSearch = "", typedGlobalSearch = "";
    private long chatSearchTypedAt, globalSearchTypedAt;
    /** Oldest message of the last chat layout and its position: older messages loaded above keep the view in place. */
    private String anchorId;
    private int anchorY;

    /** The chat pane shows the group editor instead of a chat: a new group, or members and name of the selected one. */
    private enum GroupView {CREATE, MANAGE}

    private GroupView groupView;
    /** Friends ticked for a new group. */
    private final Set<Integer> groupPicks = new HashSet<>();
    private boolean groupBusy;

    // --- Layout ---
    private int wx, wy, ww, wh, sideW;
    private int headerBottom;

    // --- Widgets ---
    private UiTextField searchField;
    private UiTextField chatField;
    private UiButton sidebarButton;
    private UiButton closeButton;
    private UiButton settingsButton;
    private UiButton craftShotButton;
    private UiButton addButton;
    private UiButton sendButton;
    private UiButton imageButton;
    private UiButton emojiButton;
    private UiButton micButton;
    private UiButton callButton;
    /** Member under the mouse in the call bar: the mouse wheel changes their volume. */
    private int hoverCallMember = -1;
    /** Voice message being recorded for the conversation {@link #recordingKey}. */
    private MicCapture recording;
    private int recordingKey = -1;
    private boolean composerHasMic;
    private UiButton inviteButton;
    private UiButton moreButton;
    private UiTextField groupNameField;
    private UiTextField chatSearchField;
    private UiButton searchButton;
    private UiButton searchOlderButton;
    private UiButton searchNewerButton;
    private UiButton searchCloseButton;
    private UiButton groupButton;
    private UiButton groupSaveButton;
    private UiButton groupCloseButton;
    private final ScrollArea groupScroll = new ScrollArea();
    private final ScrollArea listScroll = new ScrollArea();
    private final ScrollArea chatScroll = new ScrollArea();
    private final Hits hits = new Hits();
    private final Anim.Group<String> hover = new Anim.Group<>();
    private final Anim chatAppear = new Anim();

    private SocialScreen() {
        super(tr("title"));
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    private static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    private static FriendManager friendManager() {
        return FriendManager.isInitialized() ? FriendManager.getInstance() : null;
    }

    private static ChatService chat() {
        return ChatServices.get();
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================

    @Override
    protected void init() {
        super.init();
        this.ww = Math.min(560, this.width - 16);
        this.wh = Math.min(330, this.height - 16);
        this.wx = (this.width - ww) / 2;
        this.wy = (this.height - wh) / 2;
        this.sideW = sidebarWidth();
        this.headerBottom = wy + Theme.HEADER_HEIGHT;

        registerListeners();

        String search = searchField != null ? searchField.getValue() : "";
        String message = chatField != null ? chatField.getValue() : "";
        String groupName = groupNameField != null ? groupNameField.getValue() : "";
        String chatSearch = chatSearchField != null ? chatSearchField.getValue() : "";

        searchField = new UiTextField(this.font, 32, tr("search.hint"), Icon.SEARCH);
        chatField = new UiTextField(this.font, chat().maxLength(), tr("chat.hint_generic"), null);
        searchField.setValue(search);
        chatField.setValue(message);
        searchField.box.setResponder(value -> listScroll.scrollToTop());
        groupNameField = new UiTextField(this.font, 100, tr("group.name_hint"), Icon.PENCIL);
        groupNameField.setValue(groupName);
        this.addRenderableWidget(searchField.box);
        this.addRenderableWidget(chatField.box);
        this.addRenderableWidget(groupNameField.box);
        chatSearchField = new UiTextField(this.font, 100, tr("search.chat_hint"), Icon.SEARCH);
        chatSearchField.setValue(chatSearch);
        chatSearchField.setVisible(chatSearchOpen);
        this.addRenderableWidget(chatSearchField.box);
        searchButton = UiButton.icon(Icon.SEARCH, UiButton.Style.GHOST, null, this::toggleChatSearch)
                .tooltip(() -> trs("search.chat"));
        searchOlderButton = UiButton.icon(Icon.CHEVRON_UP, UiButton.Style.GHOST, null, () -> stepSearch(1))
                .enabledWhen(() -> searchIndex + 1 < searchHits.size()).tooltip(() -> trs("search.older"));
        searchNewerButton = UiButton.icon(Icon.CHEVRON_DOWN, UiButton.Style.GHOST, null, () -> stepSearch(-1))
                .enabledWhen(() -> searchIndex > 0).tooltip(() -> trs("search.newer"));
        searchCloseButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("search.close"), this::closeChatSearch);

        sidebarButton = UiButton.icon(sidebarCollapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_LEFT, UiButton.Style.GHOST, null,
                this::toggleSidebar).tooltip(() -> trs(sidebarCollapsed ? "sidebar.expand" : "sidebar.collapse"));
        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, () -> ClientCompat.setScreen(null));
        settingsButton = UiButton.icon(Icon.GEAR, UiButton.Style.GHOST, Component.translatable("screen.craftproxy.settings.open").getString(), SettingsScreen::open);
        craftShotButton = new UiButton(Component.literal("CraftShot"), Icon.CAMERA, UiButton.Style.SECONDARY, CraftShotScreen::open)
                .tooltip(() -> Component.translatable("screen.craftproxy.craftshot.open").getString());
        addButton = UiButton.icon(Icon.USER_ADD, UiButton.Style.SECONDARY, null, this::addFromSearch)
                .tooltip(() -> {
                    String name = searchName();
                    if (name.isEmpty()) return trs("add.tooltip");
                    return findFriend(name) != null ? trs("add.tooltip_open", name) : trs("add.tooltip_name", name);
                });
        sendButton = UiButton.icon(Icon.SEND, UiButton.Style.PRIMARY, trs("chat.send"), this::sendChatMessage)
                .enabledWhen(() -> recording != null || (!uploading && preparingImages == 0
                        && (!chatField.getValue().isBlank() || !pending().isEmpty())));
        imageButton = UiButton.icon(Icon.IMAGE, UiButton.Style.GHOST, null, this::pickImages)
                .enabledWhen(() -> !uploading && pending().size() < chat().maxImages())
                .tooltip(() -> trs("chat.attach.tooltip"));
        emojiButton = UiButton.icon(Icon.SMILE, UiButton.Style.GHOST, null, this::toggleComposerEmoji)
                .tooltip(() -> trs("emoji.tooltip"));
        callButton = UiButton.icon(Icon.PHONE, UiButton.Style.SECONDARY, null, () -> {
            String title = chatTitle();
            if (hasChat() && title != null) Calls.start(selectedFriendId, title);
        }).enabledWhen(() -> !Calls.connecting()).tooltip(() -> trs("call.start"));
        micButton = UiButton.icon(Icon.MIC, UiButton.Style.GHOST, null, this::startRecording)
                .enabledWhen(() -> !uploading)
                .tooltip(() -> trs("chat.voice.record"));
        inviteButton = new UiButton(tr("invite.button"), Icon.WORLD, UiButton.Style.PRIMARY, () -> {
            UserDto friend = selectedFriend();
            if (friend != null) inviteFriend(friend);
        }).enabledWhen(() -> {
            UserDto friend = selectedFriend();
            return friend != null && inviteBlockReason(friend) == null;
        }).tooltip(() -> {
            UserDto friend = selectedFriend();
            String reason = friend != null ? inviteBlockReason(friend) : null;
            return reason != null ? reason : trs("invite.tooltip");
        });
        moreButton = UiButton.icon(Icon.MORE, UiButton.Style.GHOST, trs("more"), () -> {
            UserDto friend = selectedFriend();
            ChatGroup group = selectedGroup();
            if (friend != null) openFriendMenu(friend, moreButton.x, moreButton.y + moreButton.h + 2);
            else if (group != null) openGroupMenu(group, moreButton.x, moreButton.y + moreButton.h + 2);
        });
        groupButton = UiButton.icon(Icon.GROUP, UiButton.Style.SECONDARY, null, this::startCreateGroup)
                .enabledWhen(() -> chat().supportsGroups())
                .tooltip(() -> chat().supportsGroups() ? trs("group.new") : trs("group.unavailable"));
        groupSaveButton = new UiButton(tr("group.create"), Icon.CHECK, UiButton.Style.PRIMARY, this::submitGroupView)
                .enabledWhen(this::canSubmitGroupView);
        groupCloseButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("group.close"), this::closeGroupView);

        layoutWidgets();
        addHintMode = false;
        String title = chatTitle();
        if (title != null) chatField.box.setHint(hint(tr("chat.hint", title)));
        scrollChatToBottom = true;
        refreshData();
    }

    /** Width of the sidebar: the rail while collapsed, otherwise about a third of the window. */
    private int sidebarWidth() {
        return sidebarCollapsed ? RAIL_W : Math.max(130, Math.min(180, ww * 36 / 100));
    }

    /** Collapses the sidebar to the avatar rail or expands it again; the chat pane takes the freed room. */
    private void toggleSidebar() {
        setSidebarCollapsed(!sidebarCollapsed);
    }

    private void setSidebarCollapsed(boolean collapsed) {
        if (sidebarCollapsed == collapsed) return;
        sidebarCollapsed = collapsed;
        ClientSettings.setChoice(SIDEBAR_KEY, collapsed ? SidebarMode.COLLAPSED : SidebarMode.EXPANDED);
        sideW = sidebarWidth();
        sidebarButton.setIcon(collapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_LEFT);
        if (collapsed) addHintMode = false;
        listScroll.scrollToTop();
        layoutWidgets();
        // Wrapped lines, bubbles and the scroll position follow the new chat width.
        scrollChatToBottom = chatScroll.isAtBottom();
        lastMessageCount = -1;
    }

    private void layoutWidgets() {
        int sx = wx + 8;
        int sideInner = sideW - 16;
        sidebarButton.bounds(wx + 6, wy + 6, 18, 18);
        searchField.setVisible(!sidebarCollapsed);
        addButton.visible = !sidebarCollapsed;
        groupButton.visible = !sidebarCollapsed;
        closeButton.bounds(wx + ww - 24, wy + 6, 18, 18);
        settingsButton.bounds(closeButton.x - 22, wy + 6, 18, 18);
        int craftShotW = UiButton.widthFor(this.font, Component.literal("CraftShot"), Icon.CAMERA);
        craftShotButton.bounds(settingsButton.x - 6 - craftShotW, wy + 6, craftShotW, 18);
        searchField.setBounds(sx, headerBottom + 8, sideInner - 44, 18);
        groupButton.bounds(sx + sideInner - 40, headerBottom + 8, 18, 18);
        addButton.bounds(sx + sideInner - 18, headerBottom + 8, 18, 18);

        int px = wx + sideW;
        int pw = ww - sideW;
        moreButton.bounds(px + pw - 26, headerBottom + 9, 18, 18);
        int inviteW = UiButton.widthFor(this.font, tr("invite.button"), Icon.WORLD);
        inviteButton.bounds(moreButton.x - 4 - inviteW, headerBottom + 9, inviteW, 18);
        int composerY = wy + wh - COMPOSER_H - 10;
        composerHasImageButton = chat().supportsImages();
        int fieldX = px + 10 + (composerHasImageButton ? 24 : 0);
        imageButton.bounds(px + 10, composerY, 20, COMPOSER_H);
        composerHasMic = chat().supportsVoice();
        chatField.setBounds(fieldX, composerY, px + pw - 10 - 26 - 22 - (composerHasMic ? 22 : 0) - fieldX, COMPOSER_H);
        sendButton.bounds(px + pw - 10 - 22, composerY, 22, COMPOSER_H);
        emojiButton.bounds(sendButton.x - 22, composerY, 20, COMPOSER_H);
        micButton.bounds(emojiButton.x - 22, composerY, 20, COMPOSER_H);

        groupCloseButton.bounds(px + pw - 26, headerBottom + 9, 18, 18);
        int saveW = Math.max(UiButton.widthFor(this.font, tr("group.create"), Icon.CHECK),
                UiButton.widthFor(this.font, tr("group.save"), Icon.CHECK));
        int nameY = headerBottom + CHAT_HEADER_H + 9;
        groupSaveButton.bounds(px + pw - 10 - saveW, nameY, saveW, 18);
        groupNameField.setBounds(px + 10, nameY, groupSaveButton.x - 6 - (px + 10), 18);
    }

    private void registerListeners() {
        FriendManager manager = friendManager();
        unregisterListeners();
        if (manager != null) {
            manager.setScreenOpen(true);
            friendsListener = fresh -> this.minecraft.execute(() -> {
                replace(friends, fresh);
                refreshStatusesForCurrentFriends();
            });
            requestsListener = fresh -> this.minecraft.execute(() -> replace(requests, fresh));
            worldInvitesListener = fresh -> this.minecraft.execute(() -> replace(worldInvites, fresh));
            manager.addFriendsListener(friendsListener);
            manager.addPendingRequestsListener(requestsListener);
            manager.addWorldInvitesListener(worldInvitesListener);
        }
        chatListener = friendId -> this.minecraft.execute(() -> {
            if (friendId == selectedFriendId && ClientCompat.currentScreen() == this) chat().markRead(friendId);
        });
        chat().addListener(chatListener);
    }

    private void unregisterListeners() {
        FriendManager manager = friendManager();
        if (manager != null) {
            if (friendsListener != null) manager.removeFriendsListener(friendsListener);
            if (requestsListener != null) manager.removePendingRequestsListener(requestsListener);
            if (worldInvitesListener != null) manager.removeWorldInvitesListener(worldInvitesListener);
        }
        if (chatListener != null) chat().removeListener(chatListener);
    }

    @Override
    public void removed() {
        super.removed();
        unregisterListeners();
        FriendManager manager = friendManager();
        if (manager != null) manager.setScreenOpen(false);
        if (selectedFriendId >= 0 && chatField != null) drafts.put(selectedFriendId, chatField.getValue());
        pendingShare = null;
        pendingShareText = null;
        emojiPicker.close();
        cancelRecording();
        VoicePlayer.stop();
    }

    private static <T> void replace(List<T> target, List<T> fresh) {
        target.clear();
        target.addAll(fresh);
    }

    private void refreshData() {
        FriendManager manager = friendManager();
        if (manager == null) return;

        replace(friends, manager.getCachedFriends());
        replace(requests, manager.getCachedPendingRequests());
        replace(worldInvites, manager.getCachedWorldInvites());
        refreshStatusesForCurrentFriends();

        manager.getFriends().thenAccept(fresh -> this.minecraft.execute(() -> {
            replace(friends, fresh);
            refreshStatusesForCurrentFriends();
        })).exceptionally(ex -> null);
        manager.getPendingRequests().thenAccept(fresh -> this.minecraft.execute(() -> replace(requests, fresh))).exceptionally(ex -> null);
        manager.getWorldInvites().thenAccept(fresh -> this.minecraft.execute(() -> replace(worldInvites, fresh))).exceptionally(ex -> null);
    }

    private void refreshStatusesForCurrentFriends() {
        Set<String> validNames = new HashSet<>();
        for (UserDto friend : friends) {
            validNames.add(friend.name());
            refreshOnlineStatus(friend.name(), true);
        }
        onlineStatusByName.keySet().removeIf(name -> !validNames.contains(name));
        lastSeenByName.keySet().removeIf(name -> !validNames.contains(name));
        afkSinceByName.keySet().removeIf(name -> !validNames.contains(name));
        serverByName.keySet().removeIf(name -> !validNames.contains(name));
        statusFetchAtMillis.keySet().removeIf(name -> !validNames.contains(name));
        inFlightStatusFetches.removeIf(name -> !validNames.contains(name));
    }

    private void refreshOnlineStatus(String username, boolean force) {
        FriendManager manager = friendManager();
        if (manager == null) return;
        long now = System.currentTimeMillis();
        Long lastFetchedAt = statusFetchAtMillis.get(username);
        if (!force && lastFetchedAt != null && now - lastFetchedAt < STATUS_REFRESH_INTERVAL_MS) return;
        if (!inFlightStatusFetches.add(username)) return;

        statusFetchAtMillis.put(username, now);
        manager.getIngameOnlineStatus(username)
                .thenAccept(status -> this.minecraft.execute(() -> {
                    onlineStatusByName.put(username, status.is_ingame_online());
                    String lastSeen = status.last_seen();
                    if (lastSeen != null) lastSeenByName.put(username, lastSeen);
                    Instant afkSince = Boolean.TRUE.equals(status.afk()) && status.idle_since() != null
                            ? parseLastSeen(status.idle_since()) : null;
                    if (afkSince != null) afkSinceByName.put(username, afkSince);
                    else afkSinceByName.remove(username);
                    String server = status.current_server();
                    if (server != null && !server.isBlank()) serverByName.put(username, server);
                    else serverByName.remove(username);
                }))
                .exceptionally(ex -> null)
                .whenComplete((result, error) -> inFlightStatusFetches.remove(username));
    }

    private boolean isOnline(String name) {
        return onlineStatusByName.getOrDefault(name, false);
    }

    private boolean isAfk(String name) {
        return isOnline(name) && afkSinceByName.containsKey(name);
    }

    /** Color of the status dot: online, AFK or offline. */
    private int statusColor(String name) {
        if (!isOnline(name)) return Theme.OFFLINE;
        return isAfk(name) ? Theme.WARNING : Theme.ONLINE;
    }

    /** "AFK", "AFK for 12 min", "AFK for 2 h". */
    private String afkText(String name) {
        Instant since = afkSinceByName.get(name);
        long minutes = since == null ? 0 : Math.max(0, Duration.between(since, Instant.now()).toMinutes());
        if (minutes < 1) return trs("status.afk");
        if (minutes < 60) return trs("status.afk_minutes", minutes);
        return trs("status.afk_hours", minutes / 60);
    }

    /**
     * Status of an online friend: "Online", "AFK for 12 min", with the server when they share it
     * ("Online · on play.example.net"); {@code null} when offline.
     */
    private String onlineText(String name) {
        if (!isOnline(name)) return null;
        String text = isAfk(name) ? afkText(name) : trs("status.online");
        String server = serverByName.get(name);
        return server != null ? text + " · " + trs("status.on_server", server) : text;
    }

    /** Localized "last online" text for an offline friend, or {@code null} when unknown. */
    private String lastSeenText(String name) {
        String raw = lastSeenByName.get(name);
        if (raw == null || raw.isBlank()) return null;
        Instant seen = parseLastSeen(raw);
        if (seen == null) return raw; // Backend already sent a display string; show it verbatim.

        long minutes = Duration.between(seen, Instant.now()).toMinutes();
        if (minutes < 1) return trs("status.last_online.just_now");
        if (minutes < 60) return trs(minutes == 1 ? "status.last_online.minutes.one" : "status.last_online.minutes", minutes);
        long hours = minutes / 60;
        if (hours < 24) return trs(hours == 1 ? "status.last_online.hours.one" : "status.last_online.hours", hours);
        long days = hours / 24;
        if (days == 1) return trs("status.last_online.yesterday");
        if (days < 7) return trs("status.last_online.days", days);
        return trs("status.last_online.date",
                LocalDate.ofInstant(seen, ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)));
    }

    /** Parses the backend's {@code last_seen} value; tolerant of ISO-8601 and epoch (s/ms) formats. */
    private static Instant parseLastSeen(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return null;
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException ignored) {
        }
        try {
            long value = Long.parseLong(s);
            return value > 10_000_000_000L ? Instant.ofEpochMilli(value) : Instant.ofEpochSecond(value);
        } catch (NumberFormatException ignored) {
        }
        try {
            return LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    private UserDto selectedFriend() {
        if (selectedFriendId < 0 || ChatGroup.isGroupKey(selectedFriendId)) return null;
        for (UserDto friend : friends) {
            if (friend.id() == selectedFriendId) return friend;
        }
        // Not a friend yet: a CraftProxy player from this server who accepts messages.
        ModBadgeManager.BadgeUser here = hereById.get(selectedFriendId);
        if (here != null) return new UserDto(here.id(), here.name(), here.uuid().toString());
        return null;
    }

    private ChatGroup selectedGroup() {
        return ChatGroup.isGroupKey(selectedFriendId) ? chat().group(selectedFriendId) : null;
    }

    /** Whether a friend or a group chat is selected. */
    private boolean hasChat() {
        return selectedFriend() != null || selectedGroup() != null;
    }

    /** Name of the selected friend or group, or {@code null}. */
    private String chatTitle() {
        UserDto friend = selectedFriend();
        if (friend != null) return friend.name();
        ChatGroup group = selectedGroup();
        return group != null ? group.name() : null;
    }

    private static Component hint(Component text) {
        return Component.literal(text.getString()).withStyle(s -> s.withColor(Theme.TEXT_MUTED & 0xFFFFFF));
    }

    // =====================================================================================
    // Actions
    // =====================================================================================

    private String searchName() {
        return searchField == null ? "" : searchField.getValue().trim();
    }

    private UserDto findFriend(String name) {
        for (UserDto friend : friends) {
            if (friend.name().equalsIgnoreCase(name)) return friend;
        }
        return null;
    }

    /** The exact-name friend, else the only friend matching the search, else null. */
    private UserDto singleFriendMatch() {
        String name = searchName();
        if (name.isEmpty()) return null;
        UserDto exact = findFriend(name);
        if (exact != null) return exact;
        String q = query();
        UserDto match = null;
        for (UserDto friend : friends) {
            if (!matches(friend.name(), q)) continue;
            if (match != null) return null;
            match = friend;
        }
        return match;
    }

    private UserDto findRequest(String name) {
        for (UserDto request : requests) {
            if (request.name().equalsIgnoreCase(name)) return request;
        }
        return null;
    }

    /**
     * The add button works on the search text: empty focuses the field for typing a name,
     * an existing friend opens the chat, an incoming request gets accepted, anything else
     * sends a friend request.
     */
    private void addFromSearch() {
        String name = searchName();
        if (name.isEmpty()) {
            addHintMode = true;
            this.setFocused(searchField.box);
            return;
        }
        UserDto friend = findFriend(name);
        if (friend != null) {
            selectFriend(friend);
            return;
        }
        UserDto request = findRequest(name);
        if (request != null) {
            answerRequest(request, true);
            searchField.setValue("");
            return;
        }
        sendFriendRequest(name);
    }

    private void sendFriendRequest(String name) {
        FriendManager manager = friendManager();
        if (manager == null || name.isEmpty() || addButton.loading) return;
        addButton.loading = true;
        manager.sendRequestByName(name).thenAccept(success -> this.minecraft.execute(() -> {
            addButton.loading = false;
            if (success) {
                if (searchName().equalsIgnoreCase(name)) searchField.setValue("");
                addHintMode = false;
                showNotice(tr("notice.request_sent", name), Icon.CHECK, Theme.SUCCESS);
            } else {
                showNotice(tr("notice.request_failed", name), Icon.CLOSE, Theme.DANGER);
            }
        })).exceptionally(ex -> {
            this.minecraft.execute(() -> {
                addButton.loading = false;
                showNotice(tr("notice.request_failed", name), Icon.CLOSE, Theme.DANGER);
            });
            return null;
        });
    }

    private void selectFriend(UserDto friend) {
        selectChat(friend.id(), friend.name());
    }

    /** Opens the conversation {@code key} (a friend or a group) named {@code name} in the chat pane. */
    private void selectChat(int key, String name) {
        closeGroupView();
        if (key == selectedFriendId) {
            this.setFocused(chatField.box);
            return;
        }
        stopEditing();
        clearTextSelection();
        cancelRecording();
        closeChatSearch();
        if (selectedFriendId >= 0) drafts.put(selectedFriendId, chatField.getValue());
        selectedFriendId = key;
        chatField.setVisible(true);
        chatField.setValue(drafts.getOrDefault(key, ""));
        chatField.box.setHint(hint(tr("chat.hint", name)));
        chat().markRead(key);
        scrollChatToBottom = true;
        lastMessageCount = -1;
        chatAppear.set(0.0F);
        this.setFocused(chatField.box);
        attachPendingShare(key);
    }

    /** The screenshot from {@link #shareImage} goes into the chat the player just picked. */
    private void attachPendingShare(int key) {
        if (pendingShareText != null) {
            String text = pendingShareText;
            pendingShareText = null;
            String draft = chatField.getValue();
            // setValue also puts the cursor at the end
            chatField.setValue(draft.isBlank() ? text : draft.stripTrailing() + " " + text);
            return;
        }
        if (pendingShare == null) return;
        Path image = pendingShare;
        pendingShare = null;
        if (!chat().supportsImages()) {
            showNotice(tr("share.unsupported"), Icon.CLOSE, Theme.DANGER);
            return;
        }
        addImageFiles(key, List.of(image));
    }

    /** Selects the conversation with {@code friendId} (or group key), even if the list has not arrived yet. */
    private void openConversation(int friendId) {
        if (chatField == null) {
            return;
        }
        ChatGroup group = chat().group(friendId);
        if (group != null) {
            selectChat(group.key(), group.name());
            return;
        }
        for (UserDto friend : friends) {
            if (friend.id() == friendId) {
                selectFriend(friend);
                return;
            }
        }
        closeGroupView();
        stopEditing();
        clearTextSelection();
        closeChatSearch();
        selectedFriendId = friendId;
        chatField.setVisible(true);
        chatField.setValue(drafts.getOrDefault(friendId, ""));
        chat().markRead(friendId);
        scrollChatToBottom = true;
        lastMessageCount = -1;
        chatAppear.set(0.0F);
    }

    private void sendChatMessage() {
        if (recording != null) {
            finishRecording();
            return;
        }
        if (editingMessage != null) {
            saveEdit();
            return;
        }
        int key = selectedFriendId;
        String text = chatField.getValue().strip();
        List<ChatAttachment> images = List.copyOf(pending());
        if (!hasChat() || uploading || preparingImages > 0 || (text.isEmpty() && images.isEmpty())) return;
        scrollChatToBottom = true;
        if (images.isEmpty()) {
            chatField.setValue("");
            drafts.remove(key);
            chat().send(key, text).exceptionally(ex -> {
                this.minecraft.execute(() -> {
                    scrollChatToBottom = false;
                    showSendFailure(ChatSendException.reasonOf(ex), false);
                });
                return null;
            });
            return;
        }

        // Uploads take a moment: keep text and images in the composer until the server accepted them,
        // so a failed upload can simply be sent again.
        int friendId = key;
        uploading = true;
        chat().send(friendId, text, images).whenComplete((message, error) -> this.minecraft.execute(() -> {
            uploading = false;
            if (error != null) {
                scrollChatToBottom = false;
                showSendFailure(ChatSendException.reasonOf(error), true);
                return;
            }
            List<ChatAttachment> left = pendingImages.get(friendId);
            if (left != null) left.removeAll(images);
            images.forEach(image -> ChatImages.forget(image.id()));
            if (friendId == selectedFriendId) {
                if (chatField.getValue().strip().equals(text)) chatField.setValue("");
            } else if (text.equals(drafts.getOrDefault(friendId, "").strip())) {
                drafts.remove(friendId);
            }
        }));
    }

    // --- Search ---

    private void toggleChatSearch() {
        if (chatSearchOpen) closeChatSearch();
        else openChatSearch();
    }

    /** Opens the search bar of the open chat (Ctrl+F); text still in the field is searched again. */
    private void openChatSearch() {
        if (!hasChat() || !chat().supportsSearch()) return;
        chatSearchOpen = true;
        chatSearchField.setVisible(true);
        this.setFocused(chatSearchField.box);
        String text = chatSearchField.getValue().strip();
        typedChatSearch = text;
        runChatSearch(text);
    }

    private void closeChatSearch() {
        if (!chatSearchOpen) return;
        boolean hadFocus = chatSearchField.isFocused();
        chatSearchOpen = false;
        chatSearchField.setVisible(false);
        chatSearchQuery = "";
        searchHits = List.of();
        searchIndex = -1;
        searchLoading = false;
        searchGeneration++;
        jumpTo = null;
        searchFocus = null;
        if (hadFocus && ClientCompat.isVisible(chatField.box)) this.setFocused(chatField.box);
    }

    /** Searches typed text once the player paused typing (called every frame). */
    private void updateSearches() {
        long now = System.currentTimeMillis();
        if (chatSearchOpen) {
            String text = chatSearchField.getValue().strip();
            if (!text.equals(typedChatSearch)) {
                typedChatSearch = text;
                chatSearchTypedAt = now;
            }
            if (!text.equals(chatSearchQuery) && now - chatSearchTypedAt >= SEARCH_DELAY_MS) runChatSearch(text);
        }
        String global = sidebarCollapsed || !chat().supportsSearch() ? "" : searchName();
        if (!global.equals(typedGlobalSearch)) {
            typedGlobalSearch = global;
            globalSearchTypedAt = now;
        }
        if (!global.equals(globalQuery) && now - globalSearchTypedAt >= SEARCH_DELAY_MS) runGlobalSearch(global);
    }

    private void runChatSearch(String query) {
        chatSearchQuery = query;
        int generation = ++searchGeneration;
        searchHits = List.of();
        searchIndex = -1;
        jumpTo = null;
        if (query.length() < 2 || !hasChat()) {
            searchLoading = false;
            return;
        }
        searchLoading = true;
        chat().search(query, selectedFriendId).whenComplete((hits, error) -> this.minecraft.execute(() -> {
            if (generation != searchGeneration) return;
            searchLoading = false;
            String focus = searchFocus;
            searchFocus = null;
            if (error != null) {
                showNotice(tr("search.failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            searchHits = hits;
            if (hits.isEmpty()) return;
            int start = 0;
            for (int i = 0; focus != null && i < hits.size(); i++) {
                if (hits.get(i).id().equals(focus)) start = i;
            }
            showSearchHit(start);
        }));
    }

    /** Scrolls the chat to hit {@code index}; older pages are loaded first when it is further back. */
    private void showSearchHit(int index) {
        if (index < 0 || index >= searchHits.size()) return;
        searchIndex = index;
        ChatMessage hit = searchHits.get(index);
        jumpTo = hit.id();
        chat().loadUntil(selectedFriendId, hit.id()).thenAccept(found -> this.minecraft.execute(() -> {
            if (!found && hit.id().equals(jumpTo)) {
                jumpTo = null;
                showNotice(tr("search.too_old"), Icon.INFO, Theme.WARNING);
            }
        }));
    }

    /** {@code +1} goes to the next older hit, {@code -1} to the next newer one. */
    private void stepSearch(int direction) {
        if (searchHits.isEmpty()) return;
        int next = Math.max(0, Math.min(searchHits.size() - 1, searchIndex + direction));
        if (next != searchIndex) showSearchHit(next);
    }

    private boolean isSearchHit(ChatMessage message) {
        return chatSearchOpen && chatSearchQuery.length() >= 2 && !message.isCall() && !message.deleted()
                && message.text().toLowerCase(Locale.ROOT).contains(chatSearchQuery.toLowerCase(Locale.ROOT));
    }

    /** Id of the hit the search bar is on, or {@code null}. */
    private String currentSearchHit() {
        return chatSearchOpen && searchIndex >= 0 && searchIndex < searchHits.size() ? searchHits.get(searchIndex).id() : null;
    }

    private void runGlobalSearch(String query) {
        globalQuery = query;
        int generation = ++globalGeneration;
        globalHits = List.of();
        if (query.length() < 2) {
            globalLoading = false;
            return;
        }
        globalLoading = true;
        chat().search(query, -1).whenComplete((hits, error) -> this.minecraft.execute(() -> {
            if (generation != globalGeneration) return;
            globalLoading = false;
            globalHits = error == null ? hits : List.of();
        }));
    }

    /** A result of the sidebar search: opens its chat with the search bar on that message. */
    private void openSearchHit(ChatMessage hit) {
        String query = globalQuery;
        openConversation(hit.friendId());
        if (selectedFriendId != hit.friendId()) return;
        chatSearchOpen = true;
        chatSearchField.setVisible(true);
        chatSearchField.setValue(query);
        typedChatSearch = query;
        searchFocus = hit.id();
        runChatSearch(query);
    }

    /** Name of chat {@code key} for search results: the friend, the group, or what the chat service knows. */
    private String chatNameFor(int key) {
        ChatGroup group = chat().group(key);
        if (group != null) return group.name();
        UserDto friend = friendById(key);
        if (friend != null) return friend.name();
        String name = chat().displayName(key);
        return name != null ? name : "?";
    }

    // --- Calls ---

    private int headerButtonsLeft() {
        int x = moreButton.x;
        if (inviteButton.visible) x = inviteButton.x;
        if (callButton != null && callButton.visible) x = callButton.x;
        if (searchButton != null && searchButton.visible) x = searchButton.x;
        return x;
    }

    /** Name and UUID of a CraftShot user in the call: the player, a friend or a group member. */
    private String[] callMember(int userId) {
        CallSession call = Calls.session();
        if (call != null && userId == call.myUserId()) return new String[]{this.minecraft.getUser().getName(), null};
        for (UserDto friend : friends) {
            if (friend.id() == userId) return new String[]{friend.name(), friend.minecraft_uuid()};
        }
        for (ChatGroup group : chat().groups()) {
            for (ChatGroup.Member member : group.members()) {
                if (member.id() == userId) return new String[]{member.name(), member.uuid()};
            }
        }
        return new String[]{"?", null};
    }

    /** Round button of the call bar; {@code slash} strikes the icon through (muted, deafened). */
    private void callBarButton(Gfx g, String key, int x, int y, Icon icon, int color, boolean slash, String tooltip,
                               int mx, int my, Runnable action) {
        boolean hovered = UiRender.inside(mx, my, x, y, 18, 18);
        float t = hover.update(key, hovered);
        UiRender.roundRect(g, x, y, 18, 18, 9, Theme.mix(color, 0xFFFFFFFF, 0.15F * t));
        icon.drawCentered(g, x + 9, y + 9, 1, Theme.TEXT_ON_ACCENT);
        if (slash) Icon.SLASH.drawCentered(g, x + 9, y + 9, 1, Theme.DANGER_HOVER);
        if (hovered) showTooltip(tooltip);
        hits.add(x, y, 18, 18, () -> {
            UiButton.playClick();
            action.run();
        });
    }

    /**
     * The call bar above the messages: the call of this chat (members, time, mute, deafen, hang up),
     * a ring (accept, decline) or a call in another chat (open, hang up). Returns whether it drew one.
     */
    private boolean drawCallBar(Gfx g, int x, int y, int w, int key, int mx, int my) {
        hoverCallMember = -1;
        Calls.Ring ring = Calls.ring(key) != null ? Calls.ring(key) : Calls.latestRing();
        boolean here = Calls.inCall(key);
        boolean elsewhere = !here && Calls.activeKey() >= 0;
        String notice = Calls.notice();
        if (!here && ring == null && !elsewhere && notice == null) return false;

        int border = here ? Theme.withAlpha(Theme.SUCCESS, 0x90) : ring != null ? Theme.withAlpha(Theme.ACCENT, 0xB0) : Theme.BORDER;
        UiRender.card(g, x, y, w, CALL_H, 5, Theme.SURFACE, border);
        int right = x + w - 6;
        int by = y + (CALL_H - 18) / 2;

        if (here) {
            CallSession call = Calls.session();
            right -= 18;
            callBarButton(g, "call:hangup", right, by, Icon.PHONE, Theme.DANGER, false, trs("call.hang_up"), mx, my, Calls::hangUp);
            if (call != null) {
                right -= 22;
                callBarButton(g, "call:deafen", right, by, Icon.HEADPHONES, call.deafened() ? Theme.SURFACE_ACTIVE : Theme.BORDER_STRONG,
                        call.deafened(), trs(call.deafened() ? "call.undeafen" : "call.deafen"), mx, my, Calls::toggleDeafen);
                right -= 22;
                callBarButton(g, "call:mute", right, by, Icon.MIC, call.muted() ? Theme.SURFACE_ACTIVE : Theme.BORDER_STRONG,
                        call.muted() || call.deafened(), trs(call.muted() ? "call.unmute" : "call.mute"), mx, my, Calls::toggleMute);
            }
            // Members: heads with a green ring while they speak
            int hx = x + 7;
            if (call != null) {
                java.util.List<Integer> ids = new ArrayList<>(call.members());
                ids.sort(Comparator.naturalOrder());
                for (int id : ids) {
                    if (hx + 16 > right - 90) break;
                    String[] who = callMember(id);
                    boolean speaking = call.speaking(id);
                    if (speaking) UiRender.roundRect(g, hx - 2, y + 5, 20, 20, 4, Theme.SUCCESS);
                    UiRender.head(g, SkinManager.getSkin(who[0], who[1]).get().texture(), hx, y + 7, 16, Theme.SURFACE);
                    if (UiRender.inside(mx, my, hx - 2, y + 5, 20, 20)) {
                        if (id != call.myUserId()) {
                            hoverCallMember = id;
                            showTooltip(trs("call.member_volume", who[0], Math.round(call.volume(id) * 100)));
                        } else {
                            showTooltip(who[0]);
                        }
                    }
                    hx += 22;
                }
            }
            String status;
            int color = Theme.TEXT_SECONDARY;
            if (Calls.connecting() || call == null || call.state() == CallSession.State.CONNECTING) {
                status = trs("call.connecting");
            } else if (call.state() == CallSession.State.RECONNECTING) {
                status = trs("call.reconnecting");
                color = Theme.WARNING;
            } else if (call.micError() != null) {
                status = trs("call.no_mic");
                color = Theme.DANGER_HOVER;
            } else if (Calls.waitingForAnswer() && call.members().size() <= 1) {
                status = trs("call.ringing");
            } else {
                long seconds = (System.currentTimeMillis() - Calls.startedAt()) / 1000;
                status = formatDuration((int) (seconds * 1000)) + (call.pingMs() >= 0 ? "  ·  " + call.pingMs() + " ms" : "");
                color = Theme.SUCCESS_HOVER;
            }
            int sx = Math.max(hx + 4, x + 8);
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, status, right - 6 - sx), sx, y + 11, color);
            return true;
        }

        if (ring != null) {
            right -= 18;
            callBarButton(g, "call:decline", right, by, Icon.CLOSE, Theme.DANGER, false, trs("call.decline"), mx, my,
                    () -> Calls.decline(ring.key()));
            right -= 22;
            callBarButton(g, "call:accept", right, by, Icon.PHONE, Theme.SUCCESS, false, trs("call.accept"), mx, my, () -> {
                if (ring.key() != selectedFriendId) selectChat(ring.key(), ring.title());
                Calls.accept(ring.key());
            });
            boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
            UiRender.head(g, SkinManager.getSkin(ring.callerName(), ring.callerUuid()).get().texture(), x + 7, y + 7, 16, Theme.SURFACE);
            if (blink) UiRender.roundBorder(g, x + 5, y + 5, 20, 20, 4, Theme.ACCENT);
            String text = ring.group() && ring.chatName() != null
                    ? trs("call.incoming_group", ring.callerName(), ring.chatName())
                    : trs("call.incoming", ring.callerName());
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, text, right - 8 - (x + 30)), x + 30, y + 11, Theme.TEXT);
            return true;
        }

        if (elsewhere) {
            right -= 18;
            callBarButton(g, "call:hangup", right, by, Icon.PHONE, Theme.DANGER, false, trs("call.hang_up"), mx, my, Calls::hangUp);
            right -= 22;
            int activeKey = Calls.activeKey();
            callBarButton(g, "call:open", right, by, Icon.CHAT, Theme.ACCENT, false, trs("call.open"), mx, my,
                    () -> selectChat(activeKey, Calls.title()));
            Icon.PHONE.drawCentered(g, x + 14, y + CALL_H / 2, 1, Theme.SUCCESS);
            String text = trs("call.elsewhere", Calls.title());
            UiRender.text(g, this.font, UiRender.ellipsize(this.font, text, right - 8 - (x + 26)), x + 26, y + 11, Theme.TEXT_SECONDARY);
            return true;
        }

        Icon.PHONE.drawCentered(g, x + 14, y + CALL_H / 2, 1, Theme.TEXT_MUTED);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, notice, w - 34), x + 26, y + 11, Theme.TEXT_MUTED);
        return true;
    }

    // --- Voice messages ---

    private void startRecording() {
        if (!hasChat() || recording != null || uploading || !chat().supportsVoice()) return;
        VoicePlayer.stop();
        try {
            recording = MicCapture.start(chat().maxVoiceMs());
            recordingKey = selectedFriendId;
        } catch (IOException e) {
            showNotice(tr("notice.mic_unavailable"), Icon.MIC, Theme.DANGER);
        }
    }

    private void cancelRecording() {
        if (recording == null) return;
        recording.close();
        recording = null;
    }

    /** Stops the recording and sends it to the conversation it was recorded for. */
    private void finishRecording() {
        if (recording == null) return;
        short[] samples = recording.finish();
        recording = null;
        int key = recordingKey;
        int durationMs = (int) (samples.length * 1000L / MicCapture.SAMPLE_RATE);
        if (durationMs < MIN_VOICE_MS) {
            showNotice(tr("notice.voice_too_short"), Icon.MIC, Theme.WARNING);
            return;
        }
        byte[] wav = Wav.encode(samples, MicCapture.SAMPLE_RATE);
        uploading = true;
        scrollChatToBottom = true;
        chat().sendVoice(key, wav, durationMs).whenComplete((message, error) -> this.minecraft.execute(() -> {
            uploading = false;
            if (error != null) {
                scrollChatToBottom = false;
                showSendFailure(ChatSendException.reasonOf(error), true);
            }
        }));
    }

    private static String formatDuration(int ms) {
        int seconds = Math.max(0, ms) / 1000;
        return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
    }

    /** Replaces the text field while recording: blinking dot, time, live level and a discard button. */
    private void drawRecordingBar(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (!recording.running()) {
            // Reached the length limit: send what is there.
            finishRecording();
            return;
        }
        UiRender.card(g, x, y, w, h, 3, Theme.INPUT, Theme.withAlpha(Theme.DANGER, 0xA0));
        boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
        UiRender.roundRect(g, x + 7, y + h / 2 - 3, 6, 6, 3, blink ? Theme.DANGER : Theme.withAlpha(Theme.DANGER, 0x60));
        String time = formatDuration(recording.recordedMs()) + " / " + formatDuration(chat().maxVoiceMs());
        UiRender.text(g, this.font, time, x + 18, y + (h - 8) / 2, Theme.TEXT);
        int discardRight = x + w - 4;
        int discardX = barButton(g, "rec:discard", null, Icon.TRASH, Theme.DANGER_HOVER, discardRight, y + (h - 12) / 2, mx, my,
                trs("chat.voice.discard"), this::cancelRecording);
        // Level meter: a row of bars that light up with the input level.
        int meterX = x + 18 + this.font.width(time) + 8;
        int meterW = discardX - 6 - meterX;
        float level = recording == null ? 0.0F : (float) Math.sqrt(recording.level());
        int bars = Math.max(0, meterW / 4);
        for (int i = 0; i < bars; i++) {
            float t = (i + 0.5F) / bars;
            int bh = 2 + Math.round((h - 10) * (0.35F + 0.65F * (float) Math.abs(Math.sin(i * 1.7))));
            int by = y + (h - bh) / 2;
            int color = t <= level ? (t > 0.85F ? Theme.WARNING : Theme.SUCCESS) : Theme.BORDER_STRONG;
            UiRender.fill(g, meterX + i * 4, by, meterX + i * 4 + 2, by + bh, color);
        }
    }

    /** Play button, progress track and time of a voice message inside its bubble. */
    private void drawVoice(Gfx g, ChatMessage message, int x, int y, int w, boolean out, boolean inChat, int mx, int my) {
        String url = message.voiceUrl();
        boolean playing = VoicePlayer.isPlaying(url);
        boolean loading = VoicePlayer.isLoading(url);
        boolean failed = VoicePlayer.failed(url);
        boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, VOICE_H);
        int bx = x + 4, by = y + 3;
        int buttonBg = out ? Theme.withAlpha(0xFFFFFFFF, hovered ? 0x55 : 0x33) : (hovered ? Theme.ACCENT_HOVER : Theme.ACCENT);
        UiRender.roundRect(g, bx, by, 14, 14, 7, buttonBg);
        Icon icon = loading ? Icon.MORE : playing ? Icon.PAUSE : Icon.PLAY;
        icon.drawCentered(g, bx + 7 + (icon == Icon.PLAY ? 1 : 0), by + 7, 1, Theme.TEXT_ON_ACCENT);

        String time = formatDuration(playing ? VoicePlayer.positionMs(url) : message.voiceMs());
        int timeW = this.font.width(time);
        int tx = bx + 19;
        int tw = x + w - 7 - timeW - 5 - tx;
        float progress = VoicePlayer.progress(url);
        int track = out ? Theme.withAlpha(0xFFFFFFFF, 0x50) : Theme.BORDER_STRONG;
        int fillColor = failed ? Theme.DANGER_HOVER : out ? Theme.TEXT_ON_ACCENT : Theme.ACCENT_HOVER;
        int ty = y + VOICE_H / 2 - 1;
        UiRender.fill(g, tx, ty, tx + tw, ty + 2, track);
        int px = tx + Math.round(tw * progress);
        if (px > tx) UiRender.fill(g, tx, ty, px, ty + 2, fillColor);
        UiRender.roundRect(g, px - 2, ty - 2, 5, 6, 2, fillColor);
        UiRender.text(g, this.font, time, x + w - 7 - timeW, y + (VOICE_H - 8) / 2, out ? Theme.TEXT_ON_ACCENT : Theme.TEXT_SECONDARY);

        if (hovered && failed) showTooltip(trs("chat.voice.failed"));
        hits.add(x, y, w, VOICE_H, (cx, cy) -> {
            UiButton.playClick();
            VoicePlayer.toggle(url);
        }, (cx, cy) -> {
            ContextMenu menu = new ContextMenu();
            addMessageActions(menu, message, false);
            openContextMenu(menu, cx, cy);
        });
    }

    // --- Selecting, editing and deleting messages ---

    private boolean canEdit(ChatMessage message) {
        return message != null && chat().supportsEditing() && message.outgoing() && !message.deleted()
                && !message.isCall() && message.state() == ChatMessage.State.SENT;
    }

    private static ChatMessage findMessage(List<ChatMessage> history, String id) {
        if (id == null) return null;
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).id().equals(id)) return history.get(i);
        }
        return null;
    }

    /** Puts the text of an own message into the composer; Enter saves, Escape restores the draft. */
    private void startEditing(ChatMessage message) {
        if (!canEdit(message) || message.hasVoice()) return;
        if (editingMessage == null) editDraft = chatField.getValue();
        editingMessage = message;
        chatField.setValue(message.text());
        this.setFocused(chatField.box);
    }

    private void stopEditing() {
        if (editingMessage == null) return;
        editingMessage = null;
        chatField.setValue(editDraft == null ? "" : editDraft);
        editDraft = null;
    }

    private void saveEdit() {
        ChatMessage message = editingMessage;
        if (message == null || savingEdit) return;
        String text = chatField.getValue().strip();
        if (text.isEmpty() && !message.hasImages()) {
            // Emptying a message means deleting it, but only after asking.
            confirmDelete(message);
            return;
        }
        if (text.equals(message.text().strip())) {
            stopEditing();
            return;
        }
        savingEdit = true;
        chat().edit(message, text).whenComplete((stored, error) -> this.minecraft.execute(() -> {
            savingEdit = false;
            if (error != null) {
                showNotice(tr("notice.edit_failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            if (editingMessage != null && editingMessage.id().equals(message.id())) stopEditing();
        }));
    }

    private void confirmDelete(ChatMessage message) {
        if (!canEdit(message)) return;
        openDialog(new UiDialog(tr("chat.delete.title"), tr("chat.delete.message"), tr("chat.delete.confirm"), true,
                () -> chat().delete(message).whenComplete((ignored, error) -> this.minecraft.execute(() -> {
                    if (error != null) {
                        showNotice(tr("notice.delete_failed"), Icon.CLOSE, Theme.DANGER);
                        return;
                    }
                    if (editingMessage != null && editingMessage.id().equals(message.id())) stopEditing();
                    if (message.id().equals(selMessageId)) clearTextSelection();
                }))));
    }

    /** Right-click menu of a message: copy (the selection, the whole text), and edit / delete for own messages. */
    private void addMessageActions(ContextMenu menu, ChatMessage message, boolean withCopy) {
        String selection = selectedText(message);
        if (selection != null) {
            menu.add(trs("chat.copy_selection"), Icon.COPY, () -> copyToClipboard(selection));
        }
        if (withCopy && !message.text().isBlank()) {
            menu.add(trs("chat.copy"), Icon.COPY, () -> copyToClipboard(message.text()));
        }
        if (canReact(message)) {
            menu.add(trs("chat.react"), Icon.SMILE, () -> openReactionPicker(message, (int) lastMouseX, (int) lastMouseY));
        }
        if (canEdit(message)) {
            if (!message.hasVoice()) menu.add(trs("chat.edit"), Icon.PENCIL, () -> startEditing(message));
            menu.danger(trs("chat.delete"), Icon.TRASH, () -> confirmDelete(message));
        }
        if (!message.outgoing() && !message.deleted() && chat().supportsReports()) {
            menu.separator().danger(trs("report.message"), Icon.FLAG,
                    () -> openReportReasons(trs("report.message"), (int) lastMouseX, (int) lastMouseY,
                            reason -> chat().reportMessage(message, reason)));
        }
    }

    // --- Reactions and emoji ---

    private boolean canReact(ChatMessage message) {
        return message != null && chat().supportsReactions() && !message.deleted()
                && !message.isCall() && message.state() == ChatMessage.State.SENT;
    }

    private int reactionRowH(ChatMessage message) {
        return message.reactions().isEmpty() ? 0 : REACTION_H;
    }

    private void toggleComposerEmoji() {
        if (emojiPicker.isOpen() && !emojiPicker.isReactionMode()) {
            emojiPicker.close();
            return;
        }
        emojiPicker.open(emojiButton.x + emojiButton.w - EmojiPicker.WIDTH, emojiButton.y - 3, this.width, this.height, false, emoji -> {
            chatField.box.insertText(emoji);
            this.setFocused(chatField.box);
        });
    }

    private void openReactionPicker(ChatMessage message, int x, int y) {
        emojiPicker.open(x, y - 2, this.width, this.height, true, emoji -> toggleReaction(message, emoji));
    }

    /** Adds the player's reaction, or takes it back when it is already there. */
    private void toggleReaction(ChatMessage message, String emoji) {
        chat().react(message, emoji).exceptionally(error -> {
            this.minecraft.execute(() -> showNotice(tr("notice.react_failed"), Icon.CLOSE, Theme.DANGER));
            return null;
        });
    }

    /** Chips under a bubble: emoji and count, the player's own highlighted; a click toggles, hover names who. */
    private void drawReactions(Gfx g, ChatMessage message, int anchor, boolean out, int y, boolean inChat, int mx, int my) {
        int me = chat().myUserId();
        List<ChatMessage.Reaction> reactions = message.reactions();
        int[] widths = new int[reactions.size()];
        int total = 0;
        for (int i = 0; i < reactions.size(); i++) {
            ChatMessage.Reaction reaction = reactions.get(i);
            widths[i] = 5 + this.font.width(Emojis.component(reaction.emoji())) + 3
                    + this.font.width(String.valueOf(reaction.userIds().size())) + 5;
            total += widths[i] + (i > 0 ? 3 : 0);
        }
        int x = out ? anchor - total : anchor;
        for (int i = 0; i < reactions.size(); i++) {
            ChatMessage.Reaction reaction = reactions.get(i);
            boolean mine = reaction.by(me);
            int w = widths[i];
            boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, REACTION_H - 2);
            float t = hover.update("react:" + message.id() + ":" + reaction.emoji(), hovered);
            int bg = mine ? Theme.mix(Theme.ACCENT_DIM, Theme.ACCENT, t * 0.4F) : Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t);
            UiRender.card(g, x, y, w, REACTION_H - 2, 4, bg, mine ? Theme.ACCENT : Theme.BORDER);
            UiRender.text(g, this.font, Emojis.component(reaction.emoji()), x + 5, y + 2, Theme.TEXT);
            int countX = x + 5 + this.font.width(Emojis.component(reaction.emoji())) + 3;
            UiRender.text(g, this.font, String.valueOf(reaction.userIds().size()), countX, y + 2,
                    mine ? Theme.TEXT : Theme.TEXT_SECONDARY);
            if (hovered && !reaction.usernames().isEmpty()) showTooltip(String.join(", ", reaction.usernames()));
            if (canReact(message)) {
                String emoji = reaction.emoji();
                hits.add(x, y, w, REACTION_H - 2, () -> {
                    UiButton.playClick();
                    toggleReaction(message, emoji);
                });
            }
            x += w + 3;
        }
    }

    // --- Reports ---

    /** Second menu with the reasons; the report goes to CraftShot's moderators (Discord). */
    private void openReportReasons(String title, int x, int y,
                                   java.util.function.Function<ChatService.ReportReason, CompletableFuture<Void>> send) {
        ContextMenu menu = new ContextMenu().header(title);
        for (ChatService.ReportReason reason : ChatService.ReportReason.values()) {
            menu.add(trs("report.reason." + reason.key()), Icon.FLAG, () -> send.apply(reason)
                    .whenComplete((ignored, error) -> this.minecraft.execute(() -> {
                        if (error == null) showNotice(tr("notice.reported"), Icon.CHECK, Theme.SUCCESS);
                        else showNotice(tr("notice.report_failed"), Icon.CLOSE, Theme.DANGER);
                    })));
        }
        openContextMenu(menu, x, y);
    }

    private void addReportPlayer(ContextMenu menu, String name) {
        if (!chat().supportsReports()) return;
        menu.danger(trs("report.player"), Icon.FLAG, () -> openReportReasons(trs("report.player_named", name),
                (int) lastMouseX, (int) lastMouseY, reason -> chat().reportPlayer(name, reason)));
    }

    private void openPlayerMenu(String name, int x, int y) {
        ContextMenu menu = new ContextMenu().header(name)
                .add(trs("menu.profile"), Icon.USER, () -> CraftShotScreen.openProfile(name))
                .add(trs("menu.copy_name"), Icon.COPY, () -> copyToClipboard(name));
        if (chat().supportsReports()) menu.separator();
        addReportPlayer(menu, name);
        openContextMenu(menu, x, y);
    }

    /** Drops selection and edit mode when their message was deleted (here or on another device). */
    private void validateMessageState(List<ChatMessage> history) {
        if (editingMessage != null) {
            ChatMessage current = findMessage(history, editingMessage.id());
            if (current != null && current.deleted()) stopEditing();
        }
        if (selMessageId != null) {
            ChatMessage current = findMessage(history, selMessageId);
            int length = current == null ? -1 : current.text().length();
            if (current == null || current.deleted() || Math.max(selAnchor, selFocus) > length) clearTextSelection();
        }
    }

    // --- Text selection ---

    private record TextBox(ChatItem item, int bx, int y) {
        int top() {
            return y + item.textTop() + 4;
        }
    }

    private void clearTextSelection() {
        selMessageId = null;
        selAnchor = selFocus = 0;
        selecting = false;
        pressLink = null;
    }

    /** The selected part of {@code message}, or {@code null} when nothing of it is selected. */
    private String selectedText(ChatMessage message) {
        if (selMessageId == null || !selMessageId.equals(message.id()) || selAnchor == selFocus) return null;
        String text = message.text();
        int a = Math.min(selAnchor, selFocus), b = Math.max(selAnchor, selFocus);
        if (b > text.length()) return null;
        return text.substring(a, b);
    }

    /**
     * Lines of {@code text} as [start, end) offsets, wrapped at spaces to {@code maxW} pixels; words wider
     * than a line are broken anywhere. The space at a wrap and the line break itself belong to no line.
     */
    private List<int[]> wrap(String text, int maxW) {
        List<int[]> lines = new ArrayList<>();
        int lineStart = 0;
        while (true) {
            int newline = text.indexOf('\n', lineStart);
            int paragraphEnd = newline < 0 ? text.length() : newline;
            int start = lineStart;
            if (start == paragraphEnd) lines.add(new int[]{start, start});
            while (start < paragraphEnd) {
                int end = start;
                int width = 0;
                while (end < paragraphEnd) {
                    int next = text.offsetByCodePoints(end, 1);
                    int w = textWidth(text.substring(end, next));
                    if (width + w > maxW && end > start) break;
                    width += w;
                    end = next;
                }
                if (end < paragraphEnd) {
                    int space = -1;
                    for (int i = end; i > start; i--) {
                        if (text.charAt(i) == ' ') {
                            space = i;
                            break;
                        }
                    }
                    if (space > start) {
                        lines.add(new int[]{start, space});
                        start = space + 1;
                        continue;
                    }
                }
                lines.add(new int[]{start, end});
                start = end;
            }
            if (newline < 0) break;
            lineStart = newline + 1;
        }
        return lines;
    }

    /** One wrapped line, with links underlined and tinted; same width as the plain substring. */
    private static FormattedCharSequence lineText(String text, int start, int end, List<LinkPreviews.Link> links,
                                                  boolean outgoing) {
        int color = (outgoing ? 0xFFDCE4FF : Theme.ACCENT_HOVER) & 0xFFFFFF;
        MutableComponent line = Component.empty();
        int pos = start;
        for (LinkPreviews.Link link : links) {
            int from = Math.max(link.start(), start), to = Math.min(link.end(), end);
            if (from >= to) continue;
            if (from > pos) line.append(Emojis.component(text.substring(pos, from)));
            line.append(Emojis.component(text.substring(from, to), Style.EMPTY.withUnderlined(true).withColor(color)));
            pos = to;
        }
        if (pos < end) line.append(Emojis.component(text.substring(pos, end)));
        return line.getVisualOrderText();
    }

    /** Width of message text as {@link #lineText} draws it, emoji included. */
    private int textWidth(String text) {
        return this.font.width(Emojis.component(text));
    }

    /** Cursor position (offset between two characters) nearest to the mouse; above/below the text clamps to its ends. */
    private int offsetAt(TextBox box, double mx, double my) {
        ChatItem item = box.item();
        int[] starts = item.lineStarts(), ends = item.lineEnds();
        if (my < box.top()) return starts[0];
        int line = (int) ((my - box.top()) / 10);
        if (line >= starts.length) return ends[ends.length - 1];
        String text = item.message().text();
        double dx = mx - (box.bx() + 6);
        int s = starts[line], e = ends[line];
        if (dx <= 0) return s;
        int x = 0;
        for (int k = s; k < e; ) {
            int next = text.offsetByCodePoints(k, 1);
            int w = textWidth(text.substring(k, next));
            if (dx < x + w / 2.0) return k;
            x += w;
            k = next;
        }
        return e;
    }

    /** Index of the character under the mouse, or -1 when the mouse is not over text. */
    private int charAt(TextBox box, double mx, double my) {
        ChatItem item = box.item();
        if (my < box.top()) return -1;
        int line = (int) ((my - box.top()) / 10);
        if (line >= item.lineStarts().length) return -1;
        String text = item.message().text();
        double dx = mx - (box.bx() + 6);
        if (dx < 0) return -1;
        int x = 0;
        for (int k = item.lineStarts()[line]; k < item.lineEnds()[line]; ) {
            int next = text.offsetByCodePoints(k, 1);
            x += textWidth(text.substring(k, next));
            if (dx < x) return k;
            k = next;
        }
        return -1;
    }

    private static String linkContaining(ChatItem item, int index) {
        if (index < 0 || item.links() == null) return null;
        for (LinkPreviews.Link link : item.links()) {
            if (index >= link.start() && index < link.end()) return link.url();
        }
        return null;
    }

    private String linkAt(TextBox box, double mx, double my) {
        return linkContaining(box.item(), charAt(box, mx, my));
    }

    private TextBox textBoxAt(double mx, double my) {
        if (!chatScroll.contains(mx, my)) return null;
        for (TextBox box : textBoxes.values()) {
            ChatItem item = box.item();
            int top = box.y() + item.textTop();
            if (UiRender.inside((int) mx, (int) my, box.bx(), top, item.bubbleW(), item.lineStarts().length * 10 + 8)) {
                return box;
            }
        }
        return null;
    }

    /** Mouse press on message text: starts a selection; a second click selects the word, a third the message. */
    private boolean beginTextSelection(double mx, double my) {
        TextBox box = textBoxAt(mx, my);
        if (box == null) return false;
        ChatMessage message = box.item().message();
        String text = message.text();
        int offset = offsetAt(box, mx, my);
        long now = System.currentTimeMillis();
        boolean repeat = message.id().equals(lastClickMessage) && now - lastClickAt < 400
                && Math.abs(offset - lastClickOffset) <= 1;
        clickCount = repeat ? clickCount + 1 : 1;
        lastClickAt = now;
        lastClickMessage = message.id();
        lastClickOffset = offset;

        selMessageId = message.id();
        pressLink = null;
        if (clickCount == 2) {
            int start = offset, end = offset;
            int at = Math.min(offset, text.length() - 1);
            boolean word = at >= 0 && isWordChar(text.charAt(at));
            if (!word && offset > 0 && isWordChar(text.charAt(offset - 1))) {
                word = true;
            }
            if (word) {
                while (start > 0 && isWordChar(text.charAt(start - 1))) start--;
                while (end < text.length() && isWordChar(text.charAt(end))) end++;
            }
            selAnchor = start;
            selFocus = end;
            selecting = false;
        } else if (clickCount >= 3) {
            selAnchor = 0;
            selFocus = text.length();
            selecting = false;
        } else {
            selAnchor = selFocus = offset;
            selecting = true;
            pressLink = linkAt(box, mx, my);
        }
        return true;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '\'';
    }

    /** Highlight behind the selected part of each line. */
    private void drawSelection(Gfx g, ChatItem item, int bx, int y, boolean out) {
        if (selMessageId == null || !selMessageId.equals(item.message().id()) || selAnchor == selFocus) return;
        String text = item.message().text();
        int a = Math.min(selAnchor, selFocus), b = Math.max(selAnchor, selFocus);
        int color = out ? 0x66FFFFFF : Theme.withAlpha(Theme.ACCENT, 0x99);
        int ty = y + item.textTop() + 4;
        int[] starts = item.lineStarts(), ends = item.lineEnds();
        for (int i = 0; i < starts.length; i++, ty += 10) {
            int s = starts[i], e = ends[i];
            int from = Math.max(a, s), to = Math.min(b, e);
            // The hidden space or line break after a line counts as selected when the selection goes on.
            boolean continues = b > e && a <= e && i + 1 < starts.length;
            if (from >= to && !continues) continue;
            if (from > to) continue;
            int x0 = bx + 6 + textWidth(text.substring(s, from));
            int x1 = bx + 6 + textWidth(text.substring(s, to)) + (continues ? 3 : 0);
            UiRender.fill(g, x0, ty - 1, x1, ty + 9, color);
        }
    }


    private void showSendFailure(ChatSendException.Reason reason, boolean upload) {
        Component text = switch (reason) {
            case TOO_LARGE -> tr("notice.image_too_large", maxImageMegabytes());
            case UNSUPPORTED -> tr("notice.image_unsupported");
            case RATE_LIMITED -> tr("notice.rate_limited");
            case FORBIDDEN -> tr("notice.message_forbidden");
            case FAILED -> tr(upload ? "notice.upload_failed" : "notice.message_failed");
        };
        showNotice(text, Icon.CLOSE, Theme.DANGER);
    }

    private int maxImageMegabytes() {
        return Math.max(1, chat().maxImageBytes() / (1024 * 1024));
    }

    // --- Image attachments ---

    /** Pending images of the open conversation (an empty, detached list when none is open). */
    private List<ChatAttachment> pending() {
        if (selectedFriendId < 0) return new ArrayList<>();
        return pendingImages.computeIfAbsent(selectedFriendId, id -> new ArrayList<>());
    }

    private boolean canAttachImages() {
        return chat().supportsImages() && hasChat() && groupView == null && !uploading && editingMessage == null;
    }

    private void pickImages() {
        if (!canAttachImages()) return;
        int friendId = selectedFriendId;
        FileDialogs.openImages(trs("chat.attach.title"), trs("chat.attach.filter"), paths -> {
            if (!paths.isEmpty()) this.minecraft.execute(() -> addImageFiles(friendId, paths));
        });
    }

    private void addImageFiles(int friendId, List<Path> paths) {
        addImages(friendId, CompletableFuture.supplyAsync(() -> {
            List<byte[]> files = new ArrayList<>();
            for (Path path : paths) {
                try {
                    if (!Files.isRegularFile(path)) continue;
                    if (Files.size(path) > MAX_IMAGE_FILE_BYTES) {
                        throw new ChatSendException(ChatSendException.Reason.TOO_LARGE, "File too large");
                    }
                    files.add(Files.readAllBytes(path));
                } catch (IOException e) {
                    System.out.println("[CraftProxy] Could not read " + path + ": " + e.getMessage());
                }
            }
            return files;
        }), null);
    }

    /** Result of turning raw image bytes into attachments off the render thread. */
    private record Prepared(List<ChatAttachment> images, ChatSendException.Reason error) {
    }

    /**
     * Converts the raw images into upload-ready attachments in the background and adds them to the
     * conversation. When nothing came out and {@code fallbackText} is set, it is pasted instead.
     */
    private void addImages(int friendId, CompletableFuture<List<byte[]>> source, String fallbackText) {
        int maxBytes = chat().maxImageBytes();
        preparingImages++;
        source.thenApply(raw -> {
            List<ChatAttachment> images = new ArrayList<>();
            ChatSendException.Reason error = null;
            for (byte[] data : raw) {
                try {
                    images.add(ImageCodec.prepareUpload(data, maxBytes));
                } catch (ChatSendException e) {
                    if (error == null) error = e.reason();
                }
            }
            return new Prepared(images, error);
        }).whenComplete((prepared, failure) -> this.minecraft.execute(() -> {
            preparingImages--;
            if (failure != null) {
                showSendFailure(ChatSendException.reasonOf(failure), true);
                return;
            }
            if (prepared.images().isEmpty() && prepared.error() == null) {
                if (fallbackText != null && !fallbackText.isEmpty() && friendId == selectedFriendId) {
                    chatField.box.insertText(fallbackText);
                }
                return;
            }
            List<ChatAttachment> list = pendingImages.computeIfAbsent(friendId, id -> new ArrayList<>());
            int room = Math.max(0, chat().maxImages() - list.size());
            list.addAll(prepared.images().subList(0, Math.min(room, prepared.images().size())));
            if (prepared.images().size() > room) {
                showNotice(tr("notice.image_limit", chat().maxImages()), Icon.IMAGE, Theme.WARNING);
            } else if (prepared.error() != null) {
                showSendFailure(prepared.error(), true);
            }
            if (friendId == selectedFriendId) this.setFocused(chatField.box);
        }));
    }

    private void removePendingImage(ChatAttachment image) {
        pending().remove(image);
        ChatImages.forget(image.id());
    }

    private void openViewer(List<String> urls, int index) {
        viewer = new ImageViewer(urls, index, this::copyToClipboard, url -> ClientCompat.openLink(this, url));
        this.setFocused(null);
    }

    /** Why a world invite to {@code friend} is not possible right now, or {@code null}. */
    private String inviteBlockReason(UserDto friend) {
        if (!WorldInvites.isInSingleplayerWorld()) return trs("invite.need_singleplayer");
        if (!isOnline(friend.name())) return trs("invite.offline");
        if (WorldInvites.isOnCooldown(friend.name())) return trs("invite.cooldown");
        return null;
    }

    private void inviteFriend(UserDto friend) {
        if (inviteBlockReason(friend) != null) return;
        String name = friend.name();
        showNotice(tr("notice.invite_sending", name), Icon.WORLD, Theme.ACCENT);
        WorldInvites.sendInvite(name, friend.minecraft_uuid(), success -> this.minecraft.execute(() -> {
            if (success) showNotice(tr("notice.invite_sent", name), Icon.CHECK, Theme.SUCCESS);
            else showNotice(tr("notice.invite_failed", name), Icon.CLOSE, Theme.DANGER);
        }));
    }

    private void confirmRemove(UserDto friend) {
        openDialog(new UiDialog(tr("remove.title"), tr("remove.message", friend.name()), tr("remove.confirm"), true, () -> {
            FriendManager manager = friendManager();
            if (manager == null) return;
            manager.removeFriend(friend.id()).thenAccept(success -> this.minecraft.execute(() -> {
                if (success) {
                    if (selectedFriendId == friend.id()) selectedFriendId = -1;
                    refreshData();
                    showNotice(tr("notice.removed", friend.name()), Icon.CHECK, Theme.SUCCESS);
                } else {
                    showNotice(tr("notice.remove_failed", friend.name()), Icon.CLOSE, Theme.DANGER);
                }
            })).exceptionally(ex -> {
                this.minecraft.execute(() -> showNotice(tr("notice.remove_failed", friend.name()), Icon.CLOSE, Theme.DANGER));
                return null;
            });
        }));
    }

    private void answerRequest(UserDto request, boolean accept) {
        FriendManager manager = friendManager();
        if (manager == null) return;
        (accept ? manager.acceptRequest(request.id()) : manager.declineRequest(request.id()))
                .thenAccept(success -> this.minecraft.execute(() -> {
                    if (success) {
                        refreshData();
                        if (accept) showNotice(tr("notice.accepted", request.name()), Icon.CHECK, Theme.SUCCESS);
                        else showNotice(tr("notice.declined", request.name()), Icon.CLOSE, Theme.TEXT_SECONDARY);
                    } else {
                        showNotice(tr("notice.action_failed"), Icon.CLOSE, Theme.DANGER);
                    }
                }))
                .exceptionally(ex -> {
                    this.minecraft.execute(() -> showNotice(tr("notice.action_failed"), Icon.CLOSE, Theme.DANGER));
                    return null;
                });
    }

    private void joinInvite(WorldInviteDto invite) {
        if (this.minecraft.level != null) {
            openDialog(new UiDialog(tr("join.title"), tr("join.message", invite.worldName(), invite.hostName()),
                    tr("join.confirm"), false, () -> WorldInvites.join(invite)));
        } else {
            WorldInvites.join(invite);
        }
    }

    /** Hides an invite locally; the host is not notified. */
    private void dismissInvite(WorldInviteDto invite) {
        FriendManager manager = friendManager();
        if (manager == null) return;
        manager.dismissWorldInvite(invite);
        showNotice(tr("notice.invite_dismissed", invite.hostName()), Icon.CLOSE, Theme.TEXT_SECONDARY);
    }

    private void copyToClipboard(String text) {
        this.minecraft.keyboardHandler.setClipboard(text);
        showNotice(tr("notice.copied"), Icon.COPY, Theme.ACCENT);
    }

    private void openFriendMenu(UserDto friend, int x, int y) {
        String reason = inviteBlockReason(friend);
        ContextMenu menu = new ContextMenu()
                .header(friend.name())
                .add(trs("menu.message"), Icon.CHAT, () -> selectFriend(friend))
                .add(trs("menu.profile"), Icon.USER, () -> CraftShotScreen.openProfile(friend.name()));
        String server = joinableServer(friend);
        if (server != null) {
            String block = joinServerBlockReason(server);
            menu.add(trs("menu.join_server"), Icon.PLAY, block == null, block, () -> joinFriendServer(friend, server));
        }
        menu.add(trs("menu.invite"), Icon.WORLD, reason == null, reason, () -> inviteFriend(friend))
                .add(trs("menu.copy_name"), Icon.COPY, () -> copyToClipboard(friend.name()));
        if (server != null) menu.add(trs("menu.copy_server"), Icon.COPY, () -> copyToClipboard(server));
        menu.separator();
        addReportPlayer(menu, friend.name());
        menu.danger(trs("menu.remove"), Icon.USER_REMOVE, () -> confirmRemove(friend));
        openContextMenu(menu, x, y);
    }

    // --- Joining a friend's server ---

    /** Server address the friend plays on, {@code null} when they are offline, in singleplayer or hide it. */
    private String joinableServer(UserDto friend) {
        if (!isOnline(friend.name())) return null;
        String server = serverByName.get(friend.name());
        return server == null || server.isBlank() ? null : server;
    }

    private String joinServerBlockReason(String server) {
        String current = FriendManager.currentServerAddress();
        if (current != null && server.equalsIgnoreCase(current)) return trs("join_server.already_there");
        return null;
    }

    private void joinFriendServer(UserDto friend, String server) {
        if (joinServerBlockReason(server) != null) return;
        if (this.minecraft.level != null) {
            openDialog(new UiDialog(tr("join_server.title"), tr("join_server.message", server, friend.name()),
                    tr("join.confirm"), false, () -> WorldInvites.joinServer(server, server)));
        } else {
            WorldInvites.joinServer(server, server);
        }
    }

    private void openRequestMenu(UserDto request, int x, int y) {
        openContextMenu(new ContextMenu()
                .header(request.name())
                .add(trs("request.accept"), Icon.CHECK, () -> answerRequest(request, true))
                .add(trs("menu.copy_name"), Icon.COPY, () -> copyToClipboard(request.name()))
                .separator()
                .danger(trs("request.decline"), Icon.CLOSE, () -> answerRequest(request, false))
                .also(menu -> addReportPlayer(menu, request.name())), x, y);
    }

    private void openInviteMenu(WorldInviteDto invite, int x, int y) {
        openContextMenu(new ContextMenu()
                .header(invite.worldName())
                .add(trs("menu.join"), Icon.PLAY, () -> joinInvite(invite))
                .add(trs("menu.copy_address"), Icon.COPY, () -> copyToClipboard(invite.tunnel_ip()))
                .separator()
                .danger(trs("menu.decline_invite"), Icon.CLOSE, () -> dismissInvite(invite)), x, y);
    }

    // --- Groups ---

    private boolean isGroupOwner(ChatGroup group) {
        return group != null && group.isOwner(chat().myUserId());
    }

    /** Shows the "new group" view in the chat pane: a name and the friends to put in. */
    private void startCreateGroup() {
        if (!chat().supportsGroups()) return;
        stopEditing();
        clearTextSelection();
        if (selectedFriendId >= 0) drafts.put(selectedFriendId, chatField.getValue());
        groupView = GroupView.CREATE;
        groupPicks.clear();
        groupNameField.setValue("");
        groupScroll.scrollToTop();
        chatAppear.set(0.0F);
        this.setFocused(groupNameField.box);
    }

    /** Members and settings of {@code group} in the chat pane (rename and members for the owner). */
    private void openGroupManage(ChatGroup group) {
        if (group == null) return;
        if (selectedFriendId != group.key()) selectChat(group.key(), group.name());
        stopEditing();
        clearTextSelection();
        groupView = GroupView.MANAGE;
        groupNameField.setValue(group.name());
        groupScroll.scrollToTop();
        chatAppear.set(0.0F);
        this.setFocused(null);
    }

    private void closeGroupView() {
        if (groupView == null) return;
        groupView = null;
        groupPicks.clear();
        groupNameField.setVisible(false);
        chatAppear.set(0.0F);
        if (hasChat()) this.setFocused(chatField.box);
    }

    private boolean canSubmitGroupView() {
        if (groupBusy || groupView == null) return false;
        if (groupView == GroupView.CREATE) {
            return groupPicks.size() >= 2 && groupPicks.size() <= chat().maxGroupMembers();
        }
        ChatGroup group = selectedGroup();
        String name = groupNameField.getValue().strip();
        return isGroupOwner(group) && !name.isEmpty() && !name.equals(group.name());
    }

    /** Creates the new group, or saves the new name of the managed one. */
    private void submitGroupView() {
        if (!canSubmitGroupView()) return;
        String name = groupNameField.getValue().strip();
        groupBusy = true;
        if (groupView == GroupView.CREATE) {
            List<Integer> members = List.copyOf(groupPicks);
            chat().createGroup(name, members).whenComplete((key, error) -> this.minecraft.execute(() -> {
                groupBusy = false;
                if (error != null) {
                    showNotice(tr("notice.group_create_failed"), Icon.CLOSE, Theme.DANGER);
                    return;
                }
                ChatGroup group = chat().group(key);
                selectChat(key, group != null ? group.name() : name);
                showNotice(tr("notice.group_created"), Icon.CHECK, Theme.SUCCESS);
            }));
            return;
        }
        ChatGroup group = selectedGroup();
        chat().renameGroup(group.key(), name).whenComplete((ignored, error) -> this.minecraft.execute(() -> {
            groupBusy = false;
            if (error != null) {
                showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            if (selectedFriendId == group.key()) chatField.box.setHint(hint(tr("chat.hint", name)));
            showNotice(tr("notice.group_renamed", name), Icon.CHECK, Theme.SUCCESS);
        }));
    }

    private void addGroupMember(ChatGroup group, UserDto friend) {
        if (groupBusy) return;
        groupBusy = true;
        chat().addGroupMember(group.key(), friend.id()).whenComplete((ignored, error) -> this.minecraft.execute(() -> {
            groupBusy = false;
            if (error != null) showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
            else showNotice(tr("notice.group_member_added", friend.name()), Icon.CHECK, Theme.SUCCESS);
        }));
    }

    private void confirmRemoveMember(ChatGroup group, ChatGroup.Member member) {
        openDialog(new UiDialog(tr("group.remove_member.title"), tr("group.remove_member.message", member.name(), group.name()),
                tr("group.remove_member.confirm"), true, () -> {
            groupBusy = true;
            chat().removeGroupMember(group.key(), member.id()).whenComplete((ignored, error) -> this.minecraft.execute(() -> {
                groupBusy = false;
                if (error != null) showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                else showNotice(tr("notice.group_member_removed", member.name()), Icon.CHECK, Theme.TEXT_SECONDARY);
            }));
        }));
    }

    private void confirmLeave(ChatGroup group) {
        Component message = group.world()
                ? tr("group.leave.message_world", group.name())
                : tr("group.leave.message", group.name());
        openDialog(new UiDialog(tr("group.leave.title"), message, tr("group.leave.confirm"), true,
                () -> chat().leaveGroup(group.key()).whenComplete((ignored, error) -> this.minecraft.execute(() -> {
                    if (error != null) {
                        showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                        return;
                    }
                    if (selectedFriendId == group.key()) {
                        closeGroupView();
                        drafts.remove(group.key());
                        selectedFriendId = -1;
                    }
                    showNotice(tr("notice.group_left", group.name()), Icon.CHECK, Theme.TEXT_SECONDARY);
                }))));
    }

    private void openGroupMenu(ChatGroup group, int x, int y) {
        openContextMenu(new ContextMenu()
                .header(group.name())
                .add(trs("menu.message"), Icon.CHAT, () -> selectChat(group.key(), group.name()))
                .add(trs(isGroupOwner(group) ? "group.manage" : "group.members"), Icon.GROUP, () -> openGroupManage(group))
                .add(trs("group.copy_name"), Icon.COPY, () -> copyToClipboard(group.name()))
                .separator()
                .danger(trs("group.leave"), Icon.CLOSE, () -> confirmLeave(group)), x, y);
    }

    /** Friends sorted by name, for the group views. */
    private List<UserDto> friendsByName() {
        List<UserDto> sorted = new ArrayList<>(friends);
        sorted.sort(Comparator.comparing(friend -> friend.name().toLowerCase(Locale.ROOT)));
        return sorted;
    }

    private UserDto friendById(int id) {
        for (UserDto friend : friends) {
            if (friend.id() == id) return friend;
        }
        return null;
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    @Override
    protected int noticeY() {
        int below = wy + wh + 16;
        return below + 9 < this.height ? below : wy + wh - 46;
    }

    @Override
    protected int noticeCenterX() {
        // Inside the window the pill belongs to the chat pane, not across the sidebar divider.
        boolean inside = noticeY() < wy + wh;
        return inside ? wx + sideW + (ww - sideW) / 2 : super.noticeCenterX();
    }

    @Override
    protected int noticeMaxWidth() {
        return noticeY() < wy + wh ? ww - sideW - 24 : super.noticeMaxWidth();
    }

    @Override
    protected int noticeMaxRight() {
        return noticeY() < wy + wh ? wx + ww - 8 : super.noticeMaxRight();
    }

    @Override
    protected void drawBackdrop(Gfx g, int mx, int my) {
        hits.clear();
        for (UserDto friend : friends) refreshOnlineStatus(friend.name(), false);
        updateSearches();

        drawWindow(g, wx, wy, ww, wh);
        drawHeader(g, mx, my);
        drawSidebar(g, mx, my);
        drawChatPane(g, mx, my);
    }

    private void drawHeader(Gfx g, int mx, int my) {
        drawButton(g, sidebarButton, mx, my);
        g.blit(FRIENDS_ICON, wx + 28, wy + 7, 0.0F, 0.0F, 16, 16, 16, 16, 16, 16);
        Component title = tr("title").withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, wx + 50, wy + 11, Theme.TEXT);
        int online = 0;
        for (UserDto friend : friends) if (isOnline(friend.name())) online++;
        String summary = trs(friends.size() == 1 ? "header.summary.one" : "header.summary", online, friends.size());
        int sx = wx + 50 + this.font.width(title) + 8;
        UiRender.roundRect(g, sx, wy + 10, 3, 3, 1, online > 0 ? Theme.ONLINE : Theme.OFFLINE);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, summary, craftShotButton.x - sx - 16), sx + 7, wy + 11, Theme.TEXT_MUTED);
        drawButton(g, craftShotButton, mx, my);
        int unread = CraftShotNotifications.unread();
        if (unread > 0) UiRender.countBadge(g, this.font, unread, craftShotButton.x + craftShotButton.w + 2, craftShotButton.y - 3);
        drawButton(g, settingsButton, mx, my);
        drawButton(g, closeButton, mx, my);
        UiRender.divider(g, wx + 1, wx + ww - 1, headerBottom - 1, Theme.BORDER);
    }

    // --- Sidebar ---

    /** Filter chips above the chat list: everything, online friends, or group chats. */
    private enum ChatFilter {
        ALL("filter.all"), ONLINE("filter.online"), GROUPS("filter.groups");

        final String key;

        ChatFilter(String key) {
            this.key = key;
        }
    }

    private static final String FILTER_KEY = "social_filter";

    private enum SidebarMode {EXPANDED, COLLAPSED}

    private static final String SIDEBAR_KEY = "social_sidebar";
    /** Width of the collapsed sidebar: one column of chat avatars. */
    private static final int RAIL_W = 34;
    private static final int RAIL_ITEM_H = 26;

    private enum RowKind {SECTION, INVITE, REQUEST, FRIEND, HERE, GROUP, EMPTY, ADD, HIT_CHAT, HIT}

    /** {@code message} is the search result of {@link RowKind#HIT} rows. */
    private record Row(RowKind kind, String key, String label, int count, int accent, UserDto user, WorldInviteDto invite,
                       ChatGroup group, ChatMessage message) {
        Row(RowKind kind, String key, String label, int count, int accent, UserDto user, WorldInviteDto invite,
            ChatGroup group) {
            this(kind, key, label, count, accent, user, invite, group, null);
        }

        Row(RowKind kind, String key, String label, int count, int accent, UserDto user, WorldInviteDto invite) {
            this(kind, key, label, count, accent, user, invite, null);
        }

        int height() {
            return switch (kind) {
                case SECTION -> SECTION_H;
                case INVITE -> INVITE_H;
                case REQUEST, FRIEND, HERE, GROUP -> FRIEND_H;
                case EMPTY -> EMPTY_H;
                case ADD -> ADD_H;
                case HIT_CHAT -> HIT_CHAT_H;
                case HIT -> FRIEND_H;
            };
        }
    }

    private String query() {
        return searchField == null ? "" : searchField.getValue().trim().toLowerCase(Locale.ROOT);
    }

    private static boolean matches(String value, String query) {
        return query.isEmpty() || value.toLowerCase(Locale.ROOT).contains(query);
    }

    private List<Row> buildRows() {
        List<Row> rows = new ArrayList<>();
        if (friendManager() == null || MCTunnelClient.craftshotToken == null) {
            rows.add(new Row(RowKind.EMPTY, "offline", trs("empty.not_connected"), 0, 0, null, null));
            return rows;
        }
        String q = query();
        // Vanilla hides the field hint while focused, so the add mode explains itself here.
        if (addHintMode && q.isEmpty()) rows.add(new Row(RowKind.EMPTY, "add_hint", trs("add.hint"), 0, 0, null, null));

        List<WorldInviteDto> invites = worldInvites.stream()
                .filter(i -> matches(i.hostName(), q) || matches(i.worldName(), q)).toList();
        List<UserDto> pending = requests.stream().filter(r -> matches(r.name(), q)).toList();

        section(rows, "invites", trs("section.invites"), invites.size(), Theme.ACCENT, () -> {
            for (WorldInviteDto invite : invites) rows.add(new Row(RowKind.INVITE, null, null, 0, 0, null, invite));
        });
        section(rows, "requests", trs("section.requests"), pending.size(), Theme.WARNING, () -> {
            for (UserDto request : pending) rows.add(new Row(RowKind.REQUEST, null, null, 0, 0, request, null));
        });
        // CraftProxy players on the same server (badge in the tab list) who are not friends yet.
        Set<Integer> known = new HashSet<>();
        for (UserDto friend : friends) known.add(friend.id());
        for (UserDto request : requests) known.add(request.id());
        hereById.clear();
        List<UserDto> here = new ArrayList<>();
        for (ModBadgeManager.BadgeUser user : ModBadgeManager.playersHere()) {
            if (user.isFriend() || known.contains(user.id()) || !matches(user.name(), q)) continue;
            hereById.put(user.id(), user);
            here.add(new UserDto(user.id(), user.name(), user.uuid().toString()));
        }
        section(rows, "here", trs("section.here"), here.size(), 0, () -> {
            for (UserDto user : here) rows.add(new Row(RowKind.HERE, null, null, 0, 0, user, null));
        });

        List<Row> chats = chatRows(q);
        String chatsLabel = switch (chatFilter) {
            case ALL -> trs("section.chats");
            case ONLINE -> trs("section.online");
            case GROUPS -> trs("section.groups");
        };
        // Only a heading when invites, requests or players here come first.
        if (!rows.isEmpty() && !chats.isEmpty()) {
            section(rows, "chats", chatsLabel, chats.size(), 0, () -> rows.addAll(chats));
        } else {
            rows.addAll(chats);
        }

        if (chatFilter != ChatFilter.ALL) {
            if (chats.isEmpty()) {
                String empty = !q.isEmpty() ? trs("empty.no_match")
                        : chatFilter == ChatFilter.ONLINE ? trs("empty.nobody_online") : trs("empty.no_groups");
                rows.add(new Row(RowKind.EMPTY, "empty", empty, 0, 0, null, null));
            }
        } else if (rows.isEmpty()) {
            if (q.isEmpty()) {
                rows.add(new Row(RowKind.EMPTY, "empty", trs("empty.no_friends"), 0, 0, null, null));
            } else {
                // No local match: offer sending a friend request to the typed name.
                rows.add(new Row(RowKind.ADD, "add", searchName(), 0, 0, null, null));
            }
        }
        addMessageHits(rows);
        return rows;
    }

    /** Messages found by the search field, grouped by chat (the chat with the newest hit first). */
    private void addMessageHits(List<Row> rows) {
        String typed = searchName();
        if (typed.length() < 2 || !typed.equals(globalQuery)) return;
        if (globalLoading) {
            rows.add(new Row(RowKind.EMPTY, "searching", trs("search.searching"), 0, 0, null, null));
            return;
        }
        if (globalHits.isEmpty()) return;
        Map<Integer, List<ChatMessage>> byChat = new java.util.LinkedHashMap<>();
        for (ChatMessage hit : globalHits) byChat.computeIfAbsent(hit.friendId(), k -> new ArrayList<>()).add(hit);
        section(rows, "messages", trs("section.messages"), globalHits.size(), 0, () -> {
            for (Map.Entry<Integer, List<ChatMessage>> chatHits : byChat.entrySet()) {
                rows.add(new Row(RowKind.HIT_CHAT, "hit-chat:" + chatHits.getKey(), chatNameFor(chatHits.getKey()),
                        chatHits.getValue().size(), 0, null, null));
                for (ChatMessage hit : chatHits.getValue()) {
                    rows.add(new Row(RowKind.HIT, null, null, 0, 0, null, null, null, hit));
                }
            }
        });
    }

    /**
     * Friends and groups in one list like a messenger: newest conversation on top; without
     * messages online friends first, then by name. The search finds a group by a member's name too.
     * The chips narrow it to online friends (AFK at the bottom) or to group chats.
     */
    private List<Row> chatRows(String q) {
        ChatService chat = chat();
        List<Row> chats = new ArrayList<>();
        if (chatFilter != ChatFilter.ONLINE) {
            for (ChatGroup group : chat.groups()) {
                boolean found = matches(group.name(), q);
                for (ChatGroup.Member member : group.members()) found |= matches(member.name(), q);
                if (found) chats.add(new Row(RowKind.GROUP, null, null, 0, 0, null, null, group));
            }
        }
        if (chatFilter != ChatFilter.GROUPS) {
            for (UserDto friend : friends) {
                if (chatFilter == ChatFilter.ONLINE && !isOnline(friend.name())) continue;
                if (matches(friend.name(), q)) chats.add(new Row(RowKind.FRIEND, null, null, 0, 0, friend, null));
            }
        }
        Comparator<Row> order = Comparator.comparingLong((Row row) -> chat.lastActivity(chatKey(row))).reversed()
                .thenComparing(row -> row.kind() == RowKind.FRIEND && !isOnline(row.user().name()))
                .thenComparing(row -> chatName(row).toLowerCase(Locale.ROOT));
        if (chatFilter == ChatFilter.ONLINE) order = Comparator.comparing((Row row) -> isAfk(row.user().name())).thenComparing(order);
        chats.sort(order);
        return chats;
    }

    private static int chatKey(Row row) {
        return row.group() != null ? row.group().key() : row.user().id();
    }

    private static String chatName(Row row) {
        return row.group() != null ? row.group().name() : row.user().name();
    }

    private void section(List<Row> rows, String key, String label, int count, int accent, Runnable children) {
        if (count == 0) return;
        rows.add(new Row(RowKind.SECTION, key, label, count, accent, null, null));
        if (!collapsedSections.contains(key)) children.run();
    }

    private void drawSidebar(Gfx g, int mx, int my) {
        int top = headerBottom;
        int bottom = wy + wh - 1;
        // Sidebar background: only the bottom-left corner follows the rounded window.
        UiRender.roundRect(g, wx + 1, top, sideW - 1, bottom - top, 5, Theme.SIDEBAR);
        UiRender.fill(g, wx + 1, top, wx + sideW, top + 6, Theme.SIDEBAR);
        UiRender.fill(g, wx + sideW - 6, top, wx + sideW, bottom, Theme.SIDEBAR);
        UiRender.fill(g, wx + sideW, top, wx + sideW + 1, bottom, Theme.BORDER);
        if (sidebarCollapsed) {
            drawRail(g, top, bottom, mx, my);
            return;
        }

        searchField.draw(g, mx, my);
        // Leaving the field ends "add mode".
        if (addHintMode && !searchField.isFocused()) addHintMode = false;
        drawButton(g, addButton, mx, my);
        drawButton(g, groupButton, mx, my);
        if (groupView == GroupView.CREATE) UiRender.roundBorder(g, groupButton.x, groupButton.y, groupButton.w, groupButton.h, 3, Theme.ACCENT);
        if (addHintMode) UiRender.roundBorder(g, addButton.x, addButton.y, addButton.w, addButton.h, 3, Theme.ACCENT);

        drawFilterChips(g, wx + 8, headerBottom + 30, sideW - 16, mx, my);
        int listTop = headerBottom + 48;
        listScroll.setBounds(wx + 4, listTop, sideW - 6, bottom - 4 - listTop);
        List<Row> rows = buildRows();
        int contentH = 2;
        for (Row row : rows) contentH += row.height();
        listScroll.setContentHeight(contentH);
        listScroll.update();

        listScroll.begin(g);
        hits.clip(listScroll.x, listScroll.y, listScroll.w, listScroll.h);
        boolean inList = listScroll.contains(mx, my);
        int rx = listScroll.x + 2;
        int rw = listScroll.w - 8;
        int ry = listScroll.y - listScroll.offset();
        for (Row row : rows) {
            int h = row.height();
            if (ry + h >= listScroll.y && ry <= listScroll.y + listScroll.h) {
                boolean hovered = inList && UiRender.inside(mx, my, rx, ry, rw, h);
                switch (row.kind()) {
                    case SECTION -> drawSectionRow(g, row, rx, ry, rw, hovered);
                    case INVITE -> drawInviteRow(g, row.invite(), rx, ry, rw, hovered, inList, mx, my);
                    case REQUEST -> drawRequestRow(g, row.user(), rx, ry, rw, hovered, inList, mx, my);
                    case FRIEND -> drawFriendRow(g, row.user(), rx, ry, rw, hovered);
                    case HERE -> drawHereRow(g, row.user(), rx, ry, rw, hovered, inList, mx, my);
                    case GROUP -> drawGroupRow(g, row.group(), rx, ry, rw, hovered);
                    case EMPTY -> drawEmptyRow(g, row.label(), rx, ry, rw);
                    case ADD -> drawAddRow(g, row.label(), rx, ry, rw, inList, mx, my);
                    case HIT_CHAT -> drawHitChatRow(g, row, rx, ry, rw);
                    case HIT -> drawHitRow(g, row.message(), rx, ry, rw, hovered);
                }
            }
            ry += h;
        }
        hits.clearClip();
        listScroll.end(g, mx, my);
    }

    /**
     * The collapsed sidebar: a search button and a badge for requests and invites (both expand the
     * sidebar), then one avatar per chat in the usual order, with unread counts; the name is the tooltip.
     */
    private void drawRail(Gfx g, int top, int bottom, int mx, int my) {
        int cx = wx + sideW / 2;
        int y = top + 6;
        boolean loggedIn = friendManager() != null && MCTunnelClient.craftshotToken != null;
        railButton(g, "rail:search", cx, y, Icon.SEARCH, 0, trs("sidebar.search"), mx, my, () -> {
            setSidebarCollapsed(false);
            this.setFocused(searchField.box);
        });
        y += RAIL_ITEM_H - 4;
        int waiting = loggedIn ? requests.size() + worldInvites.size() : 0;
        if (waiting > 0) {
            railButton(g, "rail:requests", cx, y, worldInvites.isEmpty() ? Icon.USER_ADD : Icon.WORLD, waiting,
                    trs("sidebar.waiting", waiting), mx, my, () -> setSidebarCollapsed(false));
            y += RAIL_ITEM_H - 4;
        }
        UiRender.divider(g, wx + 7, wx + sideW - 6, y + 1, Theme.DIVIDER);
        int listTop = y + 4;
        listScroll.setBounds(wx + 1, listTop, sideW - 1, bottom - 4 - listTop);
        List<Row> chats = loggedIn ? chatRows("") : List.of();
        listScroll.setContentHeight(chats.size() * RAIL_ITEM_H + 2);
        listScroll.update();

        listScroll.begin(g);
        hits.clip(listScroll.x, listScroll.y, listScroll.w, listScroll.h);
        boolean inList = listScroll.contains(mx, my);
        int ry = listScroll.y - listScroll.offset();
        for (Row row : chats) {
            if (ry + RAIL_ITEM_H >= listScroll.y && ry <= listScroll.y + listScroll.h) {
                drawRailChat(g, row, wx + 3, ry, sideW - 6, inList && UiRender.inside(mx, my, wx + 3, ry, sideW - 6, RAIL_ITEM_H));
            }
            ry += RAIL_ITEM_H;
        }
        hits.clearClip();
        listScroll.end(g, mx, my);
    }

    private void drawRailChat(Gfx g, Row row, int x, int y, int w, boolean hovered) {
        int key = chatKey(row);
        boolean selected = key == selectedFriendId;
        float t = hover.update("rail:" + key, hovered);
        int bg = selected ? Theme.SURFACE_ACTIVE : Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (selected || t > 0.01F) UiRender.roundRect(g, x, y + 1, w, RAIL_ITEM_H - 2, 4, bg);
        if (selected) UiRender.roundRect(g, x, y + 7, 2, RAIL_ITEM_H - 14, 1, Theme.ACCENT);
        int hx = x + (w - 18) / 2;
        if (row.group() != null) {
            drawGroupAvatar(g, row.group(), hx, y + 4, 18, bg);
        } else {
            UserDto friend = row.user();
            UiRender.head(g, SkinManager.getSkin(friend.name(), friend.minecraft_uuid()).get().texture(), hx, y + 4, 18, bg);
            UiRender.statusDot(g, hx + 17, y + 21, 5, statusColor(friend.name()), bg);
        }
        UiRender.countBadge(g, this.font, chat().unreadCount(key), hx + 22, y + 1);
        if (hovered) showTooltip(chatName(row));
        if (row.group() != null) {
            ChatGroup group = row.group();
            hits.add(x, y, w, RAIL_ITEM_H, (cx, cy) -> selectChat(group.key(), group.name()), (cx, cy) -> openGroupMenu(group, cx, cy));
        } else {
            UserDto friend = row.user();
            hits.add(x, y, w, RAIL_ITEM_H, (cx, cy) -> selectFriend(friend), (cx, cy) -> openFriendMenu(friend, cx, cy));
        }
    }

    private void railButton(Gfx g, String key, int cx, int y, Icon icon, int count, String tooltip, int mx, int my, Runnable action) {
        int size = 20;
        int x = cx - size / 2;
        boolean hovered = UiRender.inside(mx, my, x, y, size, size);
        float t = hover.update(key, hovered);
        UiRender.roundRect(g, x, y, size, size, 4, Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t));
        icon.drawCentered(g, cx, y + size / 2, 1, Theme.mix(Theme.TEXT_SECONDARY, Theme.TEXT, t));
        if (count > 0) UiRender.countBadge(g, this.font, count, x + size + 3, y - 3);
        if (hovered) showTooltip(tooltip);
        hits.add(x, y, size, size, () -> {
            UiButton.playClick();
            action.run();
        });
    }

    /** The "All · Online N · Groups N" chips, sharing the row's width like a segmented control. */
    private void drawFilterChips(Gfx g, int x, int y, int w, int mx, int my) {
        ChatFilter[] filters = ChatFilter.values();
        int online = 0;
        if (friendManager() != null) {
            for (UserDto friend : friends) if (isOnline(friend.name())) online++;
        }
        int groups = friendManager() != null ? chat().groups().size() : 0;
        String[] labels = new String[filters.length];
        String[] counts = new String[filters.length];
        for (int i = 0; i < filters.length; i++) {
            labels[i] = trs(filters[i].key);
            int count = switch (filters[i]) {
                case ALL -> 0;
                case ONLINE -> online;
                case GROUPS -> groups;
            };
            counts[i] = count > 0 ? (count > 99 ? "99+" : Integer.toString(count)) : null;
        }
        int gap = 3;
        int[] textW = new int[filters.length];
        int total = 0;
        boolean withCounts = true;
        for (int pass = 0; pass < 2; pass++) {
            total = 0;
            for (int i = 0; i < filters.length; i++) {
                textW[i] = this.font.width(labels[i]) + (withCounts && counts[i] != null ? 3 + this.font.width(counts[i]) : 0);
                total += textW[i];
            }
            // Too narrow for the counts with some padding: show the labels only.
            if (total + gap * (filters.length - 1) + 8 * filters.length <= w) break;
            withCounts = false;
        }
        int extra = Math.max(0, w - total - gap * (filters.length - 1));
        int cx = x;
        for (int i = 0; i < filters.length; i++) {
            ChatFilter filter = filters[i];
            int cw = i == filters.length - 1 ? x + w - cx : textW[i] + extra / filters.length;
            boolean selected = filter == chatFilter;
            boolean hovered = UiRender.inside(mx, my, cx, y, cw, CHIP_H);
            float t = hover.update("chip:" + filter.key, hovered && !selected);
            int bg = selected ? Theme.ACCENT : Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t);
            UiRender.roundRect(g, cx, y, cw, CHIP_H, 4, bg);
            int tx = cx + (cw - textW[i]) / 2;
            int labelColor = selected ? Theme.TEXT_ON_ACCENT : Theme.mix(Theme.TEXT_SECONDARY, Theme.TEXT, t);
            UiRender.text(g, this.font, labels[i], tx, y + 3, labelColor);
            if (withCounts && counts[i] != null) {
                int countColor = selected ? Theme.withAlpha(Theme.TEXT_ON_ACCENT, 0xB0) : Theme.TEXT_MUTED;
                UiRender.text(g, this.font, counts[i], tx + this.font.width(labels[i]) + 3, y + 3, countColor);
            }
            hits.add(cx, y, cw, CHIP_H, () -> {
                if (chatFilter == filter) return;
                chatFilter = filter;
                ClientSettings.setChoice(FILTER_KEY, filter);
                listScroll.scrollToTop();
            });
            cx += cw + gap;
        }
    }

    private void drawSectionRow(Gfx g, Row row, int x, int y, int w, boolean hovered) {
        boolean collapsed = collapsedSections.contains(row.key());
        float t = hover.update("section:" + row.key(), hovered);
        int color = Theme.mix(Theme.TEXT_MUTED, Theme.TEXT_SECONDARY, t);
        Icon chevron = collapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_DOWN;
        chevron.drawCentered(g, x + 6, y + 9, 1, color);
        String label = row.label().toUpperCase(Locale.ROOT);
        UiRender.text(g, this.font, label, x + 13, y + 6, color);
        int cx = x + 13 + this.font.width(label) + 5;
        if (row.accent() != 0) {
            UiRender.pill(g, this.font, Integer.toString(row.count()), cx, y + 4, Theme.withAlpha(row.accent(), 0x40), Theme.shade(row.accent(), 0.35F));
        } else {
            UiRender.text(g, this.font, Integer.toString(row.count()), cx, y + 6, Theme.withAlpha(Theme.TEXT_MUTED, 0xB0));
        }
        hits.add(x, y, w, SECTION_H, () -> {
            if (!collapsedSections.remove(row.key())) collapsedSections.add(row.key());
        });
    }

    private void drawFriendRow(Gfx g, UserDto friend, int x, int y, int w, boolean hovered) {
        boolean selected = friend.id() == selectedFriendId;
        float t = hover.update("friend:" + friend.id(), hovered);
        int bg = selected ? Theme.SURFACE_ACTIVE : Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (selected || t > 0.01F) UiRender.roundRect(g, x, y + 1, w, FRIEND_H - 2, 4, bg);
        if (selected) UiRender.roundRect(g, x, y + 7, 2, FRIEND_H - 14, 1, Theme.ACCENT);

        boolean online = isOnline(friend.name());
        Identifier skin = SkinManager.getSkin(friend.name(), friend.minecraft_uuid()).get().texture();
        UiRender.head(g, skin, x + 6, y + 4, 18, bg);
        UiRender.statusDot(g, x + 23, y + 21, 5, statusColor(friend.name()), bg);

        int unread = chat().unreadCount(friend.id());
        int badgeSpace = unread > 0 ? 18 : 0;
        int textX = x + 30;
        int textW = w - 30 - 4 - badgeSpace;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, friend.name(), textW), textX, y + 4, online || selected ? Theme.TEXT : Theme.TEXT_SECONDARY);

        ChatMessage last = chat().lastMessage(friend.id());
        String sub;
        int subColor;
        if (last != null) {
            sub = (last.outgoing() ? trs("chat.you_prefix") : "") + last.previewText();
            subColor = unread > 0 ? Theme.TEXT_SECONDARY : Theme.TEXT_MUTED;
        } else if (online) {
            sub = onlineText(friend.name());
            subColor = Theme.mix(statusColor(friend.name()), Theme.TEXT_MUTED, 0.35F);
        } else {
            String seen = lastSeenText(friend.name());
            sub = seen != null ? seen : trs("status.offline");
            subColor = Theme.TEXT_MUTED;
        }
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, sub, textW), textX, y + 14, subColor);
        UiRender.countBadge(g, this.font, unread, x + w - 5, y + 9);

        hits.add(x, y, w, FRIEND_H, (mx, my) -> selectFriend(friend), (mx, my) -> openFriendMenu(friend, mx, my));
    }

    private void drawGroupRow(Gfx g, ChatGroup group, int x, int y, int w, boolean hovered) {
        boolean selected = group.key() == selectedFriendId;
        float t = hover.update("group:" + group.key(), hovered);
        int bg = selected ? Theme.SURFACE_ACTIVE : Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (selected || t > 0.01F) UiRender.roundRect(g, x, y + 1, w, FRIEND_H - 2, 4, bg);
        if (selected) UiRender.roundRect(g, x, y + 7, 2, FRIEND_H - 14, 1, Theme.ACCENT);

        drawGroupAvatar(g, group, x + 6, y + 4, 18, bg);

        int unread = chat().unreadCount(group.key());
        int badgeSpace = unread > 0 ? 18 : 0;
        int textX = x + 30;
        int textW = w - 30 - 4 - badgeSpace;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, group.name(), textW), textX, y + 4, Theme.TEXT);

        ChatMessage last = chat().lastMessage(group.key());
        String sub;
        if (last != null) {
            String who = last.outgoing() ? trs("chat.you_prefix")
                    : last.senderName() != null ? last.senderName() + ": " : "";
            sub = who + last.previewText();
        } else {
            sub = memberSummary(group);
        }
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, sub, textW), textX, y + 14,
                unread > 0 ? Theme.TEXT_SECONDARY : Theme.TEXT_MUTED);
        UiRender.countBadge(g, this.font, unread, x + w - 5, y + 9);

        hits.add(x, y, w, FRIEND_H, (mx, my) -> selectChat(group.key(), group.name()), (mx, my) -> openGroupMenu(group, mx, my));
    }

    /** "You, Ari, Bella" (as far as it fits where it is drawn). */
    private String memberSummary(ChatGroup group) {
        StringBuilder text = new StringBuilder(trs("group.you"));
        for (ChatGroup.Member member : group.members()) text.append(", ").append(member.name());
        return text.toString();
    }

    /**
     * Avatar of a group: the world icon for world groups, otherwise the heads of two members,
     * one over the other's corner (like a group in a messenger).
     */
    private void drawGroupAvatar(Gfx g, ChatGroup group, int x, int y, int size, int bg) {
        List<ChatGroup.Member> members = group.members();
        if (group.world() || members.size() < 2) {
            UiRender.roundRect(g, x, y, size, size, 3, group.world() ? 0xFF1F5130 : Theme.ACCENT_DIM);
            Icon icon = group.world() ? Icon.WORLD : Icon.GROUP;
            icon.drawCentered(g, x + size / 2, y + size / 2, size >= 20 ? 2 : 1, group.world() ? 0xFF7CE0A0 : Theme.ACCENT_HOVER);
            return;
        }
        int small = size * 2 / 3;
        ChatGroup.Member back = members.get(0);
        ChatGroup.Member front = members.get(1);
        UiRender.head(g, SkinManager.getSkin(back.name(), back.uuid()).get().texture(), x, y, small, bg);
        int fx = x + size - small;
        int fy = y + size - small;
        UiRender.roundRect(g, fx - 1, fy - 1, small + 2, small + 2, 2, bg);
        UiRender.head(g, SkinManager.getSkin(front.name(), front.uuid()).get().texture(), fx, fy, small, bg);
    }

    private void drawRequestRow(Gfx g, UserDto request, int x, int y, int w, boolean hovered, boolean inList, int mx, int my) {
        float t = hover.update("request:" + request.id(), hovered);
        int bg = Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (t > 0.01F) UiRender.roundRect(g, x, y + 1, w, FRIEND_H - 2, 4, bg);

        Identifier skin = SkinManager.getSkin(request.name(), request.minecraft_uuid()).get().texture();
        UiRender.head(g, skin, x + 6, y + 4, 18, bg);

        int buttonsX = x + w - 36;
        int textW = buttonsX - (x + 30) - 4;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, request.name(), textW), x + 30, y + 4, Theme.TEXT);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, trs("request.subtitle"), textW), x + 30, y + 14, Theme.TEXT_MUTED);

        hits.add(x, y, w, FRIEND_H, null, (cx, cy) -> openRequestMenu(request, cx, cy));
        miniButton(g, "accept:" + request.id(), buttonsX, y + 6, Icon.CHECK, Theme.SUCCESS, trs("request.accept"),
                inList, mx, my, () -> answerRequest(request, true));
        miniButton(g, "decline:" + request.id(), buttonsX + 18, y + 6, Icon.CLOSE, Theme.DANGER, trs("request.decline"),
                inList, mx, my, () -> answerRequest(request, false));
    }

    /** A CraftProxy player on the same server: add as friend, or message them if they allow it. */
    private void drawHereRow(Gfx g, UserDto user, int x, int y, int w, boolean hovered, boolean inList, int mx, int my) {
        ModBadgeManager.BadgeUser badge = hereById.get(user.id());
        boolean selected = user.id() == selectedFriendId;
        float t = hover.update("here:" + user.id(), hovered);
        int bg = selected ? Theme.SURFACE_ACTIVE : Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (selected || t > 0.01F) UiRender.roundRect(g, x, y + 1, w, FRIEND_H - 2, 4, bg);

        Identifier skin = SkinManager.getSkin(user.name(), user.minecraft_uuid()).get().texture();
        UiRender.head(g, skin, x + 6, y + 4, 18, bg);

        boolean requested = badge != null && badge.isRequested();
        boolean canDm = badge != null && badge.can_dm();
        int buttons = (requested ? 0 : 1) + (canDm ? 1 : 0);
        int buttonsX = x + w - 18 * buttons;
        int textW = buttonsX - (x + 30) - 4;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, user.name(), textW), x + 30, y + 4, Theme.TEXT);
        String sub = trs(requested ? "here.requested" : "here.subtitle");
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, sub, textW), x + 30, y + 14, Theme.TEXT_MUTED);

        hits.add(x, y, w, FRIEND_H, canDm ? (cx, cy) -> selectFriend(user) : null,
                (cx, cy) -> openPlayerMenu(user.name(), cx, cy));
        int bx = buttonsX;
        if (canDm) {
            miniButton(g, "here-dm:" + user.id(), bx, y + 6, Icon.CHAT, Theme.ACCENT, trs("menu.message"),
                    inList, mx, my, () -> selectFriend(user));
            bx += 18;
        }
        if (!requested) {
            miniButton(g, "here-add:" + user.id(), bx, y + 6, Icon.USER_ADD, Theme.SUCCESS, trs("here.add"),
                    inList, mx, my, () -> {
                        sendFriendRequest(user.name());
                        if (badge != null) ModBadgeManager.markRequested(badge.uuid());
                    });
        }
    }

    private void drawInviteRow(Gfx g, WorldInviteDto invite, int x, int y, int w, boolean hovered, boolean inList, int mx, int my) {
        String key = invite.hostName() + "|" + invite.worldName() + "|" + invite.tunnel_ip();
        float t = hover.update("invite:" + key, hovered);
        int bg = Theme.mix(0xFF1B2140, 0xFF222A50, t);
        UiRender.card(g, x, y + 2, w, INVITE_H - 4, 4, bg, Theme.mix(0xFF2B3566, Theme.ACCENT, t * 0.6F));

        Identifier skin = SkinManager.getSkinAsyncPublic(invite.hostName()).get().texture();
        UiRender.head(g, skin, x + 6, y + 7, 18, bg);

        int joinW = Math.max(30, this.font.width(trs("invite.join")) + 10);
        int joinX = x + w - joinW - 5;
        int textW = joinX - (x + 30) - 4;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, invite.worldName(), textW), x + 30, y + 7, Theme.TEXT);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, trs("invite.from", invite.hostName()), textW), x + 30, y + 17, Theme.mix(Theme.ACCENT_HOVER, Theme.TEXT_MUTED, 0.4F));

        hits.add(x, y, w, INVITE_H, null, (cx, cy) -> openInviteMenu(invite, cx, cy));
        boolean joinHovered = inList && UiRender.inside(mx, my, joinX, y + 9, joinW, 14);
        float jt = hover.update("join:" + key, joinHovered);
        UiRender.roundRect(g, joinX, y + 9, joinW, 14, 3, Theme.mix(Theme.ACCENT, Theme.ACCENT_HOVER, jt));
        UiRender.textCentered(g, this.font, trs("invite.join"), joinX + joinW / 2, y + 12, Theme.TEXT_ON_ACCENT);
        hits.add(joinX, y + 9, joinW, 14, () -> {
            UiButton.playClick();
            joinInvite(invite);
        });
    }

    private void miniButton(Gfx g, String key, int x, int y, Icon icon, int color, String tooltip,
                            boolean inList, int mx, int my, Runnable action) {
        boolean hovered = inList && UiRender.inside(mx, my, x, y, 14, 14);
        float t = hover.update(key, hovered);
        UiRender.roundRect(g, x, y, 14, 14, 3, Theme.mix(Theme.withAlpha(color, 0x33), color, t));
        icon.drawCentered(g, x + 7, y + 7, 1, Theme.mix(Theme.shade(color, 0.3F), Theme.TEXT_ON_ACCENT, t));
        if (hovered) showTooltip(tooltip);
        hits.add(x, y, 14, 14, () -> {
            UiButton.playClick();
            action.run();
        });
    }

    /** "No friend named X" plus a button that sends X a friend request. */
    private void drawAddRow(Gfx g, String name, int x, int y, int w, boolean inList, int mx, int my) {
        // Name on its own line: the sidebar is too narrow for "No friend named <16 chars>".
        String text = trs("empty.no_friend_named");
        UiRender.text(g, this.font, text, x + (w - this.font.width(text)) / 2, y + 6, Theme.TEXT_MUTED);
        String shown = UiRender.ellipsize(this.font, name, w - 8);
        UiRender.text(g, this.font, shown, x + (w - this.font.width(shown)) / 2, y + 17, Theme.TEXT);

        int bx = x + 6;
        int by = y + 32;
        int bw = w - 12;
        int bh = 18;
        boolean hovered = inList && UiRender.inside(mx, my, bx, by, bw, bh);
        float t = hover.update("add-request", hovered && !addButton.loading);
        UiRender.card(g, bx, by, bw, bh, 3, Theme.mix(Theme.ACCENT_DIM, Theme.ACCENT, t), 0);
        if (addButton.loading) {
            UiRender.spinner(g, bx + bw / 2, by + bh / 2, Theme.TEXT_ON_ACCENT);
        } else {
            String label = UiRender.ellipsize(this.font, trs("add.request_button"), bw - 24);
            int contentW = Icon.USER_ADD.width + 5 + this.font.width(label);
            int cx = bx + (bw - contentW) / 2;
            Icon.USER_ADD.draw(g, cx, by + (bh - Icon.USER_ADD.height + 1) / 2, 1, Theme.TEXT_ON_ACCENT);
            UiRender.text(g, this.font, label, cx + Icon.USER_ADD.width + 5, by + 6, Theme.TEXT_ON_ACCENT);
        }
        hits.add(bx, by, bw, bh, () -> {
            if (addButton.loading) return;
            UiButton.playClick();
            sendFriendRequest(name);
        });
    }

    /** Name of a chat above its search results. */
    private void drawHitChatRow(Gfx g, Row row, int x, int y, int w) {
        int key = Integer.parseInt(row.key().substring("hit-chat:".length()));
        ChatGroup group = chat().group(key);
        if (group != null) {
            drawGroupAvatar(g, group, x + 4, y + 4, 10, Theme.SIDEBAR);
        } else {
            UserDto friend = friendById(key);
            String name = row.label();
            UiRender.head(g, SkinManager.getSkin(name, friend != null ? friend.minecraft_uuid() : null).get().texture(), x + 4, y + 4, 10, Theme.SIDEBAR);
        }
        String count = Integer.toString(row.count());
        int nameW = w - 20 - this.font.width(count) - 6;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, row.label(), nameW), x + 18, y + 5, Theme.TEXT_SECONDARY);
        UiRender.textRight(g, this.font, count, x + w - 4, y + 5, Theme.withAlpha(Theme.TEXT_MUTED, 0xB0));
    }

    /** One found message: who wrote it and when, and the text around the match. */
    private void drawHitRow(Gfx g, ChatMessage hit, int x, int y, int w, boolean hovered) {
        float t = hover.update("hit:" + hit.id(), hovered);
        int bg = Theme.mix(Theme.SIDEBAR, Theme.SURFACE_HOVER, t);
        if (t > 0.01F) UiRender.roundRect(g, x, y + 1, w, FRIEND_H - 2, 4, bg);
        String when = hitTime(hit.timestamp());
        int whenW = this.font.width(when);
        String who = hit.outgoing() ? trs("search.you") : hit.senderName() != null ? hit.senderName() : "?";
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, who, w - 12 - whenW - 6), x + 8, y + 4, Theme.TEXT);
        UiRender.textRight(g, this.font, when, x + w - 4, y + 4, Theme.TEXT_MUTED);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, snippet(hit.text(), globalQuery), w - 12), x + 8, y + 14, Theme.TEXT_SECONDARY);
        hits.add(x, y, w, FRIEND_H, (cx, cy) -> openSearchHit(hit), null);
    }

    /** "14:02" today, otherwise the date. */
    private static String hitTime(long millis) {
        LocalDate day = dateOf(millis);
        if (day.equals(LocalDate.now())) {
            return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMAT);
        }
        return day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT));
    }

    /** The text from a little before the first match on, so the match is visible in a narrow row. */
    private static String snippet(String text, String query) {
        String flat = text.replace('\n', ' ');
        int at = flat.toLowerCase(Locale.ROOT).indexOf(query.toLowerCase(Locale.ROOT));
        if (at <= 12 || flat.length() != flat.toLowerCase(Locale.ROOT).length()) return flat;
        return "…" + flat.substring(at - 10);
    }

    private void drawEmptyRow(Gfx g, String text, int x, int y, int w) {
        List<FormattedCharSequence> lines = this.font.split(Component.literal(text), w - 16);
        int ty = y + 8;
        for (FormattedCharSequence line : lines) {
            UiRender.text(g, this.font, line, x + (w - this.font.width(line)) / 2, ty, Theme.TEXT_MUTED);
            ty += 10;
        }
    }

    // --- Chat pane ---

    private void drawChatPane(Gfx g, int mx, int my) {
        hoverCallMember = -1;
        int px = wx + sideW + 1;
        int pw = ww - sideW - 2;
        UserDto friend = selectedFriend();
        ChatGroup group = friend == null ? selectedGroup() : null;
        // A group that was left (or removed elsewhere) closes its views.
        if (groupView == GroupView.MANAGE && group == null) closeGroupView();

        boolean hasFriend = (friend != null || group != null) && groupView == null;
        // The chat service changes after login; the image button comes and goes with it.
        if (composerHasImageButton != chat().supportsImages() || composerHasMic != chat().supportsVoice()) layoutWidgets();
        if (!hasFriend) cancelRecording();
        boolean recordingHere = recording != null;
        chatField.setVisible(hasFriend && !recordingHere);
        sendButton.visible = hasFriend;
        imageButton.visible = hasFriend && composerHasImageButton && editingMessage == null && !recordingHere;
        emojiButton.visible = hasFriend && !recordingHere;
        micButton.visible = hasFriend && composerHasMic && editingMessage == null && !recordingHere;
        if (!hasFriend && emojiPicker.isOpen()) emojiPicker.close();
        inviteButton.visible = hasFriend && friend != null;
        moreButton.visible = hasFriend;
        callButton.visible = hasFriend && chat().supportsCalls() && !Calls.inCall(selectedFriendId);
        callButton.bounds((inviteButton.visible ? inviteButton.x : moreButton.x) - 4 - 18, headerBottom + 9, 18, 18);
        searchButton.visible = hasFriend && chat().supportsSearch();
        searchButton.bounds((callButton.visible ? callButton.x : inviteButton.visible ? inviteButton.x : moreButton.x) - 4 - 18,
                headerBottom + 9, 18, 18);
        if (!hasFriend) closeChatSearch();
        chatSearchField.setVisible(hasFriend && chatSearchOpen);
        searchOlderButton.visible = searchNewerButton.visible = searchCloseButton.visible = hasFriend && chatSearchOpen;
        // Someone calls while no chat is open: show that chat, with the ring bar on top.
        // Only for chats the list knows (a friend or a group): any other key would select nothing, every frame.
        Calls.Ring incoming = Calls.latestRing();
        if (!hasFriend && groupView == null && incoming != null && incoming.key() != selectedFriendId
                && (chat().group(incoming.key()) != null || friends.stream().anyMatch(f -> f.id() == incoming.key()))) {
            selectChat(incoming.key(), incoming.title());
            return;
        }
        groupNameField.setVisible(groupView == GroupView.CREATE || (groupView == GroupView.MANAGE && isGroupOwner(group)));
        groupSaveButton.visible = ClientCompat.isVisible(groupNameField.box);
        groupCloseButton.visible = groupView != null;

        if (groupView != null) {
            drawGroupView(g, px, pw, group, mx, my);
            return;
        }
        if (!hasFriend) {
            drawNoChatState(g, px, pw, mx, my);
            return;
        }

        float appear = Anim.easeOutCubic(chatAppear.update(1.0F, 14.0F));
        float saved = UiRender.alpha;
        UiRender.alpha = saved * (0.35F + 0.65F * appear);

        // Header
        int ay = headerBottom + 7;
        if (group != null) {
            drawGroupHeader(g, group, px, ay);
        } else {
            drawFriendHeader(g, friend, px, ay);
        }
        drawButton(g, inviteButton, mx, my);
        drawButton(g, moreButton, mx, my);
        if (callButton.visible) drawButton(g, callButton, mx, my);
        if (searchButton.visible) {
            drawButton(g, searchButton, mx, my);
            if (chatSearchOpen) UiRender.roundBorder(g, searchButton.x, searchButton.y, searchButton.w, searchButton.h, 3, Theme.ACCENT);
        }
        UiRender.divider(g, px, px + pw, headerBottom + CHAT_HEADER_H, Theme.DIVIDER);
        int key = selectedFriendId;
        String title = group != null ? group.name() : friend.name();

        drawChatBody(g, px, pw, key, title, mx, my);
        UiRender.alpha = saved;
    }

    private void drawFriendHeader(Gfx g, UserDto friend, int px, int ay) {
        boolean online = isOnline(friend.name());
        Identifier skin = SkinManager.getSkin(friend.name(), friend.minecraft_uuid()).get().texture();
        UiRender.head(g, skin, px + 10, ay, 22, Theme.WINDOW);
        UiRender.statusDot(g, px + 30, ay + 20, 6, statusColor(friend.name()), Theme.WINDOW);
        Component name = Component.literal(friend.name()).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, name, px + 40, ay + 2, Theme.TEXT);
        String statusText;
        int statusColor;
        if (online) {
            statusText = onlineText(friend.name());
            statusColor = statusColor(friend.name());
        } else {
            String seen = lastSeenText(friend.name());
            statusText = seen != null ? trs("status.offline_last_seen", seen) : trs("status.offline");
            statusColor = Theme.TEXT_MUTED;
        }
        int statusMaxW = Math.max(10, headerButtonsLeft() - (px + 40) - 6);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, statusText, statusMaxW), px + 40, ay + 13, statusColor);
        hits.add(px + 6, ay - 3, 40 + this.font.width(name), 28, (cx, cy) -> CraftShotScreen.openProfile(friend.name()),
                (cx, cy) -> openFriendMenu(friend, cx, cy));
    }

    /** Group avatar, name and members; a click opens the member view. */
    private void drawGroupHeader(Gfx g, ChatGroup group, int px, int ay) {
        drawGroupAvatar(g, group, px + 10, ay, 22, Theme.WINDOW);
        int maxW = Math.max(10, headerButtonsLeft() - (px + 40) - 6);
        // Bold text is a bit wider than the plain text ellipsize() measures.
        String shown = UiRender.ellipsize(this.font, group.name(), maxW - group.name().length());
        Component name = Component.literal(shown).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, name, px + 40, ay + 2, Theme.TEXT);
        int count = group.members().size() + 1;
        String sub = trs(count == 1 ? "group.member_count.one" : "group.member_count", count) + " · " + memberSummary(group);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, sub, maxW), px + 40, ay + 13, Theme.TEXT_MUTED);
        hits.add(px + 6, ay - 3, Math.min(maxW, 40 + this.font.width(name)), 28,
                (cx, cy) -> openGroupManage(group), (cx, cy) -> openGroupMenu(group, cx, cy));
    }

    /** Messages and composer of the open conversation {@code key}. */
    private void drawChatBody(Gfx g, int px, int pw, int key, String title, int mx, int my) {
        // Placeholder banner while there is no chat backend
        int messagesTop = headerBottom + CHAT_HEADER_H + 1;
        if (!chat().isConnected()) {
            int by = messagesTop + 6;
            // Wrapped instead of ellipsized so the whole notice stays readable on narrow windows.
            List<FormattedCharSequence> bannerLines = this.font.split(tr("chat.preview_banner"), pw - 46);
            int bannerH = 6 + bannerLines.size() * 10;
            UiRender.card(g, px + 10, by, pw - 20, bannerH, 3, 0xFF161B2E, 0xFF252D4D);
            Icon.INFO.draw(g, px + 17, by + 6, 1, Theme.ACCENT_HOVER);
            int lineY = by + 4;
            for (FormattedCharSequence line : bannerLines) {
                UiRender.text(g, this.font, line, px + 26, lineY, Theme.TEXT_SECONDARY);
                lineY += 10;
            }
            messagesTop = by + bannerH + 2;
        }

        if (chatSearchOpen) {
            drawSearchBar(g, px + 8, messagesTop + 4, pw - 16, mx, my);
            messagesTop += SEARCH_BAR_H + 4;
        }
        if (drawCallBar(g, px + 8, messagesTop + 4, pw - 16, key, mx, my)) messagesTop += CALL_H + 4;

        // Messages
        int composerY = chatField.y;
        List<ChatAttachment> attachments = pending();
        boolean showStrip = !attachments.isEmpty() || preparingImages > 0;
        List<ChatMessage> history = chat().history(key);
        validateMessageState(history);
        boolean showBar = editingMessage != null;
        int messagesBottom = composerY - 6 - (showStrip ? ATTACH_STRIP_H : 0) - (showBar ? MESSAGE_BAR_H : 0);
        // Capture the old position before new bounds or taller content change maxScroll().
        boolean wasAtBottom = chatScroll.isAtBottom();
        chatScroll.setBounds(px + 4, messagesTop, pw - 8, messagesBottom - messagesTop);
        List<ChatItem> items = layoutMessages(history, chatScroll.w - 16);
        int contentH = items.isEmpty() ? 0 : items.get(items.size() - 1).y() + items.get(items.size() - 1).h() + 10;
        chatScroll.setContentHeight(contentH);
        // Older messages came in above: stay on the message that was the oldest one so far.
        ChatItem oldest = null;
        for (ChatItem item : items) {
            if (item.day() == null) {
                oldest = item;
                break;
            }
        }
        if (oldest != null && anchorId != null && lastMessageCount >= 0 && !oldest.message().id().equals(anchorId)) {
            for (ChatItem item : items) {
                if (item.day() == null && item.message().id().equals(anchorId)) {
                    chatScroll.shift(item.y() - anchorY);
                    wasAtBottom = false;
                    break;
                }
            }
        }
        anchorId = oldest == null ? null : oldest.message().id();
        anchorY = oldest == null ? 0 : oldest.y();
        if (history.size() != lastMessageCount) {
            if (scrollChatToBottom || wasAtBottom || lastMessageCount < 0) {
                chatScroll.scrollToBottom(lastMessageCount < 0);
            }
            lastMessageCount = history.size();
            // Only consume the request once the new message is actually in the list.
            scrollChatToBottom = false;
        } else if (wasAtBottom && contentH != lastContentH) {
            // A loaded image changed the height of its message: stay glued to the newest message.
            chatScroll.scrollToBottom(true);
        }
        lastContentH = contentH;
        if (jumpTo != null) {
            for (ChatItem item : items) {
                if (item.day() == null && item.message().id().equals(jumpTo)) {
                    chatScroll.center(6 + item.y(), item.h());
                    jumpTo = null;
                    scrollChatToBottom = false;
                    break;
                }
            }
        }
        chatScroll.update();
        // Scrolled up to the oldest loaded message: the page before it comes in.
        if (!history.isEmpty() && jumpTo == null && chatScroll.offset() < 30 && chat().hasOlder(key)) chat().loadOlder(key);

        textBoxes.clear();
        if (history.isEmpty()) {
            int cy = chatScroll.y + chatScroll.h / 2;
            Icon.CHAT.drawCentered(g, px + pw / 2, cy - 18, 2, Theme.withAlpha(Theme.TEXT_MUTED, 0x90));
            drawCenteredBold(g, trs("chat.empty.title"), px + pw / 2, cy - 2, Theme.TEXT_SECONDARY);
            UiRender.textCentered(g, this.font, trs("chat.empty.subtitle", title), px + pw / 2, cy + 10, Theme.TEXT_MUTED);
        } else {
            chatScroll.begin(g);
            hits.clip(chatScroll.x, chatScroll.y, chatScroll.w, chatScroll.h);
            int left = chatScroll.x + 6;
            int right = chatScroll.x + chatScroll.w - 8;
            int baseY = chatScroll.y + 6 - chatScroll.offset();
            boolean inChat = chatScroll.contains(mx, my);
            for (ChatItem item : items) {
                int iy = baseY + item.y();
                if (iy + item.h() < chatScroll.y || iy > chatScroll.y + chatScroll.h) continue;
                if (item.day() != null) drawDaySeparator(g, item.day(), left, right, iy);
                else if (item.message().isCall()) drawCallLine(g, item.message(), left, right, iy);
                else drawBubble(g, item, left, right, iy, inChat, mx, my);
            }
            hits.clearClip();
            chatScroll.end(g, mx, my);
        }

        // Composer
        if (showStrip) drawAttachmentStrip(g, attachments, px + 10, messagesBottom + 3, mx, my);
        if (showBar) {
            int barY = messagesBottom + (showStrip ? ATTACH_STRIP_H : 0) + 1;
            drawEditBar(g, px + 10, barY, pw - 20, mx, my);
        }
        sendButton.loading = uploading || savingEdit;
        if (recording != null) {
            int barX = px + 10;
            drawRecordingBar(g, barX, composerY, sendButton.x - 4 - barX, COMPOSER_H, mx, my);
        } else {
            chatField.draw(g, mx, my);
        }
        if (imageButton.visible) drawButton(g, imageButton, mx, my);
        if (micButton.visible) drawButton(g, micButton, mx, my);
        if (emojiButton.visible) drawButton(g, emojiButton, mx, my);
        drawButton(g, sendButton, mx, my);
    }

    // --- Group views ---

    private enum GroupRowKind {SECTION, YOU, MEMBER, PICK, ADD, LEAVE, EMPTY}

    private record GroupRow(GroupRowKind kind, String label, UserDto friend, ChatGroup.Member member) {
        int height() {
            return kind == GroupRowKind.SECTION ? 16 : kind == GroupRowKind.EMPTY ? 24 : GROUP_ROW_H;
        }
    }

    private List<GroupRow> groupRows(ChatGroup group) {
        List<GroupRow> rows = new ArrayList<>();
        List<UserDto> sorted = friendsByName();
        if (groupView == GroupView.CREATE) {
            rows.add(new GroupRow(GroupRowKind.SECTION, trs("group.pick_section", groupPicks.size(), chat().maxGroupMembers()), null, null));
            if (sorted.isEmpty()) rows.add(new GroupRow(GroupRowKind.EMPTY, trs("group.no_friends"), null, null));
            for (UserDto friend : sorted) rows.add(new GroupRow(GroupRowKind.PICK, null, friend, null));
            return rows;
        }
        boolean owner = isGroupOwner(group);
        rows.add(new GroupRow(GroupRowKind.SECTION, trs("group.members_section", group.members().size() + 1), null, null));
        rows.add(new GroupRow(GroupRowKind.YOU, null, null, null));
        for (ChatGroup.Member member : group.members()) rows.add(new GroupRow(GroupRowKind.MEMBER, null, null, member));
        if (owner) {
            List<UserDto> addable = sorted.stream().filter(friend -> !group.hasMember(friend.id())).toList();
            if (!addable.isEmpty()) {
                rows.add(new GroupRow(GroupRowKind.SECTION, trs("group.add_section"), null, null));
                for (UserDto friend : addable) rows.add(new GroupRow(GroupRowKind.ADD, null, friend, null));
            }
        }
        rows.add(new GroupRow(GroupRowKind.SECTION, "", null, null));
        rows.add(new GroupRow(GroupRowKind.LEAVE, null, null, null));
        return rows;
    }

    /** The "new group" or "group members" view that replaces the chat while it is open. */
    private void drawGroupView(Gfx g, int px, int pw, ChatGroup group, int mx, int my) {
        float appear = Anim.easeOutCubic(chatAppear.update(1.0F, 14.0F));
        float saved = UiRender.alpha;
        UiRender.alpha = saved * (0.35F + 0.65F * appear);

        // Header
        int ay = headerBottom + 7;
        int textW = Math.max(10, groupCloseButton.x - (px + 40) - 6);
        String title;
        String subtitle;
        if (groupView == GroupView.CREATE) {
            UiRender.roundRect(g, px + 10, ay, 22, 22, 4, Theme.ACCENT_DIM);
            Icon.GROUP.drawCentered(g, px + 21, ay + 11, 1, Theme.ACCENT_HOVER);
            title = trs("group.new_title");
            subtitle = trs("group.new_subtitle");
        } else {
            drawGroupAvatar(g, group, px + 10, ay, 22, Theme.WINDOW);
            title = group.name();
            subtitle = trs(group.world() ? "group.world_subtitle" : isGroupOwner(group) ? "group.owner_subtitle" : "group.member_subtitle");
        }
        String shown = UiRender.ellipsize(this.font, title, textW - title.length());
        UiRender.text(g, this.font, Component.literal(shown).withStyle(s -> s.withBold(true)), px + 40, ay + 2, Theme.TEXT);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, subtitle, textW), px + 40, ay + 13, Theme.TEXT_MUTED);
        drawButton(g, groupCloseButton, mx, my);
        UiRender.divider(g, px, px + pw, headerBottom + CHAT_HEADER_H, Theme.DIVIDER);

        // Name
        int listTop = headerBottom + CHAT_HEADER_H + 6;
        if (ClientCompat.isVisible(groupNameField.box)) {
            groupSaveButton.setLabel(tr(groupView == GroupView.CREATE ? "group.create" : "group.save"));
            groupSaveButton.loading = groupBusy;
            groupNameField.draw(g, mx, my);
            drawButton(g, groupSaveButton, mx, my);
            listTop = groupNameField.y + groupNameField.h + 6;
        }

        // Friends to pick, or members
        List<GroupRow> rows = groupRows(group);
        int contentH = 4;
        for (GroupRow row : rows) contentH += row.height();
        groupScroll.setBounds(px + 4, listTop, pw - 8, wy + wh - 6 - listTop);
        groupScroll.setContentHeight(contentH);
        groupScroll.update();
        groupScroll.begin(g);
        hits.clip(groupScroll.x, groupScroll.y, groupScroll.w, groupScroll.h);
        boolean inList = groupScroll.contains(mx, my);
        int rx = groupScroll.x + 6;
        int rw = groupScroll.w - 14;
        int ry = groupScroll.y + 2 - groupScroll.offset();
        for (GroupRow row : rows) {
            int h = row.height();
            if (ry + h >= groupScroll.y && ry <= groupScroll.y + groupScroll.h) {
                drawGroupViewRow(g, row, group, rx, ry, rw, inList, mx, my);
            }
            ry += h;
        }
        hits.clearClip();
        groupScroll.end(g, mx, my);
        UiRender.alpha = saved;
    }

    private void drawGroupViewRow(Gfx g, GroupRow row, ChatGroup group, int x, int y, int w, boolean inList, int mx, int my) {
        if (row.kind() == GroupRowKind.SECTION) {
            if (!row.label().isEmpty()) {
                UiRender.text(g, this.font, row.label().toUpperCase(Locale.ROOT), x + 2, y + 6, Theme.TEXT_MUTED);
            }
            return;
        }
        if (row.kind() == GroupRowKind.EMPTY) {
            UiRender.textCentered(g, this.font, row.label(), x + w / 2, y + 8, Theme.TEXT_MUTED);
            return;
        }
        boolean hovered = inList && UiRender.inside(mx, my, x, y, w, GROUP_ROW_H);
        String hoverKey = "gv:" + row.kind() + ":" + (row.friend() != null ? row.friend().id() : row.member() != null ? row.member().id() : 0);
        float t = hover.update(hoverKey, hovered);

        if (row.kind() == GroupRowKind.LEAVE) {
            int color = Theme.mix(Theme.DANGER, Theme.DANGER_HOVER, t);
            if (t > 0.01F) UiRender.roundRect(g, x, y + 1, w, GROUP_ROW_H - 2, 4, Theme.withAlpha(Theme.DANGER, (int) (0x30 * t)));
            Icon.CLOSE.draw(g, x + 10, y + 8, 1, color);
            UiRender.text(g, this.font, trs("group.leave"), x + 24, y + 7, color);
            hits.add(x, y, w, GROUP_ROW_H, () -> confirmLeave(group));
            return;
        }

        int bg = Theme.mix(Theme.WINDOW, Theme.SURFACE_HOVER, t);
        if (t > 0.01F) UiRender.roundRect(g, x, y + 1, w, GROUP_ROW_H - 2, 4, bg);
        String name;
        String uuid;
        int userId;
        switch (row.kind()) {
            case YOU -> {
                name = this.minecraft.getUser().getName();
                uuid = this.minecraft.getUser().getProfileId() == null ? null : this.minecraft.getUser().getProfileId().toString();
                userId = chat().myUserId();
            }
            case MEMBER -> {
                name = row.member().name();
                uuid = row.member().uuid();
                userId = row.member().id();
            }
            default -> {
                name = row.friend().name();
                uuid = row.friend().minecraft_uuid();
                userId = row.friend().id();
            }
        }
        UiRender.head(g, SkinManager.getSkin(name, uuid).get().texture(), x + 4, y + 3, 16, bg);
        if (row.kind() == GroupRowKind.MEMBER) {
            String member = name;
            hits.add(x, y, w, GROUP_ROW_H, null, (cx, cy) -> openPlayerMenu(member, cx, cy));
        }
        String label = row.kind() == GroupRowKind.YOU ? trs("group.you_named", name) : name;
        int right = x + w - 4;
        boolean picked = row.kind() == GroupRowKind.PICK && groupPicks.contains(userId);

        // Right side: checkbox, add or remove button, owner tag
        if (row.kind() == GroupRowKind.PICK) {
            int cb = right - 12;
            UiRender.roundRect(g, cb, y + 5, 12, 12, 3, picked ? Theme.ACCENT : Theme.INPUT);
            UiRender.roundBorder(g, cb, y + 5, 12, 12, 3, picked ? Theme.ACCENT_HOVER : Theme.mix(Theme.BORDER, Theme.BORDER_STRONG, t));
            if (picked) Icon.CHECK.drawCentered(g, cb + 6, y + 11, 1, Theme.TEXT_ON_ACCENT);
            right = cb - 4;
            int id = userId;
            hits.add(x, y, w, GROUP_ROW_H, () -> {
                UiButton.playClick();
                if (!groupPicks.remove(id)) {
                    if (groupPicks.size() >= chat().maxGroupMembers()) {
                        showNotice(tr("notice.group_full", chat().maxGroupMembers()), Icon.GROUP, Theme.WARNING);
                        return;
                    }
                    groupPicks.add(id);
                }
            });
        } else if (row.kind() == GroupRowKind.ADD) {
            UserDto friend = row.friend();
            miniButton(g, "gv-add:" + userId, right - 14, y + 4, Icon.PLUS, Theme.SUCCESS, trs("group.add_member"),
                    inList, mx, my, () -> addGroupMember(group, friend));
            right -= 18;
        } else if (row.kind() == GroupRowKind.MEMBER && isGroupOwner(group)) {
            ChatGroup.Member member = row.member();
            miniButton(g, "gv-remove:" + userId, right - 14, y + 4, Icon.USER_REMOVE, Theme.DANGER, trs("group.remove_member"),
                    inList, mx, my, () -> confirmRemoveMember(group, member));
            right -= 18;
        }
        if (row.kind() == GroupRowKind.YOU || row.kind() == GroupRowKind.MEMBER) {
            if (group.isOwner(userId)) {
                String tag = trs("group.owner_tag");
                int tw = this.font.width(tag) + 8;
                UiRender.pill(g, this.font, tag, right - tw, y + 6, Theme.withAlpha(Theme.ACCENT, 0x40), Theme.ACCENT_HOVER);
                right -= tw + 4;
            }
            // A friend in the group: a click opens the direct chat.
            UserDto friend = row.kind() == GroupRowKind.MEMBER ? friendById(userId) : null;
            if (friend != null) hits.add(x, y, right - x, GROUP_ROW_H, () -> selectFriend(friend));
        }
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, label, right - (x + 26) - 2), x + 26, y + 7,
                picked || row.kind() != GroupRowKind.PICK ? Theme.TEXT : Theme.TEXT_SECONDARY);
    }

    /** "Editing message · Esc to cancel" above the composer while an own message is edited. */
    private void drawEditBar(Gfx g, int x, int y, int w, int mx, int my) {
        UiRender.card(g, x, y, w, MESSAGE_BAR_H - 2, 3, Theme.SURFACE, Theme.ACCENT_DIM);
        int bx = barButton(g, "bar:close", null, Icon.CLOSE, Theme.TEXT_SECONDARY, x + w - 2, y + 2, mx, my,
                trs("chat.cancel_edit"), this::stopEditing);
        Icon.PENCIL.draw(g, x + 6, y + 4, 1, Theme.ACCENT_HOVER);
        String label = UiRender.ellipsize(this.font, trs("chat.editing"), bx - x - 22);
        UiRender.text(g, this.font, label, x + 17, y + 4, Theme.TEXT_SECONDARY);
    }

    /** Small button of the message bar, right-aligned at {@code right}; returns its left edge. */
    private int barButton(Gfx g, String key, String label, Icon icon, int color, int right, int y,
                          int mx, int my, String tooltip, Runnable action) {
        int w = label == null ? 12 : 4 + icon.width + 3 + this.font.width(label) + 4;
        int x = right - w;
        boolean hovered = UiRender.inside(mx, my, x, y, w, 12);
        float t = hover.update(key, hovered);
        UiRender.roundRect(g, x, y, w, 12, 2, Theme.mix(Theme.SURFACE, Theme.SURFACE_ACTIVE, t));
        if (label == null) {
            icon.drawCentered(g, x + 6, y + 6, 1, Theme.mix(color, Theme.TEXT, t));
        } else {
            icon.draw(g, x + 4, y + (12 - icon.height) / 2, 1, color);
            UiRender.text(g, this.font, label, x + 4 + icon.width + 3, y + 2, color);
        }
        if (hovered && tooltip != null) showTooltip(tooltip);
        hits.add(x, y, w, 12, () -> {
            UiButton.playClick();
            action.run();
        });
        return x;
    }

    private int guiScale() {
        return Math.max(1, (int) Math.ceil(this.minecraft.getWindow().getGuiScale()));
    }

    /** Pending images above the input: small tiles with a remove button, spinners while preparing. */
    private void drawAttachmentStrip(Gfx g, List<ChatAttachment> attachments, int x, int y, int mx, int my) {
        int size = ATTACH_TILE;
        int tx = x;
        for (ChatAttachment attachment : List.copyOf(attachments)) {
            ChatImages.Handle handle = ChatImages.local(attachment.id(), attachment.data(), size * guiScale());
            boolean hovered = UiRender.inside(mx, my, tx, y, size, size);
            drawImageTile(g, handle, tx, y, size, size, Theme.WINDOW, false);
            UiRender.roundBorder(g, tx, y, size, size, 3, hovered ? Theme.BORDER_STRONG : Theme.BORDER);
            if (uploading) {
                UiRender.roundRect(g, tx, y, size, size, 3, 0x99000000);
                UiRender.spinner(g, tx + size / 2, y + size / 2, Theme.TEXT);
            } else {
                int rx = tx + size - 11;
                int ry = y + 1;
                boolean removeHovered = UiRender.inside(mx, my, rx, ry, 10, 10);
                UiRender.roundRect(g, rx, ry, 10, 10, 2, removeHovered ? Theme.DANGER : 0xCC0B0D11);
                Icon.CLOSE.drawCentered(g, rx + 5, ry + 5, 1, Theme.TEXT);
                if (removeHovered) showTooltip(trs("chat.attach.remove"));
                hits.add(rx, ry, 10, 10, () -> {
                    UiButton.playClick();
                    removePendingImage(attachment);
                });
            }
            tx += size + 4;
        }
        for (int i = 0; i < preparingImages; i++) {
            UiRender.card(g, tx, y, size, size, 3, Theme.SURFACE, Theme.BORDER);
            UiRender.spinner(g, tx + size / 2, y + size / 2, Theme.TEXT_SECONDARY);
            tx += size + 4;
        }
        int count = attachments.size();
        if (count > 0) {
            String info = trs(count == 1 ? "chat.attach.count.one" : "chat.attach.count", count);
            UiRender.text(g, this.font, info, tx + 4, y + size / 2 - 4, Theme.TEXT_MUTED);
        }
    }

    /** Image cropped into the box with rounded corners; placeholder while loading or when it failed. */
    private void drawImageTile(Gfx g, ChatImages.Handle handle, int x, int y, int w, int h, int bg, boolean hovered) {
        if (handle.ready()) {
            UiRender.imageCover(g, handle.texture(), handle.width(), handle.height(), x, y, w, h);
            if (hovered) UiRender.fill(g, x, y, x + w, y + h, 0x22FFFFFF);
            UiRender.roundCorners(g, x, y, w, h, 3, bg);
            return;
        }
        UiRender.roundRect(g, x, y, w, h, 3, Theme.SURFACE);
        if (handle.status() == ChatImages.Status.FAILED) {
            Icon.IMAGE.drawCentered(g, x + w / 2, y + h / 2, w >= 40 ? 2 : 1, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
        }
    }

    private void drawNoChatState(Gfx g, int px, int pw, int mx, int my) {
        int cx = px + pw / 2;
        int cy = headerBottom + (wy + wh - headerBottom) / 2 - 8;
        if (pendingShare != null || pendingShareText != null) {
            boolean link = pendingShareText != null;
            UiRender.roundRect(g, cx - 20, cy - 44, 40, 40, 8, Theme.ACCENT_DIM);
            (link ? Icon.SEND : Icon.IMAGE).drawCentered(g, cx, cy - 24, 3, Theme.ACCENT_HOVER);
            drawCenteredBold(g, trs(link ? "share.title_post" : "share.title"), cx, cy + 6, Theme.TEXT);
            UiRender.textCentered(g, this.font, trs("share.subtitle"), cx, cy + 19, Theme.TEXT_SECONDARY);
            int cancelW = this.font.width(trs("share.cancel")) + 4 + Icon.CLOSE.width + 3 + 4;
            barButton(g, "share:cancel", trs("share.cancel"), Icon.CLOSE, Theme.TEXT_SECONDARY, cx + cancelW / 2, cy + 33,
                    mx, my, null, () -> {
                        pendingShare = null;
                        pendingShareText = null;
                    });
            return;
        }
        UiRender.roundRect(g, cx - 20, cy - 44, 40, 40, 8, Theme.ACCENT_DIM);
        Icon.CHAT.drawCentered(g, cx, cy - 24, 3, Theme.ACCENT_HOVER);
        drawCenteredBold(g, trs("nochat.title"), cx, cy + 6, Theme.TEXT);
        UiRender.textCentered(g, this.font, trs("nochat.subtitle"), cx, cy + 19, Theme.TEXT_SECONDARY);
        UiRender.textCentered(g, this.font, trs("nochat.hint"), cx, cy + 31, Theme.TEXT_MUTED);
    }

    private void drawCenteredBold(Gfx g, String text, int cx, int y, int color) {
        Component bold = Component.literal(text).withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, bold, cx - this.font.width(bold) / 2, y, color);
    }

    /**
     * One row of the chat. Bubbles with images show them on top ({@code images} box), text below
     * starting at {@code textTop}; image-only messages have no bubble background.
     */
    private record ChatItem(int y, int h, String day, ChatMessage message, List<FormattedCharSequence> lines,
                            int bubbleW, int bubbleH, int textTop, ImageBox images, boolean showMeta,
                            LinkPreviews.Preview preview, int cardTop, int cardW, int cardH,
                            int[] lineStarts, int[] lineEnds, List<LinkPreviews.Link> links, boolean showSender) {
    }

    /** Wrapped title and description of a link preview card. */
    private record CardText(List<FormattedCharSequence> title, List<FormattedCharSequence> description) {
    }

    /** Size of the image block of a message: one fitted preview or a grid of square tiles. */
    private record ImageBox(int w, int h, int columns, int tile) {
    }

    private int thumbSide() {
        return Math.max(THUMB_MAX_W, THUMB_MAX_H) * guiScale();
    }

    private ImageBox imageBox(List<String> urls, int maxW) {
        if (urls.isEmpty()) return null;
        if (urls.size() == 1) {
            // Only peek here: images are requested when they are actually drawn on screen.
            ChatImages.Handle handle = ChatImages.peek(urls.get(0), thumbSide());
            int boxW = Math.min(maxW, THUMB_MAX_W);
            if (handle == null || !handle.ready()) return new ImageBox(boxW, Math.min(THUMB_MAX_H, boxW * 3 / 4), 1, 0);
            float fit = Math.min(boxW / (float) handle.sourceWidth(), THUMB_MAX_H / (float) handle.sourceHeight());
            // Tiny images (emotes, icons) at most at twice their pixel size instead of blown up.
            fit = Math.min(fit, 2.0F / guiScale());
            return new ImageBox(Math.max(16, Math.round(handle.sourceWidth() * fit)),
                    Math.max(16, Math.round(handle.sourceHeight() * fit)), 1, 0);
        }
        int columns = Math.min(3, urls.size());
        int rows = (urls.size() + columns - 1) / columns;
        int tile = Math.min(TILE, (maxW - (columns - 1) * 2) / columns);
        return new ImageBox(columns * tile + (columns - 1) * 2, rows * tile + (rows - 1) * 2, columns, tile);
    }

    private static LocalDate dateOf(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private List<ChatItem> layoutMessages(List<ChatMessage> history, int width) {
        List<ChatItem> items = new ArrayList<>();
        int maxBubble = Math.max(60, width * 72 / 100);
        int y = 0;
        LocalDate previousDay = null;
        ChatMessage previous = null;
        LocalDate today = LocalDate.now();
        for (int i = 0; i < history.size(); i++) {
            ChatMessage message = history.get(i);
            ChatMessage next = i + 1 < history.size() ? history.get(i + 1) : null;
            LocalDate day = dateOf(message.timestamp());
            if (!day.equals(previousDay)) {
                if (previous != null) y += 6;
                String label = day.equals(today) ? trs("chat.today")
                        : day.equals(today.minusDays(1)) ? trs("chat.yesterday")
                        : day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
                items.add(new ChatItem(y, 14, label, null, null, 0, 0, 0, null, false, null, 0, 0, 0, null, null, null, false));
                y += 18;
                previous = null;
                previousDay = day;
            }
            if (message.isCall()) {
                // The call log is a line in the middle of the chat, not a bubble.
                if (previous != null) y += 6;
                items.add(new ChatItem(y, CALL_LINE_H, null, message, List.of(), 0, 0, 0, null, false, null, 0, 0, 0,
                        null, null, null, false));
                y += CALL_LINE_H;
                previous = message;
                continue;
            }
            boolean grouped = previous != null && message.sameSender(previous)
                    && message.timestamp() - previous.timestamp() < GROUP_WINDOW_MS;
            if (previous != null) y += grouped ? 2 : 6;

            boolean hasText = !message.text().isBlank() || message.deleted();
            List<LinkPreviews.Link> links = message.deleted() ? List.of() : LinkPreviews.find(message.text());
            List<FormattedCharSequence> lines = new ArrayList<>();
            int[] lineStarts = null, lineEnds = null;
            if (message.deleted()) {
                lines.addAll(this.font.split(Component.literal(trs("chat.deleted")).withStyle(st -> st.withItalic(true)), maxBubble - 12));
            } else if (hasText) {
                // Own wrapping, so every line knows which part of the text it shows (needed for selecting).
                List<int[]> spans = wrap(message.text(), maxBubble - 12);
                lineStarts = new int[spans.size()];
                lineEnds = new int[spans.size()];
                for (int l = 0; l < spans.size(); l++) {
                    lineStarts[l] = spans.get(l)[0];
                    lineEnds[l] = spans.get(l)[1];
                    lines.add(lineText(message.text(), lineStarts[l], lineEnds[l], links, message.outgoing()));
                }
            }
            int textW = 0;
            for (FormattedCharSequence line : lines) textW = Math.max(textW, this.font.width(line));
            ImageBox images = imageBox(message.images(), maxBubble - 6);
            int bubbleW;
            int bubbleH;
            int textTop = 0;
            if (message.hasVoice()) {
                bubbleW = Math.max(hasText ? textW + 12 : 0, Math.min(maxBubble, VOICE_W));
                textTop = VOICE_H - 4;
                bubbleH = hasText ? textTop + lines.size() * 10 + 6 : VOICE_H;
            } else if (images == null) {
                bubbleW = textW + 12;
                bubbleH = lines.size() * 10 + 6;
            } else if (!hasText) {
                bubbleW = images.w();
                bubbleH = images.h();
            } else {
                textTop = images.h() + 2;
                bubbleW = Math.max(textW + 12, images.w() + 6);
                bubbleH = textTop + lines.size() * 10 + 6;
            }
            boolean lastOfGroup = next == null || !next.sameSender(message)
                    || next.timestamp() - message.timestamp() >= GROUP_WINDOW_MS
                    || !dateOf(next.timestamp()).equals(day);
            // The first link gets a preview card under the text, once CraftShot has loaded it.
            LinkPreviews.Preview preview = links.isEmpty() ? null : LinkPreviews.peek(links.get(0).url());
            int cardTop = 0, cardW = 0, cardH = 0;
            if (preview != null) {
                cardW = Math.min(maxBubble - 6, CARD_MAX_W);
                cardH = cardHeight(preview, cardW);
                cardTop = bubbleH - 3;
                bubbleW = Math.max(bubbleW, cardW + 6);
                bubbleH = cardTop + cardH + 3;
            }
            // "(edited)" sits in the meta line, so edited messages always get one.
            boolean showMeta = lastOfGroup || message.edited();
            // In group chats the first bubble of someone else's run says who wrote it.
            boolean showSender = !grouped && !message.outgoing() && message.inGroup() && message.senderName() != null;
            int h = bubbleH + reactionRowH(message) + (showMeta ? 11 : 0) + (showSender ? SENDER_H : 0);
            items.add(new ChatItem(y, h, null, message, lines, bubbleW, bubbleH, textTop, images, showMeta,
                    preview, cardTop, cardW, cardH, lineStarts, lineEnds, links, showSender));
            y += h;
            previous = message;
        }
        return items;
    }

    /** Small head and name of the sender above a bubble in a group chat. */
    private void drawSenderLine(Gfx g, ChatMessage message, int left, int y) {
        String name = message.senderName();
        UiRender.head(g, SkinManager.getSkin(name, message.senderUuid()).get().texture(), left + 1, y, 8, Theme.WINDOW);
        UiRender.text(g, this.font, name, left + 12, y, senderColor(name));
        hits.add(left, y - 1, 12 + this.font.width(name), 10, (cx, cy) -> CraftShotScreen.openProfile(name), (cx, cy) -> openPlayerMenu(name, cx, cy));
    }

    /** A steady color per name, so the members of a group are easy to tell apart. */
    private static int senderColor(String name) {
        int[] palette = {0xFF8AB4FF, 0xFF7CE0A0, 0xFFFFC46B, 0xFFFF8FA3, 0xFFC79BFF, 0xFF6FD6E8, 0xFFFFA26B};
        return palette[Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), palette.length)];
    }

    private void drawDaySeparator(Gfx g, String label, int left, int right, int y) {
        int cx = (left + right) / 2;
        int w = this.font.width(label) + 12;
        UiRender.divider(g, left + 4, cx - w / 2 - 6, y + 7, Theme.DIVIDER);
        UiRender.divider(g, cx + w / 2 + 6, right - 4, y + 7, Theme.DIVIDER);
        UiRender.roundRect(g, cx - w / 2, y + 1, w, 12, 3, Theme.SURFACE);
        UiRender.textCentered(g, this.font, label, cx, y + 3, Theme.TEXT_MUTED);
    }

    /** A call log entry: phone icon, "Call ended · 3:12" and the time, in a pill in the middle of the chat. */
    private void drawCallLine(Gfx g, ChatMessage message, int left, int right, int y) {
        ChatMessage.CallEvent event = message.call().event();
        boolean bad = event == ChatMessage.CallEvent.MISSED || event == ChatMessage.CallEvent.DECLINED;
        int color = bad ? Theme.DANGER_HOVER : Theme.TEXT_SECONDARY;
        String time = Instant.ofEpochMilli(message.timestamp()).atZone(ZoneId.systemDefault()).format(TIME_FORMAT);
        int iconW = Icon.PHONE.width + 4;
        int timeW = this.font.width(time) + 6;
        String text = UiRender.ellipsize(this.font, message.callText(), Math.max(20, right - left - 24 - iconW - timeW));
        int w = 12 + iconW + this.font.width(text) + timeW;
        int x = (left + right - w) / 2;
        boolean found = isSearchHit(message);
        UiRender.roundRect(g, x, y, w, CALL_LINE_H, 4, found ? Theme.withAlpha(Theme.WARNING, 0x50) : Theme.SURFACE);
        if (found && message.id().equals(currentSearchHit())) UiRender.roundBorder(g, x - 1, y - 1, w + 2, CALL_LINE_H + 2, 5, Theme.WARNING);
        Icon.PHONE.draw(g, x + 6, y + (CALL_LINE_H - Icon.PHONE.height) / 2, 1, color);
        UiRender.text(g, this.font, text, x + 6 + iconW, y + 3, color);
        UiRender.text(g, this.font, time, x + w - timeW, y + 3, Theme.TEXT_MUTED);
    }

    private void drawBubble(Gfx g, ChatItem item, int left, int right, int top, boolean inChat, int mx, int my) {
        ChatMessage message = item.message();
        if (item.showSender()) drawSenderLine(g, message, left, top);
        int y = item.showSender() ? top + SENDER_H : top;
        boolean out = message.outgoing();
        int bubbleH = item.bubbleH();
        int bx = out ? right - item.bubbleW() : left;
        int bg = message.state() == ChatMessage.State.FAILED ? Theme.withAlpha(Theme.DANGER, 0x80) : (out ? Theme.BUBBLE_OUT : Theme.BUBBLE_IN);
        boolean hasText = !item.lines().isEmpty();
        boolean deleted = message.deleted();
        boolean editing = editingMessage != null && editingMessage.id().equals(message.id());
        boolean hovered = inChat && !deleted && UiRender.inside(mx, my, bx, y, item.bubbleW(), bubbleH);
        if (editing) bg = Theme.mix(bg, 0xFFFFFFFF, 0.10F);
        if (deleted) UiRender.roundBorder(g, bx, y, item.bubbleW(), bubbleH, 5, Theme.BORDER_STRONG);
        else if (hasText || message.hasVoice()) UiRender.roundRect(g, bx, y, item.bubbleW(), bubbleH, 5, bg);
        TextBox textBox = item.lineStarts() != null ? new TextBox(item, bx, y) : null;
        if (textBox != null) textBoxes.put(message.id(), textBox);
        if (!deleted) {
            // Registered before the images, so clicks on an image still open the viewer. A left press on
            // the text never gets here: it starts a text selection first.
            hits.add(bx, y, item.bubbleW(), bubbleH, null, (cx, cy) -> {
                ContextMenu menu = new ContextMenu();
                String link = textBox == null ? null : linkAt(textBox, cx, cy);
                if (link != null) addLinkActions(menu, link, true);
                addMessageActions(menu, message, true);
                openContextMenu(menu, cx, cy);
            });
        }
        // Edit, delete and react appear beside a message while the mouse is over it.
        boolean canReact = canReact(message);
        boolean ownActions = out && canEdit(message);
        boolean editable = ownActions && !message.hasVoice();
        int actionsW = (ownActions ? (editable ? 28 : 14) : 0) + (canReact ? 14 : 0);
        if (actionsW > 0 && editingMessage == null && inChat && !emojiPicker.isOpen()
                && UiRender.inside(mx, my, out ? bx - actionsW - 4 : bx, y, item.bubbleW() + actionsW + 4, bubbleH)) {
            int by = y + Math.min(2, Math.max(0, (bubbleH - 12) / 2));
            if (out) {
                int left2 = bx - 3;
                if (ownActions) {
                    left2 = barButton(g, "msg:delete", null, Icon.TRASH, Theme.DANGER_HOVER, left2, by, mx, my,
                            trs("chat.delete"), () -> confirmDelete(message));
                    if (editable) {
                        left2 = barButton(g, "msg:edit", null, Icon.PENCIL, Theme.TEXT_SECONDARY, left2 - 2, by, mx, my,
                                trs("chat.edit"), () -> startEditing(message));
                    }
                    left2 -= 2;
                }
                if (canReact) {
                    int rx = left2;
                    barButton(g, "msg:react", null, Icon.SMILE, Theme.TEXT_SECONDARY, rx, by, mx, my,
                            trs("chat.react"), () -> openReactionPicker(message, rx - 12, by));
                }
            } else if (canReact) {
                int rx = bx + item.bubbleW() + 3 + 12;
                barButton(g, "msg:react", null, Icon.SMILE, Theme.TEXT_SECONDARY, rx, by, mx, my,
                        trs("chat.react"), () -> openReactionPicker(message, rx - 12, by));
            }
        }
        if (item.images() != null) {
            // Inside a text bubble the images sit on the bubble color, alone on the window background.
            int ix = hasText ? (out ? bx + item.bubbleW() - 3 - item.images().w() : bx + 3) : bx;
            drawMessageImages(g, message, item.images(), ix, hasText ? y + 3 : y, hasText ? bg : Theme.WINDOW, inChat, mx, my);
        }
        if (message.hasVoice()) drawVoice(g, message, bx, y, item.bubbleW(), out, inChat, mx, my);
        drawSearchMarks(g, item, bx, y);
        drawSelection(g, item, bx, y, out);
        int ty = y + item.textTop() + 4;
        for (FormattedCharSequence line : item.lines()) {
            UiRender.text(g, this.font, line, bx + 6, ty, deleted ? Theme.TEXT_MUTED : out ? Theme.TEXT_ON_ACCENT : Theme.TEXT);
            ty += 10;
        }
        int reactH = reactionRowH(message);
        if (reactH > 0) drawReactions(g, message, out ? right : bx, out, y + bubbleH + 2, inChat, mx, my);
        if (item.showMeta()) {
            String meta = Instant.ofEpochMilli(message.timestamp()).atZone(ZoneId.systemDefault()).format(TIME_FORMAT);
            if (message.state() == ChatMessage.State.SENDING) meta = trs("chat.sending");
            else if (message.state() == ChatMessage.State.FAILED) meta = trs("chat.failed");
            else if (message.edited()) meta += " " + trs("chat.edited");
            int color = message.state() == ChatMessage.State.FAILED ? Theme.DANGER_HOVER : Theme.TEXT_MUTED;
            if (out) UiRender.textRight(g, this.font, meta, right - 2, y + bubbleH + reactH + 2, color);
            else UiRender.text(g, this.font, meta, bx + 2, y + bubbleH + reactH + 2, color);
        }
        if (hovered && textBox != null && !selecting) {
            String link = linkAt(textBox, mx, my);
            if (link != null) showTooltip(link);
        }
        if (item.preview() != null) {
            drawLinkCard(g, item.preview(), bx + 3, y + item.cardTop(), item.cardW(), item.cardH(), out, bg, inChat, mx, my);
        }
        if (editing) UiRender.roundBorder(g, bx - 1, y - 1, item.bubbleW() + 2, bubbleH + 2, 6, Theme.ACCENT);
        else if (message.id().equals(currentSearchHit())) UiRender.roundBorder(g, bx - 1, y - 1, item.bubbleW() + 2, bubbleH + 2, 6, Theme.WARNING);
    }

    /** Marks where the searched text appears in a message; brighter in the hit the search bar is on. */
    private void drawSearchMarks(Gfx g, ChatItem item, int bx, int y) {
        if (item.lineStarts() == null || !isSearchHit(item.message())) return;
        String text = item.message().text();
        String lower = text.toLowerCase(Locale.ROOT);
        String q = chatSearchQuery.toLowerCase(Locale.ROOT);
        // Lower-casing changed the length (rare letters): positions would not match the text.
        if (lower.length() != text.length() || q.isEmpty()) return;
        int color = Theme.withAlpha(Theme.WARNING, item.message().id().equals(currentSearchHit()) ? 0xA0 : 0x55);
        int[] starts = item.lineStarts(), ends = item.lineEnds();
        for (int at = lower.indexOf(q); at >= 0; at = lower.indexOf(q, at + q.length())) {
            int ty = y + item.textTop() + 4;
            for (int i = 0; i < starts.length; i++, ty += 10) {
                int from = Math.max(at, starts[i]), to = Math.min(at + q.length(), ends[i]);
                if (from >= to) continue;
                int x0 = bx + 6 + textWidth(text.substring(starts[i], from));
                int x1 = bx + 6 + textWidth(text.substring(starts[i], to));
                UiRender.fill(g, x0, ty - 1, x1, ty + 9, color);
            }
        }
    }

    /** Search field of the open chat, "3/12", older and newer hit, close. */
    private void drawSearchBar(Gfx g, int x, int y, int w, int mx, int my) {
        int right = x + w;
        searchCloseButton.bounds(right - 18, y + 1, 18, 18);
        searchNewerButton.bounds(searchCloseButton.x - 20, y + 1, 18, 18);
        searchOlderButton.bounds(searchNewerButton.x - 20, y + 1, 18, 18);
        String status;
        if (searchLoading) status = null;
        else if (chatSearchQuery.length() < 2) status = "";
        else if (searchHits.isEmpty()) status = trs("search.none");
        else status = trs("search.count", searchIndex + 1, searchHits.size());
        int statusW = Math.max(30, status == null ? 30 : this.font.width(status) + 8);
        int statusX = searchOlderButton.x - 4 - statusW;
        chatSearchField.setBounds(x + 2, y, statusX - 4 - (x + 2), SEARCH_BAR_H);
        chatSearchField.draw(g, mx, my);
        if (status == null) UiRender.spinner(g, statusX + statusW / 2, y + SEARCH_BAR_H / 2, Theme.TEXT_MUTED);
        else UiRender.textRight(g, this.font, status, statusX + statusW, y + 6,
                searchHits.isEmpty() && chatSearchQuery.length() >= 2 ? Theme.DANGER_HOVER : Theme.TEXT_SECONDARY);
        drawButton(g, searchOlderButton, mx, my);
        drawButton(g, searchNewerButton, mx, my);
        drawButton(g, searchCloseButton, mx, my);
    }

    // --- Links ---

    /** CraftShot post links open the post in game, everything else in the browser after the vanilla confirmation. */
    private void openLink(String url) {
        UiButton.playClick();
        String post = CraftShotLinks.postGuid(url);
        if (post != null) {
            CraftShotScreen.openPost(post);
            return;
        }
        ClientCompat.openLink(this, url);
    }

    private void addLinkActions(ContextMenu menu, String url, boolean more) {
        if (CraftShotLinks.postGuid(url) != null) {
            menu.add(trs("chat.link.open_post"), Icon.IMAGE, () -> openLink(url));
        }
        menu.add(trs("chat.link.open"), Icon.WORLD, () -> ClientCompat.openLink(this, url))
                .add(trs("chat.link.copy"), Icon.COPY, () -> copyToClipboard(url));
        if (more) menu.separator();
    }

    private CardText cardText(LinkPreviews.Preview preview, int textW) {
        List<FormattedCharSequence> title = this.font.split(
                Component.literal(preview.title()).withStyle(st -> st.withBold(true)), textW);
        List<FormattedCharSequence> description = preview.description() == null ? List.of()
                : this.font.split(Component.literal(preview.description()), textW);
        return new CardText(title.subList(0, Math.min(2, title.size())),
                description.subList(0, Math.min(2, description.size())));
    }

    private int cardTextWidth(LinkPreviews.Preview preview, int cardW) {
        return cardW - 10 - (preview.image() != null ? CARD_THUMB + 5 : 0);
    }

    private int cardHeight(LinkPreviews.Preview preview, int cardW) {
        CardText text = cardText(preview, cardTextWidth(preview, cardW));
        int h = 5 + 10 + text.title().size() * 10 + text.description().size() * 10 + 4;
        return preview.image() != null ? Math.max(h, CARD_THUMB + 10) : h;
    }

    /** Site name, bold title, short description and the preview image; a click opens the link. */
    private void drawLinkCard(Gfx g, LinkPreviews.Preview preview, int x, int y, int w, int h, boolean out, int bubbleBg,
                              boolean inChat, int mx, int my) {
        boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, h);
        int bg = Theme.mix(bubbleBg, out ? 0xFF000000 : 0xFFFFFFFF, hovered ? 0.16F : 0.08F);
        UiRender.roundRect(g, x, y, w, h, 3, bg);
        UiRender.fill(g, x, y + 2, x + 2, y + h - 2, out ? 0xFFDCE4FF : Theme.ACCENT);

        int textW = cardTextWidth(preview, w);
        int tx = x + 6;
        int ty = y + 5;
        int muted = out ? 0xFFC9D3FF : Theme.TEXT_MUTED;
        String domain = preview.domain() != null ? preview.domain() : preview.url();
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, domain, textW), tx, ty, muted);
        ty += 10;
        CardText text = cardText(preview, textW);
        for (FormattedCharSequence line : text.title()) {
            UiRender.text(g, this.font, line, tx, ty, out ? Theme.TEXT_ON_ACCENT : Theme.TEXT);
            ty += 10;
        }
        for (FormattedCharSequence line : text.description()) {
            UiRender.text(g, this.font, line, tx, ty, out ? 0xFFE3E8FF : Theme.TEXT_SECONDARY);
            ty += 10;
        }
        if (preview.image() != null) {
            int ix = x + w - 5 - CARD_THUMB;
            drawImageTile(g, ChatImages.remote(preview.image(), CARD_THUMB * guiScale()), ix, y + 5, CARD_THUMB, CARD_THUMB, bg, false);
        }
        if (hovered) showTooltip(preview.url());
        hits.add(x, y, w, h, (cx, cy) -> openLink(preview.url()), (cx, cy) -> {
            ContextMenu menu = new ContextMenu();
            addLinkActions(menu, preview.url(), false);
            openContextMenu(menu, cx, cy);
        });
    }

    private void drawMessageImages(Gfx g, ChatMessage message, ImageBox box, int x, int y, int bg,
                                   boolean inChat, int mx, int my) {
        List<String> urls = message.images();
        for (int i = 0; i < urls.size(); i++) {
            int tx = x, ty = y, tw = box.w(), th = box.h();
            if (urls.size() > 1) {
                tx = x + (i % box.columns()) * (box.tile() + 2);
                ty = y + (i / box.columns()) * (box.tile() + 2);
                tw = th = box.tile();
            }
            String url = urls.get(i);
            boolean hovered = inChat && UiRender.inside(mx, my, tx, ty, tw, th);
            drawImageTile(g, ChatImages.remote(url, thumbSide()), tx, ty, tw, th, bg, hovered);
            int index = i;
            hits.add(tx, ty, tw, th, (cx, cy) -> openViewer(urls, index), (cx, cy) -> {
                ContextMenu menu = new ContextMenu()
                        .add(trs("image.view"), Icon.IMAGE, () -> openViewer(urls, index))
                        .add(trs("image.copy_link"), Icon.COPY, () -> copyToClipboard(url))
                        .add(trs("image.open"), Icon.WORLD, () -> ClientCompat.openLink(this, url));
                addMessageActions(menu, message, true);
                openContextMenu(menu, cx, cy);
            });
        }
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    @Override
    protected boolean hasOverlay() {
        return super.hasOverlay() || viewer != null;
    }

    /** The emoji picker floats above the chat, the composer field included. */
    @Override
    protected void drawForeground(Gfx g, int mouseX, int mouseY) {
        emojiPicker.draw(g, this.font, mouseX, mouseY);
        if (emojiPicker.hoverLabel != null) showTooltip(emojiPicker.hoverLabel);
    }

    @Override
    protected boolean foregroundContains(double mouseX, double mouseY) {
        return emojiPicker.contains(mouseX, mouseY);
    }

    @Override
    protected void drawOverlay(Gfx g, int mouseX, int mouseY) {
        if (viewer != null && viewer.isClosed()) viewer = null;
        if (viewer != null) viewer.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    @Override
    protected boolean onEscape() {
        if (recording != null) {
            cancelRecording();
            return true;
        }
        if (pendingShare != null || pendingShareText != null) {
            pendingShare = null;
            pendingShareText = null;
            return true;
        }
        if (chatSearchOpen && !emojiPicker.isOpen() && viewer == null) {
            closeChatSearch();
            return true;
        }
        if (emojiPicker.isOpen()) {
            emojiPicker.close();
            return true;
        }
        if (viewer != null) {
            viewer = null;
            return true;
        }
        if (groupView != null) {
            closeGroupView();
            return true;
        }
        if (editingMessage != null) {
            stopEditing();
            return true;
        }
        if (selMessageId != null) {
            clearTextSelection();
            return true;
        }
        return false;
    }

    /** Ctrl+C copies selected message text (the fields copy their own selection while focused). */
    @Override
    protected boolean onCopy() {
        if (chatField.isFocused() || searchField.isFocused() || groupNameField.isFocused() || chatSearchField.isFocused()
                || selMessageId == null) return false;
        if (!hasChat()) return false;
        ChatMessage message = findMessage(chat().history(selectedFriendId), selMessageId);
        String text = message == null ? null : selectedText(message);
        if (text == null) return false;
        copyToClipboard(text);
        return true;
    }

    @Override
    protected void onOverlayKey(int key) {
        if (viewer != null) viewer.key(key);
    }

    /** Ctrl+V with an image in the clipboard attaches it; plain text is pasted by the field as usual. */
    @Override
    protected boolean onPaste() {
        if (!chatField.isFocused() || !canAttachImages()) return false;
        String text = this.minecraft.keyboardHandler.getClipboard();
        if (!ClipboardImages.mayHaveImage(text)) return false;
        addImages(selectedFriendId, ClipboardImages.read(), text);
        return true;
    }

    /** Image files dragged onto the window become attachments of the open conversation. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (canAttachImages() && !hasOverlay()) addImageFiles(selectedFriendId, paths);
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        lastMouseX = mx;
        lastMouseY = my;
        if (emojiPicker.isOpen()) {
            if (emojiPicker.contains(mx, my)) {
                if (button == 0) emojiPicker.click(mx, my);
                return true;
            }
            emojiPicker.close();
            // The button that opened it only closes it; any other click goes on as usual.
            if (emojiButton.visible && UiRender.inside(mx, my, emojiButton.x, emojiButton.y, emojiButton.w, emojiButton.h)) return true;
        }
        if (viewer != null) {
            if (button == 0) viewer.click(mx, my);
            else viewer.close();
            if (viewer.isClosed()) viewer = null;
            return true;
        }
        if (button == 0) {
            if (listScroll.mouseClicked(mx, my) || chatScroll.mouseClicked(mx, my)
                    || (groupView != null && groupScroll.mouseClicked(mx, my))) return true;
            if (imageButton.visible && imageButton.click(mx, my)) return true;
            if (micButton.visible && micButton.click(mx, my)) return true;
            if (callButton.visible && callButton.click(mx, my)) return true;
            if (searchButton.visible && searchButton.click(mx, my)) return true;
            for (UiButton b : new UiButton[]{searchOlderButton, searchNewerButton, searchCloseButton}) {
                if (b.visible && b.click(mx, my)) return true;
            }
            for (UiButton b : new UiButton[]{sidebarButton, closeButton, settingsButton, craftShotButton, addButton, groupButton, sendButton, emojiButton, inviteButton,
                    moreButton, groupSaveButton, groupCloseButton}) {
                if (b.click(mx, my)) return true;
            }
            if (clickField(searchField, mx, my) || clickField(chatField, mx, my) || clickField(groupNameField, mx, my)
                    || clickField(chatSearchField, mx, my)) return true;
            if (beginTextSelection(mx, my)) return true;
            // Any other left click ends a text selection.
            clearTextSelection();
        }
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        if (selecting && button == 0) {
            TextBox box = textBoxes.get(selMessageId);
            if (box != null) {
                selFocus = offsetAt(box, mx, my);
                if (selFocus != selAnchor) pressLink = null;
            }
            return true;
        }
        return listScroll.mouseDragged(my) || chatScroll.mouseDragged(my) || groupScroll.mouseDragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        if (selecting && button == 0) {
            selecting = false;
            String link = pressLink;
            pressLink = null;
            if (selAnchor == selFocus) {
                selMessageId = null;
                if (link != null) openLink(link);
            }
        }
        listScroll.mouseReleased();
        chatScroll.mouseReleased();
        groupScroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        CallSession call = Calls.session();
        if (hoverCallMember >= 0 && call != null) {
            call.setVolume(hoverCallMember, call.volume(hoverCallMember) + (amount > 0 ? 0.1F : -0.1F));
            return true;
        }
        if (emojiPicker.scroll(mx, my, amount)) return true;
        if (groupView != null && groupScroll.scroll(mx, my, amount)) return true;
        return listScroll.scroll(mx, my, amount) || chatScroll.scroll(mx, my, amount);
    }

    @Override
    protected boolean onKey(int key) {
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (recording != null) {
                finishRecording();
                return true;
            }
            if (searchField.isFocused()) {
                // Enter only opens a chat; requests always need an explicit click.
                UserDto match = singleFriendMatch();
                if (match != null) selectFriend(match);
                return true;
            }
            if (chatField.isFocused()) {
                sendChatMessage();
                return true;
            }
            if (groupNameField.isFocused()) {
                if (canSubmitGroupView()) submitGroupView();
                return true;
            }
            if (chatSearchField.isFocused()) {
                // Enter goes to the next older hit, Shift+Enter back to newer ones.
                String text = chatSearchField.getValue().strip();
                if (!text.equals(chatSearchQuery)) runChatSearch(text);
                else stepSearch(ClientCompat.shiftDown() ? -1 : 1);
                return true;
            }
        }
        if (!hasChat() || groupView != null) return false;
        if (key == InputConstants.KEY_F && ClientCompat.controlDown() && chat().supportsSearch()) {
            openChatSearch();
            return true;
        }
        // Arrow up in an empty composer edits the newest own message, like in most chat apps.
        if (key == InputConstants.KEY_UP && chatField.isFocused() && editingMessage == null
                && chatField.getValue().isEmpty() && pending().isEmpty()) {
            List<ChatMessage> history = chat().history(selectedFriendId);
            for (int i = history.size() - 1; i >= 0; i--) {
                if (canEdit(history.get(i)) && !history.get(i).hasVoice()) {
                    startEditing(history.get(i));
                    return true;
                }
            }
            return false;
        }
        return false;
    }
}
