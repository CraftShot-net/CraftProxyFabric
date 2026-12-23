package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.FriendManager.FriendPresenceDto;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.managers.FriendManager.WorldInviteDto;
import net.craftproxy.mod.client.social.FriendPresence;
import net.craftproxy.mod.client.social.WorldInvites;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiDialog;

import static net.craftproxy.mod.client.screens.SocialScreen.*;

/** Menus and actions for friends, requests, world invites and other players. */
final class SocialFriendActions extends SocialPart {
    SocialFriendActions(SocialScreen screen) {
        super(screen);
    }

    UserDto findRequest(String name) {
        for (UserDto request : screen.requests) {
            if (request.name().equalsIgnoreCase(name)) return request;
        }
        return null;
    }

    void sendFriendRequest(String name) {
        FriendManager manager = friendManager();
        if (manager == null || name.isEmpty() || screen.sidebar.addButton.loading) return;
        screen.sidebar.addButton.loading = true;
        manager.sendRequestByName(name).thenAccept(success -> minecraft.execute(() -> {
            screen.sidebar.addButton.loading = false;
            if (success) {
                if (screen.sidebar.searchName().equalsIgnoreCase(name)) screen.sidebar.searchField.setValue("");
                screen.sidebar.addHintMode = false;
                screen.showNotice(tr("notice.request_sent", name), Icon.CHECK, Theme.SUCCESS);
            } else {
                screen.showNotice(tr("notice.request_failed", name), Icon.CLOSE, Theme.DANGER);
            }
        })).exceptionally(ex -> {
            minecraft.execute(() -> {
                screen.sidebar.addButton.loading = false;
                screen.showNotice(tr("notice.request_failed", name), Icon.CLOSE, Theme.DANGER);
            });
            return null;
        });
    }

    void openPlayerMenu(String name, int x, int y) {
        ContextMenu menu = new ContextMenu().header(name)
                .add(trs("menu.profile"), Icon.USER, () -> CraftShotScreen.openProfile(name))
                .add(trs("menu.copy_name"), Icon.COPY, () -> screen.copyToClipboard(name));
        if (chat().supportsReports()) menu.separator();
        screen.actions.addReportPlayer(menu, name);
        screen.openContextMenu(menu, x, y);
    }

    /** Why a world invite to {@code friend} is not possible right now, or {@code null}. */
    String inviteBlockReason(UserDto friend) {
        if (friend.isDeveloper()) return trs("developer");
        if (!WorldInvites.isInSingleplayerWorld()) return trs("invite.need_singleplayer");
        if (!screen.presence.isOnline(friend.name())) return trs("invite.offline");
        FriendPresenceDto status = FriendPresence.current(friend.id());
        if (status != null && status.withoutCraftProxy()) return trs("invite.no_craftproxy");
        if (WorldInvites.isOnCooldown(friend.name())) return trs("invite.cooldown");
        return null;
    }

    void inviteFriend(UserDto friend) {
        if (inviteBlockReason(friend) != null) return;
        String name = friend.name();
        screen.showNotice(tr("notice.invite_sending", name), Icon.WORLD, Theme.ACCENT);
        WorldInvites.sendInvite(name, friend.minecraft_uuid(), success -> minecraft.execute(() -> {
            if (success) screen.showNotice(tr("notice.invite_sent", name), Icon.CHECK, Theme.SUCCESS);
            else screen.showNotice(tr("notice.invite_failed", name), Icon.CLOSE, Theme.DANGER);
        }));
    }

    void confirmRemove(UserDto friend) {
        screen.openDialog(new UiDialog(tr(friend.isDeveloper() ? "menu.remove_chat" : "remove.title"),
                tr(friend.isDeveloper() ? "remove.message_chat" : "remove.message", friend.name()), tr("remove.confirm"), true, () -> {
            FriendManager manager = friendManager();
            if (manager == null) return;
            manager.removeFriend(friend.id()).thenAccept(success -> minecraft.execute(() -> {
                if (success) {
                    if (screen.selectedFriendId == friend.id()) screen.selectedFriendId = -1;
                    screen.refreshData();
                    screen.showNotice(tr("notice.removed", friend.name()), Icon.CHECK, Theme.SUCCESS);
                } else {
                    screen.showNotice(tr("notice.remove_failed", friend.name()), Icon.CLOSE, Theme.DANGER);
                }
            })).exceptionally(ex -> {
                minecraft.execute(() -> screen.showNotice(tr("notice.remove_failed", friend.name()), Icon.CLOSE, Theme.DANGER));
                return null;
            });
        }));
    }

    void answerRequest(UserDto request, boolean accept) {
        FriendManager manager = friendManager();
        if (manager == null) return;
        (accept ? manager.acceptRequest(request.id()) : manager.declineRequest(request.id()))
                .thenAccept(success -> minecraft.execute(() -> {
                    if (success) {
                        screen.refreshData();
                        if (accept) screen.showNotice(tr("notice.accepted", request.name()), Icon.CHECK, Theme.SUCCESS);
                        else screen.showNotice(tr("notice.declined", request.name()), Icon.CLOSE, Theme.TEXT_SECONDARY);
                    } else {
                        screen.showNotice(tr("notice.action_failed"), Icon.CLOSE, Theme.DANGER);
                    }
                }))
                .exceptionally(ex -> {
                    minecraft.execute(() -> screen.showNotice(tr("notice.action_failed"), Icon.CLOSE, Theme.DANGER));
                    return null;
                });
    }

    void joinInvite(WorldInviteDto invite) {
        if (minecraft.level != null) {
            screen.openDialog(new UiDialog(tr("join.title"), tr("join.message", invite.worldName(), invite.hostName()),
                    tr("join.confirm"), false, () -> WorldInvites.join(invite)));
        } else {
            WorldInvites.join(invite);
        }
    }

    /** Hides an invite locally; the host is not notified. */
    void dismissInvite(WorldInviteDto invite) {
        FriendManager manager = friendManager();
        if (manager == null) return;
        manager.dismissWorldInvite(invite);
        screen.showNotice(tr("notice.invite_dismissed", invite.hostName()), Icon.CLOSE, Theme.TEXT_SECONDARY);
    }

    void openFriendMenu(UserDto friend, int x, int y) {
        String reason = inviteBlockReason(friend);
        ContextMenu menu = new ContextMenu()
                .header(friend.name())
                .add(trs("menu.message"), Icon.CHAT, () -> screen.selectFriend(friend))
                .add(trs("menu.profile"), Icon.USER, () -> CraftShotScreen.openProfile(friend.name()));
        String server = screen.presence.joinableServer(friend);
        if (server != null) {
            String block = screen.presence.joinServerBlockReason(server);
            menu.add(trs("menu.join_server"), Icon.PLAY, block == null, block, () -> screen.presence.joinFriendServer(friend, server));
        }
        if (!friend.isDeveloper()) menu.add(trs("menu.invite"), Icon.WORLD, reason == null, reason, () -> inviteFriend(friend));
        menu.add(trs("menu.copy_name"), Icon.COPY, () -> screen.copyToClipboard(friend.name()));
        if (server != null) menu.add(trs("menu.copy_server"), Icon.COPY, () -> screen.copyToClipboard(server));
        menu.separator();
        screen.actions.addReportPlayer(menu, friend.name());
        menu.danger(trs(friend.isDeveloper() ? "menu.remove_chat" : "menu.remove"), Icon.USER_REMOVE, () -> confirmRemove(friend));
        screen.openContextMenu(menu, x, y);
    }

    void openRequestMenu(UserDto request, int x, int y) {
        screen.openContextMenu(new ContextMenu()
                .header(request.name())
                .add(trs("request.accept"), Icon.CHECK, () -> answerRequest(request, true))
                .add(trs("menu.copy_name"), Icon.COPY, () -> screen.copyToClipboard(request.name()))
                .separator()
                .danger(trs("request.decline"), Icon.CLOSE, () -> answerRequest(request, false))
                .also(menu -> screen.actions.addReportPlayer(menu, request.name())), x, y);
    }

    void openInviteMenu(WorldInviteDto invite, int x, int y) {
        screen.openContextMenu(new ContextMenu()
                .header(invite.worldName())
                .add(trs("menu.join"), Icon.PLAY, () -> joinInvite(invite))
                .add(trs("menu.copy_address"), Icon.COPY, () -> screen.copyToClipboard(invite.tunnel_ip()))
                .separator()
                .danger(trs("menu.decline_invite"), Icon.CLOSE, () -> dismissInvite(invite)), x, y);
    }
}
