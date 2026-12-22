package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.craftshot.CraftShotNotifications;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.images.ClipboardImages;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.managers.FriendManager.WorldInviteDto;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.voice.CallSession;
import net.craftproxy.mod.client.voice.Calls;
import net.craftproxy.mod.client.voice.VoicePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Social hub: friend list with search, requests, world invites and group chats on the left, the chat
 * with the selected friend or group on the right. Right-clicking a friend or group opens a context menu.
 * Creating and managing a group happens in the chat pane ({@link SocialGroups}).
 */
public class SocialScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.social.";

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
        groups.closeGroupView();
        actions.stopEditing();
        selection.clearTextSelection();
        if (selectedFriendId >= 0) drafts.put(selectedFriendId, chatField.getValue());
        selectedFriendId = -1;
        pendingShare = image;
        pendingShareText = null;
    }
    static final int COMPOSER_H = 20;

    // --- Parts ---
    final SocialPresence presence = new SocialPresence(this);
    final SocialSearch search = new SocialSearch(this);
    final SocialCallBar callBar = new SocialCallBar(this);
    final SocialVoice voice = new SocialVoice(this);
    final SocialImages images = new SocialImages(this);
    final SocialTextSelection selection = new SocialTextSelection(this);
    final SocialFriendActions people = new SocialFriendActions(this);
    final SocialMessageActions actions = new SocialMessageActions(this);
    final SocialMessages messages = new SocialMessages(this);
    final SocialChatPane pane = new SocialChatPane(this);
    final SocialGroups groups = new SocialGroups(this);
    final SocialSidebar sidebar = new SocialSidebar(this);

    // --- Data ---
    final List<UserDto> friends = new CopyOnWriteArrayList<>();
    final List<UserDto> requests = new CopyOnWriteArrayList<>();
    final List<WorldInviteDto> worldInvites = new CopyOnWriteArrayList<>();

    private Consumer<List<UserDto>> friendsListener;
    private Consumer<List<UserDto>> requestsListener;
    private Consumer<List<WorldInviteDto>> worldInvitesListener;
    private Consumer<Integer> chatListener;

    // --- State ---
    int selectedFriendId = -1;
    final Map<Integer, String> drafts = new HashMap<>();
    /** Where the last click went, so menus opened from a menu entry appear there too. */
    double lastMouseX, lastMouseY;
    /** Screenshot waiting for the player to pick the chat it goes to (from the screenshot manager). */
    Path pendingShare;
    /** Text (a post link) waiting for the player to pick a chat, see {@link #shareText}. */
    String pendingShareText;

    // --- Layout ---
    int wx, wy, ww, wh, sideW;
    int headerBottom;
    UiTextField chatField;
    private UiButton closeButton;
    private UiButton settingsButton;
    private UiButton craftShotButton;
    UiButton sendButton;
    UiButton imageButton;
    UiButton emojiButton;
    UiButton micButton;
    UiButton callButton;
    UiButton inviteButton;
    UiButton moreButton;

    private SocialScreen() {
        super(tr("title"));
    }

    static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    static FriendManager friendManager() {
        return FriendManager.isInitialized() ? FriendManager.getInstance() : null;
    }

    static ChatService chat() {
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
        this.sideW = sidebar.sidebarWidth();
        this.headerBottom = wy + Theme.HEADER_HEIGHT;

        registerListeners();

        sidebar.init();
        groups.init();
        search.init();
        chatField = addField(chatField, new UiTextField(this.font, chat().maxLength(), tr("chat.hint_generic"), null));
        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, () -> ClientCompat.setScreen(null));
        settingsButton = UiButton.icon(Icon.GEAR, UiButton.Style.GHOST, Component.translatable("screen.craftproxy.settings.open").getString(), SettingsScreen::open);
        craftShotButton = new UiButton(Component.literal("CraftShot"), Icon.CAMERA, UiButton.Style.SECONDARY, CraftShotScreen::open)
                .tooltip(() -> Component.translatable("screen.craftproxy.craftshot.open").getString());
        sendButton = UiButton.icon(Icon.SEND, UiButton.Style.PRIMARY, trs("chat.send"), this::sendChatMessage)
                .enabledWhen(() -> voice.recording != null || (!images.uploading && images.preparingImages == 0
                        && (!chatField.getValue().isBlank() || !images.pending().isEmpty())));
        imageButton = UiButton.icon(Icon.IMAGE, UiButton.Style.GHOST, null, images::pickImages)
                .enabledWhen(() -> !images.uploading && images.pending().size() < chat().maxImages())
                .tooltip(() -> trs("chat.attach.tooltip"));
        emojiButton = UiButton.icon(Icon.SMILE, UiButton.Style.GHOST, null, actions::toggleComposerEmoji)
                .tooltip(() -> trs("emoji.tooltip"));
        callButton = UiButton.icon(Icon.PHONE, UiButton.Style.SECONDARY, null, () -> {
            String title = chatTitle();
            if (hasChat() && title != null) Calls.start(selectedFriendId, title);
        }).enabledWhen(() -> !Calls.connecting()).tooltip(() -> trs("call.start"));
        micButton = UiButton.icon(Icon.MIC, UiButton.Style.GHOST, null, voice::startRecording)
                .enabledWhen(() -> !images.uploading)
                .tooltip(() -> trs("chat.voice.record"));
        inviteButton = new UiButton(tr("invite.button"), Icon.WORLD, UiButton.Style.PRIMARY, () -> {
            UserDto friend = selectedFriend();
            if (friend != null) people.inviteFriend(friend);
        }).enabledWhen(() -> {
            UserDto friend = selectedFriend();
            return friend != null && people.inviteBlockReason(friend) == null;
        }).tooltip(() -> {
            UserDto friend = selectedFriend();
            String reason = friend != null ? people.inviteBlockReason(friend) : null;
            return reason != null ? reason : trs("invite.tooltip");
        });
        moreButton = UiButton.icon(Icon.MORE, UiButton.Style.GHOST, trs("more"), () -> {
            UserDto friend = selectedFriend();
            ChatGroup group = selectedGroup();
            if (friend != null) people.openFriendMenu(friend, moreButton.x, moreButton.y + moreButton.h + 2);
            else if (group != null) groups.openGroupMenu(group, moreButton.x, moreButton.y + moreButton.h + 2);
        });
        String title = chatTitle();
        if (title != null) chatField.setHint(tr("chat.hint", title));
        messages.scrollChatToBottom = true;
        refreshData();
    }

    private void registerListeners() {
        FriendManager manager = friendManager();
        unregisterListeners();
        if (manager != null) {
            manager.setScreenOpen(true);
            friendsListener = fresh -> this.minecraft.execute(() -> {
                replace(friends, fresh);
                presence.refreshStatusesForCurrentFriends();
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
        actions.emojiPicker.close();
        voice.cancelRecording();
        VoicePlayer.stop();
    }

    private static <T> void replace(List<T> target, List<T> fresh) {
        target.clear();
        target.addAll(fresh);
    }

    void refreshData() {
        FriendManager manager = friendManager();
        if (manager == null) return;

        replace(friends, manager.getCachedFriends());
        replace(requests, manager.getCachedPendingRequests());
        replace(worldInvites, manager.getCachedWorldInvites());
        presence.refreshStatusesForCurrentFriends();

        manager.getFriends().thenAccept(fresh -> this.minecraft.execute(() -> {
            replace(friends, fresh);
            presence.refreshStatusesForCurrentFriends();
        })).exceptionally(ex -> null);
        manager.getPendingRequests().thenAccept(fresh -> this.minecraft.execute(() -> replace(requests, fresh))).exceptionally(ex -> null);
        manager.getWorldInvites().thenAccept(fresh -> this.minecraft.execute(() -> replace(worldInvites, fresh))).exceptionally(ex -> null);
    }

    UserDto selectedFriend() {
        if (selectedFriendId < 0 || ChatGroup.isGroupKey(selectedFriendId)) return null;
        for (UserDto friend : friends) {
            if (friend.id() == selectedFriendId) return friend;
        }
        // Not a friend yet: a CraftProxy player from this server who accepts messages.
        ModBadgeManager.BadgeUser here = sidebar.hereById.get(selectedFriendId);
        if (here != null) return new UserDto(here.id(), here.name(), here.uuid().toString());
        return null;
    }

    ChatGroup selectedGroup() {
        return ChatGroup.isGroupKey(selectedFriendId) ? chat().group(selectedFriendId) : null;
    }

    /** Whether a friend or a group chat is selected. */
    boolean hasChat() {
        return selectedFriend() != null || selectedGroup() != null;
    }

    /** Name of the selected friend or group, or {@code null}. */
    private String chatTitle() {
        UserDto friend = selectedFriend();
        if (friend != null) return friend.name();
        ChatGroup group = selectedGroup();
        return group != null ? group.name() : null;
    }

    UserDto findFriend(String name) {
        for (UserDto friend : friends) {
            if (friend.name().equalsIgnoreCase(name)) return friend;
        }
        return null;
    }

    void selectFriend(UserDto friend) {
        selectChat(friend.id(), friend.name());
    }

    /** Opens the conversation {@code key} (a friend or a group) named {@code name} in the chat pane. */
    void selectChat(int key, String name) {
        groups.closeGroupView();
        if (key == selectedFriendId) {
            this.setFocused(chatField.box);
            return;
        }
        actions.stopEditing();
        selection.clearTextSelection();
        voice.cancelRecording();
        search.closeChatSearch();
        if (selectedFriendId >= 0) drafts.put(selectedFriendId, chatField.getValue());
        selectedFriendId = key;
        chatField.setVisible(true);
        chatField.setValue(drafts.getOrDefault(key, ""));
        chatField.setHint(tr("chat.hint", name));
        chat().markRead(key);
        messages.scrollChatToBottom = true;
        messages.lastMessageCount = -1;
        pane.chatAppear.set(0.0F);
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
        images.addImageFiles(key, List.of(image));
    }

    /** Selects the conversation with {@code friendId} (or group key), even if the list has not arrived yet. */
    void openConversation(int friendId) {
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
        groups.closeGroupView();
        actions.stopEditing();
        selection.clearTextSelection();
        search.closeChatSearch();
        selectedFriendId = friendId;
        chatField.setVisible(true);
        chatField.setValue(drafts.getOrDefault(friendId, ""));
        chat().markRead(friendId);
        messages.scrollChatToBottom = true;
        messages.lastMessageCount = -1;
        pane.chatAppear.set(0.0F);
    }

    private void sendChatMessage() {
        if (voice.recording != null) {
            voice.finishRecording();
            return;
        }
        if (actions.editingMessage != null) {
            actions.saveEdit();
            return;
        }
        int key = selectedFriendId;
        String text = chatField.getValue().strip();
        List<ChatAttachment> attached = List.copyOf(images.pending());
        if (!hasChat() || images.uploading || images.preparingImages > 0 || (text.isEmpty() && attached.isEmpty())) return;
        messages.scrollChatToBottom = true;
        if (attached.isEmpty()) {
            chatField.setValue("");
            drafts.remove(key);
            chat().send(key, text).exceptionally(ex -> {
                this.minecraft.execute(() -> {
                    messages.scrollChatToBottom = false;
                    images.showSendFailure(ChatSendException.reasonOf(ex), false);
                });
                return null;
            });
            return;
        }

        // Uploads take a moment: keep text and attached in the composer until the server accepted them,
        // so a failed upload can simply be sent again.
        int friendId = key;
        images.uploading = true;
        chat().send(friendId, text, attached).whenComplete((message, error) -> this.minecraft.execute(() -> {
            images.uploading = false;
            if (error != null) {
                messages.scrollChatToBottom = false;
                images.showSendFailure(ChatSendException.reasonOf(error), true);
                return;
            }
            List<ChatAttachment> left = images.pendingImages.get(friendId);
            if (left != null) left.removeAll(attached);
            attached.forEach(image -> ChatImages.forget(image.id()));
            if (friendId == selectedFriendId) {
                if (chatField.getValue().strip().equals(text)) chatField.setValue("");
            } else if (text.equals(drafts.getOrDefault(friendId, "").strip())) {
                drafts.remove(friendId);
            }
        }));
    }

    void copyToClipboard(String text) {
        this.minecraft.keyboardHandler.setClipboard(text);
        showNotice(tr("notice.copied"), Icon.COPY, Theme.ACCENT);
    }

    UserDto friendById(int id) {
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
        for (UserDto friend : friends) presence.refreshOnlineStatus(friend.name(), false);
        search.updateSearches();

        drawWindow(g, wx, wy, ww, wh);
        int online = (int) friends.stream().filter(friend -> presence.isOnline(friend.name())).count();
        drawHeader(wx, wy, ww, sidebar.sidebarButton, Icon.GROUP, tr("title"), online > 0 ? Theme.ONLINE : Theme.OFFLINE,
                trs(friends.size() == 1 ? "header.summary.one" : "header.summary", online, friends.size()), craftShotButton, settingsButton, closeButton);
        UiRender.countBadge(g, this.font, CraftShotNotifications.unread(), craftShotButton.x + craftShotButton.w + 2, craftShotButton.y - 3);
        sidebar.draw();
        pane.drawChatPane(g, mx, my);
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    @Override
    protected boolean hasOverlay() {
        return super.hasOverlay() || images.viewer != null;
    }

    /** The emoji picker floats above the chat, the composer field included. */
    @Override
    protected void drawForeground(Gfx g, int mouseX, int mouseY) {
        actions.emojiPicker.draw(g, this.font, mouseX, mouseY);
        if (actions.emojiPicker.hoverLabel != null) showTooltip(actions.emojiPicker.hoverLabel);
    }

    @Override
    protected boolean foregroundContains(double mouseX, double mouseY) {
        return actions.emojiPicker.contains(mouseX, mouseY);
    }

    @Override
    protected void drawOverlay(Gfx g, int mouseX, int mouseY) {
        if (images.viewer != null && images.viewer.isClosed()) images.viewer = null;
        if (images.viewer != null) images.viewer.draw(g, this.font, mouseX, mouseY, this.width, this.height);
    }

    @Override
    protected boolean onEscape() {
        if (voice.recording != null) {
            voice.cancelRecording();
            return true;
        }
        if (pendingShare != null || pendingShareText != null) {
            pendingShare = null;
            pendingShareText = null;
            return true;
        }
        if (search.chatSearchOpen && !actions.emojiPicker.isOpen() && images.viewer == null) {
            search.closeChatSearch();
            return true;
        }
        if (actions.emojiPicker.isOpen()) {
            actions.emojiPicker.close();
            return true;
        }
        if (images.viewer != null) {
            images.viewer = null;
            return true;
        }
        if (groups.groupView != null) {
            groups.closeGroupView();
            return true;
        }
        if (actions.editingMessage != null) {
            actions.stopEditing();
            return true;
        }
        if (selection.selMessageId != null) {
            selection.clearTextSelection();
            return true;
        }
        return false;
    }

    /** Ctrl+C copies selected message text (the fields copy their own selection while focused). */
    @Override
    protected boolean onCopy() {
        if (chatField.isFocused() || sidebar.searchField.isFocused() || groups.groupNameField.isFocused() || search.chatSearchField.isFocused()
                || selection.selMessageId == null) return false;
        if (!hasChat()) return false;
        ChatMessage message = SocialMessageActions.findMessage(chat().history(selectedFriendId), selection.selMessageId);
        String text = message == null ? null : selection.selectedText(message);
        if (text == null) return false;
        copyToClipboard(text);
        return true;
    }

    @Override
    protected void onOverlayKey(int key) {
        if (images.viewer != null) images.viewer.key(key);
    }

    /** Ctrl+V with an image in the clipboard attaches it; plain text is pasted by the field as usual. */
    @Override
    protected boolean onPaste() {
        if (!chatField.isFocused() || !images.canAttachImages()) return false;
        String text = this.minecraft.keyboardHandler.getClipboard();
        if (!ClipboardImages.mayHaveImage(text)) return false;
        images.addImages(selectedFriendId, ClipboardImages.read(), text);
        return true;
    }

    /** Image files dragged onto the window become attachments of the open conversation. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (images.canAttachImages() && !hasOverlay()) images.addImageFiles(selectedFriendId, paths);
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        lastMouseX = mx;
        lastMouseY = my;
        if (actions.emojiPicker.isOpen()) {
            if (actions.emojiPicker.contains(mx, my)) {
                if (button == 0) actions.emojiPicker.click(mx, my);
                return true;
            }
            actions.emojiPicker.close();
            // The button that opened it only closes it; any other click goes on as usual.
            if (emojiButton.visible && UiRender.inside(mx, my, emojiButton.x, emojiButton.y, emojiButton.w, emojiButton.h)) return true;
        }
        if (images.viewer != null) {
            if (button == 0) images.viewer.click(mx, my);
            else images.viewer.close();
            if (images.viewer.isClosed()) images.viewer = null;
            return true;
        }
        if (button == 0) {
            if (sidebar.listScroll.mouseClicked(mx, my) || messages.chatScroll.mouseClicked(mx, my)
                    || (groups.groupView != null && groups.groupScroll.mouseClicked(mx, my))) return true;
            if (clickField(sidebar.searchField, mx, my) || clickField(chatField, mx, my) || clickField(groups.groupNameField, mx, my)
                    || clickField(search.chatSearchField, mx, my)) return true;
            if (selection.beginTextSelection(mx, my)) return true;
            // Any other left click ends a text selection.
            selection.clearTextSelection();
        }
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        if (selection.selecting && button == 0) {
            SocialTextSelection.TextBox box = selection.textBoxes.get(selection.selMessageId);
            if (box != null) {
                selection.selFocus = selection.offsetAt(box, mx, my);
                if (selection.selFocus != selection.selAnchor) selection.pressLink = null;
            }
            return true;
        }
        return sidebar.listScroll.mouseDragged(my) || messages.chatScroll.mouseDragged(my) || groups.groupScroll.mouseDragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        if (selection.selecting && button == 0) {
            selection.selecting = false;
            String link = selection.pressLink;
            selection.pressLink = null;
            if (selection.selAnchor == selection.selFocus) {
                selection.selMessageId = null;
                if (link != null) messages.openLink(link);
            }
        }
        sidebar.listScroll.mouseReleased();
        messages.chatScroll.mouseReleased();
        groups.groupScroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        CallSession call = Calls.session();
        if (callBar.hoverCallMember >= 0 && call != null) {
            call.setVolume(callBar.hoverCallMember, call.volume(callBar.hoverCallMember) + (amount > 0 ? 0.1F : -0.1F));
            return true;
        }
        if (actions.emojiPicker.scroll(mx, my, amount)) return true;
        if (groups.groupView != null && groups.groupScroll.scroll(mx, my, amount)) return true;
        return sidebar.listScroll.scroll(mx, my, amount) || messages.chatScroll.scroll(mx, my, amount);
    }

    @Override
    protected boolean onKey(int key) {
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (voice.recording != null) {
                voice.finishRecording();
                return true;
            }
            if (sidebar.searchField.isFocused()) {
                // Enter only opens a chat; requests always need an explicit click.
                UserDto match = sidebar.singleFriendMatch();
                if (match != null) selectFriend(match);
                return true;
            }
            if (chatField.isFocused()) {
                sendChatMessage();
                return true;
            }
            if (groups.groupNameField.isFocused()) {
                if (groups.canSubmitGroupView()) groups.submitGroupView();
                return true;
            }
            if (search.chatSearchField.isFocused()) {
                // Enter goes to the next older hit, Shift+Enter back to newer ones.
                String text = search.chatSearchField.getValue().strip();
                if (!text.equals(search.chatSearchQuery)) search.runChatSearch(text);
                else search.stepSearch(ClientCompat.shiftDown() ? -1 : 1);
                return true;
            }
        }
        if (!hasChat() || groups.groupView != null) return false;
        if (key == InputConstants.KEY_F && ClientCompat.controlDown() && chat().supportsSearch()) {
            search.openChatSearch();
            return true;
        }
        // Arrow up in an empty composer edits the newest own message, like in most chat apps.
        if (key == InputConstants.KEY_UP && chatField.isFocused() && actions.editingMessage == null
                && chatField.getValue().isEmpty() && images.pending().isEmpty()) {
            List<ChatMessage> history = chat().history(selectedFriendId);
            for (int i = history.size() - 1; i >= 0; i--) {
                if (actions.canEdit(history.get(i)) && !history.get(i).hasVoice()) {
                    actions.startEditing(history.get(i));
                    return true;
                }
            }
            return false;
        }
        return false;
    }
}
