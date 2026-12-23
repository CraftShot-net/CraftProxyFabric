package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.voice.Calls;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.craftproxy.mod.client.ui.layout.Text;

import java.util.List;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** The right side: header, messages and composer of the open chat, or a hint while none is open. */
final class SocialChatPane extends SocialPart {
    final Anim chatAppear = new Anim();

    SocialChatPane(SocialScreen screen) {
        super(screen);
    }

    void drawChatPane(Gfx g, int mx, int my) {
        screen.callBar.hoverCallMember = -1;
        int px = screen.wx + screen.sideW + 1;
        int pw = screen.ww - screen.sideW - 2;
        UserDto friend = screen.selectedFriend();
        ChatGroup group = friend == null ? screen.selectedGroup() : null;
        // A group that was left (or removed elsewhere) closes its views.
        if (screen.groups.groupView == SocialGroups.GroupView.MANAGE && group == null) screen.groups.closeGroupView();

        boolean hasFriend = (friend != null || group != null) && screen.groups.groupView == null;
        if (!hasFriend) screen.voice.cancelRecording();
        screen.chatField.setVisible(hasFriend && screen.voice.recording == null);
        screen.emojiButton.visible = hasFriend && screen.voice.recording == null;
        if (!hasFriend && screen.actions.emojiPicker.isOpen()) screen.actions.emojiPicker.close();
        if (!hasFriend) screen.search.closeChatSearch();
        screen.search.chatSearchField.setVisible(hasFriend && screen.search.chatSearchOpen);
        // Someone calls while no chat is open: show that chat, with the ring bar on top.
        // Only for chats the list knows (a friend or a group): any other key would select nothing, every frame.
        Calls.Ring incoming = Calls.latestRing();
        if (!hasFriend && screen.groups.groupView == null && incoming != null && incoming.key() != screen.selectedFriendId
                && (chat().group(incoming.key()) != null || screen.friends.stream().anyMatch(f -> f.id() == incoming.key()))) {
            screen.selectChat(incoming.key(), incoming.title());
            return;
        }
        screen.groups.groupNameField.setVisible(screen.groups.groupView == SocialGroups.GroupView.CREATE
                || (screen.groups.groupView == SocialGroups.GroupView.MANAGE && screen.groups.isGroupOwner(group)));

        if (screen.groups.groupView == null && !hasFriend) {
            noChatState().draw(ui, px + Space.L, screen.headerBottom, pw - Space.L * 2, screen.wy + screen.wh - screen.headerBottom);
            return;
        }
        float appear = Anim.easeOutCubic(chatAppear.update(1.0F, 14.0F));
        float saved = UiRender.alpha;
        UiRender.alpha = saved * (0.35F + 0.65F * appear);
        if (screen.groups.groupView != null) {
            screen.groups.draw(px, pw, group);
        } else {
            int headerH = group != null ? drawGroupHeader(group) : drawFriendHeader(friend);
            drawChatBody(g, px, pw, screen.headerBottom + headerH + 1, screen.selectedFriendId, group != null ? group.name() : friend.name(), mx, my);
        }
        UiRender.alpha = saved;
    }

    /** Messages and composer of the open conversation {@code key}. */
    void drawChatBody(Gfx g, int px, int pw, int messagesTop, int key, String title, int mx, int my) {
        Box bars = bars(key, pw);
        if (!bars.isEmpty()) messagesTop += ui.draw(bars, px, messagesTop, pw);
        List<ChatMessage> history = chat().history(key);
        screen.actions.validateMessageState(history);
        Node composer = composer();
        int composerH = composer.height(ui, pw);
        int messagesBottom = screen.wy + screen.wh - composerH;
        screen.messages.draw(g, px, pw, messagesTop, messagesBottom, key, title, history, mx, my);
        composer.draw(ui, px, messagesBottom, pw, composerH);
    }

    /** Small button of the message bar, right-aligned at {@code right}; returns its left edge. */
    int barButton(Gfx g, String key, String label, Icon icon, int color, int right, int y,
                          int mx, int my, String tooltip, Runnable action) {
        int w = label == null ? 12 : 4 + icon.width + 3 + font.width(label) + 4;
        int x = right - w;
        boolean hovered = UiRender.inside(mx, my, x, y, w, 12);
        float t = hover.update(key, hovered);
        UiRender.roundRect(g, x, y, w, 12, 2, Theme.mix(Theme.SURFACE, Theme.SURFACE_ACTIVE, t));
        if (label == null) {
            icon.drawCentered(g, x + 6, y + 6, 1, Theme.mix(color, Theme.TEXT, t));
        } else {
            icon.draw(g, x + 4, y + (12 - icon.height) / 2, 1, color);
            UiRender.text(g, font, label, x + 4 + icon.width + 3, y + 2, color);
        }
        if (hovered && tooltip != null) screen.showTooltip(tooltip);
        hits.add(x, y, w, 12, () -> {
            UiButton.playClick();
            action.run();
        });
        return x;
    }

    private Node noChatState() {
        boolean link = screen.pendingShareText != null;
        if (screen.pendingShare == null && !link) return emptyState(Icon.CHAT, trs("nochat.title"), trs("nochat.subtitle"), text(trs("nochat.hint")).muted());
        return emptyState(link ? Icon.SEND : Icon.IMAGE, trs(link ? "share.title_post" : "share.title"), trs("share.subtitle"),
                button("share:cancel", tr("share.cancel"), Icon.CLOSE, UiButton.Style.SECONDARY, false, null, 16, () -> {
                    screen.pendingShare = null;
                    screen.pendingShareText = null;
                }));
    }

    /** Avatar, name and status on the left, buttons on the right; returns its height. */
    int drawHeader(Node avatar, String name, Text status, Runnable onClick, Hits.Action onMenu, Node... buttons) {
        Box header = row(row(avatar, column(text(name).bold(), status).gap(Space.S).grow()).onClick(onClick).onMenu(onMenu).grow());
        for (Node button : buttons) header.add(button);
        int px = screen.wx + screen.sideW + 1;
        int pw = screen.ww - screen.sideW - 2;
        int h = ui.draw(header.gap(Space.S).pad(Space.L, Space.M, Space.M, Space.M), px, screen.headerBottom, pw);
        UiRender.divider(ui.g, px, px + pw, screen.headerBottom + h, Theme.DIVIDER);
        return h;
    }

    private int drawFriendHeader(UserDto friend) {
        SocialPresence presence = screen.presence;
        String name = friend.name();
        if (friend.isDeveloper()) {
            // Not a friend: messages only, no status, calls or world invites
            return drawHeader(head(skin(friend), 22), name, text(trs("developer")).color(Theme.ACCENT_HOVER),
                    () -> CraftShotScreen.openProfile(name), (x, y) -> screen.people.openFriendMenu(friend, x, y),
                    searchButton(), button(screen.moreButton, 18));
        }
        String seen = presence.lastSeenText(name);
        Text status = presence.isOnline(name) ? text(presence.onlineText(name)).color(presence.statusColor(name))
                : text(seen != null ? trs("status.offline_last_seen", seen) : trs("status.offline")).muted();
        return drawHeader(head(skin(friend), 22, presence.statusColor(name)), name, status,
                () -> CraftShotScreen.openProfile(name), (x, y) -> screen.people.openFriendMenu(friend, x, y),
                searchButton(), callButton(), button(screen.inviteButton, 18), button(screen.moreButton, 18));
    }

    /** Group avatar, name and members; a click opens the member view. */
    private int drawGroupHeader(ChatGroup group) {
        int count = group.members().size() + 1;
        String members = trs(count == 1 ? "group.member_count.one" : "group.member_count", count) + " · " + screen.groups.memberSummary(group);
        return drawHeader(screen.groups.avatar(group, 22), group.name(), text(members).muted(),
                () -> screen.groups.openGroupManage(group), (x, y) -> screen.groups.openGroupMenu(group, x, y),
                searchButton(), callButton(), button(screen.moreButton, 18));
    }

    private Node searchButton() {
        return chat().supportsSearch() ? button(screen.search.searchButton, 18) : null;
    }

    private Node callButton() {
        return chat().supportsCalls() && !Calls.inCall(screen.selectedFriendId) ? button(screen.callButton, 18) : null;
    }

    /** What sits above the messages: a notice without a chat backend, the message search, a call. */
    private Box bars(int key, int width) {
        return column(
                chat().isConnected() ? null : row(icon(Icon.INFO, Theme.ACCENT_HOVER), text(tr("chat.preview_banner")).secondary().wrap().grow())
                        .pad(Space.M, Space.S).background(Theme.SURFACE, Space.RADIUS_M).border(Theme.BORDER),
                screen.search.chatSearchOpen ? screen.search.bar() : null,
                screen.callBar.bar(key, width)).gap(Space.S).pad(Space.M, Space.S, Space.M, 0);
    }

    /** Images of the next message, the edit bar, and the text field with its buttons. */
    private Node composer() {
        List<ChatAttachment> attachments = screen.images.pending();
        boolean recording = screen.voice.recording != null;
        boolean plain = !recording && screen.actions.editingMessage == null;
        screen.sendButton.loading = screen.images.uploading || screen.actions.savingEdit;
        return column(
                attachments.isEmpty() && screen.images.preparingImages == 0 ? null : custom(0, SocialImages.ATTACH_TILE, (u, x, y, w, h) ->
                        screen.images.drawAttachmentStrip(u.g, attachments, x, y, u.mouseX, u.mouseY)),
                screen.actions.editingMessage != null ? screen.actions.editBar() : null,
                row(plain && chat().supportsImages() ? button(screen.imageButton, COMPOSER_H) : null,
                        recording ? custom(0, COMPOSER_H, (u, x, y, w, h) -> screen.voice.drawRecordingBar(u.g, x, y, w, h, u.mouseX, u.mouseY)).grow()
                                : field(screen.chatField, COMPOSER_H, null).grow(),
                        plain && chat().supportsVoice() ? button(screen.micButton, COMPOSER_H) : null,
                        recording ? null : button(screen.emojiButton, COMPOSER_H),
                        button(screen.sendButton, COMPOSER_H)).gap(Space.XS))
                .gap(Space.S).pad(Space.L, Space.S, Space.L, Space.L);
    }

}
