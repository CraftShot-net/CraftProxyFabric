package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.utils.SkinManager;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** Creating and managing group chats; takes the place of the chat while it is open. */
final class SocialGroups extends SocialPart {

    GroupView groupView;
    /** Friends ticked for a new group. */
    final Set<Integer> groupPicks = new HashSet<>();
    boolean groupBusy;
    UiTextField groupNameField;
    UiButton groupSaveButton;
    UiButton groupCloseButton;
    final ScrollArea groupScroll = new ScrollArea();

    SocialGroups(SocialScreen screen) {
        super(screen);
    }

    /** The chat pane shows the group editor instead of a chat: a new group, or members and name of the selected one. */
    enum GroupView {CREATE, MANAGE}

    boolean isGroupOwner(ChatGroup group) {
        return group != null && group.isOwner(chat().myUserId());
    }

    /** Shows the "new group" view in the chat pane: a name and the friends to put in. */
    void startCreateGroup() {
        if (!chat().supportsGroups()) return;
        screen.actions.stopEditing();
        screen.selection.clearTextSelection();
        if (screen.selectedFriendId >= 0) screen.drafts.put(screen.selectedFriendId, screen.chatField.getValue());
        groupView = GroupView.CREATE;
        groupPicks.clear();
        groupNameField.setValue("");
        groupScroll.scrollToTop();
        screen.pane.chatAppear.set(0.0F);
        screen.setFocused(groupNameField.box);
    }

    /** Members and settings of {@code group} in the chat pane (rename and members for the owner). */
    void openGroupManage(ChatGroup group) {
        if (group == null) return;
        if (screen.selectedFriendId != group.key()) screen.selectChat(group.key(), group.name());
        screen.actions.stopEditing();
        screen.selection.clearTextSelection();
        groupView = GroupView.MANAGE;
        groupNameField.setValue(group.name());
        groupScroll.scrollToTop();
        screen.pane.chatAppear.set(0.0F);
        screen.setFocused(null);
    }

    void closeGroupView() {
        if (groupView == null) return;
        groupView = null;
        groupPicks.clear();
        groupNameField.setVisible(false);
        screen.pane.chatAppear.set(0.0F);
        if (screen.hasChat()) screen.setFocused(screen.chatField.box);
    }

    boolean canSubmitGroupView() {
        if (groupBusy || groupView == null) return false;
        if (groupView == GroupView.CREATE) {
            return groupPicks.size() >= 2 && groupPicks.size() <= chat().maxGroupMembers();
        }
        ChatGroup group = screen.selectedGroup();
        String name = groupNameField.getValue().strip();
        return isGroupOwner(group) && !name.isEmpty() && !name.equals(group.name());
    }

    /** Creates the new group, or saves the new name of the managed one. */
    void submitGroupView() {
        if (!canSubmitGroupView()) return;
        String name = groupNameField.getValue().strip();
        groupBusy = true;
        if (groupView == GroupView.CREATE) {
            List<Integer> members = List.copyOf(groupPicks);
            chat().createGroup(name, members).whenComplete((key, error) -> minecraft.execute(() -> {
                groupBusy = false;
                if (error != null) {
                    screen.showNotice(tr("notice.group_create_failed"), Icon.CLOSE, Theme.DANGER);
                    return;
                }
                ChatGroup group = chat().group(key);
                screen.selectChat(key, group != null ? group.name() : name);
                screen.showNotice(tr("notice.group_created"), Icon.CHECK, Theme.SUCCESS);
            }));
            return;
        }
        ChatGroup group = screen.selectedGroup();
        chat().renameGroup(group.key(), name).whenComplete((ignored, error) -> minecraft.execute(() -> {
            groupBusy = false;
            if (error != null) {
                screen.showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            if (screen.selectedFriendId == group.key()) screen.chatField.setHint(tr("chat.hint", name));
            screen.showNotice(tr("notice.group_renamed", name), Icon.CHECK, Theme.SUCCESS);
        }));
    }

    void addGroupMember(ChatGroup group, UserDto friend) {
        if (groupBusy) return;
        groupBusy = true;
        chat().addGroupMember(group.key(), friend.id()).whenComplete((ignored, error) -> minecraft.execute(() -> {
            groupBusy = false;
            if (error != null) screen.showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
            else screen.showNotice(tr("notice.group_member_added", friend.name()), Icon.CHECK, Theme.SUCCESS);
        }));
    }

    void confirmRemoveMember(ChatGroup group, ChatGroup.Member member) {
        screen.openDialog(new UiDialog(tr("group.remove_member.title"), tr("group.remove_member.message", member.name(), group.name()),
                tr("group.remove_member.confirm"), true, () -> {
            groupBusy = true;
            chat().removeGroupMember(group.key(), member.id()).whenComplete((ignored, error) -> minecraft.execute(() -> {
                groupBusy = false;
                if (error != null) screen.showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                else screen.showNotice(tr("notice.group_member_removed", member.name()), Icon.CHECK, Theme.TEXT_SECONDARY);
            }));
        }));
    }

    void confirmLeave(ChatGroup group) {
        Component message = group.world()
                ? tr("group.leave.message_world", group.name())
                : tr("group.leave.message", group.name());
        screen.openDialog(new UiDialog(tr("group.leave.title"), message, tr("group.leave.confirm"), true,
                () -> chat().leaveGroup(group.key()).whenComplete((ignored, error) -> minecraft.execute(() -> {
                    if (error != null) {
                        screen.showNotice(tr("notice.group_action_failed"), Icon.CLOSE, Theme.DANGER);
                        return;
                    }
                    if (screen.selectedFriendId == group.key()) {
                        closeGroupView();
                        screen.drafts.remove(group.key());
                        screen.selectedFriendId = -1;
                    }
                    screen.showNotice(tr("notice.group_left", group.name()), Icon.CHECK, Theme.TEXT_SECONDARY);
                }))));
    }

    void openGroupMenu(ChatGroup group, int x, int y) {
        screen.openContextMenu(new ContextMenu()
                .header(group.name())
                .add(trs("menu.message"), Icon.CHAT, () -> screen.selectChat(group.key(), group.name()))
                .add(trs(isGroupOwner(group) ? "group.manage" : "group.members"), Icon.GROUP, () -> openGroupManage(group))
                .add(trs("group.copy_name"), Icon.COPY, () -> screen.copyToClipboard(group.name()))
                .separator()
                .danger(trs("group.leave"), Icon.CLOSE, () -> confirmLeave(group)), x, y);
    }

    /** Friends sorted by name, for the group views. */
    List<UserDto> friendsByName() {
        List<UserDto> sorted = new ArrayList<>(screen.friends);
        sorted.removeIf(UserDto::isDeveloper);
        sorted.sort(Comparator.comparing(friend -> friend.name().toLowerCase(Locale.ROOT)));
        return sorted;
    }

    /** "You, Ari, Bella" (as far as it fits where it is drawn). */
    String memberSummary(ChatGroup group) {
        StringBuilder text = new StringBuilder(trs("group.you"));
        for (ChatGroup.Member member : group.members()) text.append(", ").append(member.name());
        return text.toString();
    }

    /**
     * Avatar of a group: the world icon for world groups, otherwise the heads of two members,
     * one over the other's corner (like a group in a messenger).
     */
    void drawGroupAvatar(Gfx g, ChatGroup group, int x, int y, int size, int bg) {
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

    void init() {
        groupNameField = screen.addField(groupNameField, new UiTextField(font, 100, tr("group.name_hint"), Icon.PENCIL));
        groupSaveButton = new UiButton(tr("group.create"), Icon.CHECK, UiButton.Style.PRIMARY, this::submitGroupView)
                .enabledWhen(this::canSubmitGroupView);
        groupCloseButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("group.close"), this::closeGroupView);
    }

    Node avatar(ChatGroup group, int size) {
        return custom(size, size, (u, x, y, w, h) -> drawGroupAvatar(u.g, group, x, y, size, u.surface));
    }

    /** The "new group" or "group members" view that replaces the chat while it is open. */
    void draw(int px, int pw, ChatGroup group) {
        boolean create = groupView == GroupView.CREATE;
        Node avatar = create ? iconTile(Icon.GROUP, 22, Theme.ACCENT_DIM, Theme.ACCENT_HOVER) : avatar(group, 22);
        String subtitle = create ? "group.new_subtitle"
                : group.world() ? "group.world_subtitle" : isGroupOwner(group) ? "group.owner_subtitle" : "group.member_subtitle";
        int y = screen.headerBottom;
        y += screen.pane.drawHeader(avatar, create ? trs("group.new_title") : group.name(), text(trs(subtitle)).muted(), null, null,
                button(groupCloseButton, 18));

        if (ClientCompat.isVisible(groupNameField.box)) {
            groupSaveButton.setLabel(tr(create ? "group.create" : "group.save"));
            groupSaveButton.loading = groupBusy;
            y += ui.draw(row(field(groupNameField, 18, null).grow(), button(groupSaveButton, 18)).pad(Space.L, Space.M, Space.L, 0), px, y, pw);
        }
        y += Space.S;
        ui.scroll(groupScroll, px + Space.M, y, pw - Space.M - Space.S, screen.wy + screen.wh - Space.S - y, create ? friendPicker() : members(group));
    }

    private Node friendPicker() {
        int max = chat().maxGroupMembers();
        List<UserDto> friends = friendsByName();
        Box list = column(sectionLabel(trs("group.pick_section", groupPicks.size(), max)));
        if (friends.isEmpty()) list.add(column(text(trs("group.no_friends")).muted().centered()).pad(Space.M));
        for (UserDto friend : friends) {
            boolean picked = groupPicks.contains(friend.id());
            list.add(listRow("pick:" + friend.id(), false, head(skin(friend), 16),
                    text(friend.name()).color(picked ? Theme.TEXT : Theme.TEXT_SECONDARY), null, checkbox(picked)).onPress(() -> {
                        if (groupPicks.remove(friend.id())) return;
                        if (groupPicks.size() >= max) screen.showNotice(tr("notice.group_full", max), Icon.GROUP, Theme.WARNING);
                        else groupPicks.add(friend.id());
                    }));
        }
        return list;
    }

    private Node members(ChatGroup group) {
        boolean owner = isGroupOwner(group);
        Box list = column(sectionLabel(trs("group.members_section", group.members().size() + 1)));
        String me = minecraft.getUser().getName();
        UUID myUuid = minecraft.getUser().getProfileId();
        list.add(memberRow(group, chat().myUserId(), me, trs("group.you_named", me), myUuid == null ? null : myUuid.toString(), null));
        for (ChatGroup.Member member : group.members()) {
            // A friend in the group: a click opens the direct chat.
            UserDto friend = screen.friendById(member.id());
            list.add(memberRow(group, member.id(), member.name(), member.name(), member.uuid(),
                    !owner ? null : smallButton("remove:" + member.id(), Icon.USER_REMOVE, UiButton.Style.DANGER, trs("group.remove_member"),
                            () -> confirmRemoveMember(group, member)))
                    .onClick(friend == null ? null : () -> screen.selectFriend(friend))
                    .onMenu((x, y) -> screen.people.openPlayerMenu(member.name(), x, y)));
        }
        List<UserDto> addable = owner ? friendsByName().stream().filter(friend -> !group.hasMember(friend.id())).toList() : List.of();
        if (!addable.isEmpty()) list.add(sectionLabel(trs("group.add_section")));
        for (UserDto friend : addable) {
            list.add(listRow("add:" + friend.id(), false, head(skin(friend), 16), text(friend.name()), null,
                    smallButton("add-button:" + friend.id(), Icon.PLUS, UiButton.Style.SUCCESS, trs("group.add_member"), () -> addGroupMember(group, friend))));
        }
        return list.add(row(button("leave", tr("group.leave"), Icon.CLOSE, UiButton.Style.DANGER, false, null, 18, () -> confirmLeave(group)))
                .pad(Space.S, Space.L));
    }

    private Box memberRow(ChatGroup group, int id, String name, String label, String uuid, Node action) {
        return listRow("member:" + id, false, head(skin(name, uuid), 16), text(label), null,
                group.isOwner(id) ? tag(trs("group.owner_tag"), Theme.ACCENT) : null, action);
    }

    private static Node sectionLabel(String label) {
        return column(text(label).muted()).pad(Space.S);
    }
}
