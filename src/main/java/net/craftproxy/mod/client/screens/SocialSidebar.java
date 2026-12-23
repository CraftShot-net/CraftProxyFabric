package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.managers.FriendManager.WorldInviteDto;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.utils.SkinManager;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.craftproxy.mod.client.ui.layout.Text;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** The list on the left: invites, requests, players on this server, and all chats. */
final class SocialSidebar extends SocialPart {
    static final String FILTER_KEY = "social_filter";
    static final String SIDEBAR_KEY = "social_sidebar";
    /** Width of the collapsed sidebar: one column of chat avatars. */
    static final int RAIL_W = 34;
    static final int RAIL_ITEM_H = 26;
    private static final int BUTTON = 18;

    /** CraftProxy players on this server shown in the "here" section, by CraftShot user id. */
    final Map<Integer, ModBadgeManager.BadgeUser> hereById = new HashMap<>();
    // The search field doubles as "add friend" input after the add button focused it.
    boolean addHintMode;
    final Set<String> collapsedSections = new HashSet<>();
    /** Chip above the chat list; remembered across restarts. */
    ChatFilter chatFilter = ClientSettings.getChoice(FILTER_KEY, ChatFilter.ALL);
    /** Sidebar shrunk to a narrow rail of chat avatars, so the chat gets the room; remembered across restarts. */
    boolean sidebarCollapsed = ClientSettings.getChoice(SIDEBAR_KEY, SidebarMode.EXPANDED) == SidebarMode.COLLAPSED;
    UiTextField searchField;
    UiButton sidebarButton;
    UiButton addButton;
    UiButton groupButton;
    final ScrollArea listScroll = new ScrollArea();

    SocialSidebar(SocialScreen screen) {
        super(screen);
    }

    void init() {
        searchField = screen.addField(searchField, new UiTextField(font, 32, tr("search.hint"), Icon.SEARCH));
        searchField.box.setResponder(value -> listScroll.scrollToTop());
        sidebarButton = UiButton.icon(sidebarCollapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_LEFT, UiButton.Style.GHOST, null, this::toggleSidebar)
                .tooltip(() -> trs(sidebarCollapsed ? "sidebar.expand" : "sidebar.collapse"));
        addButton = UiButton.icon(Icon.USER_ADD, UiButton.Style.SECONDARY, null, this::addFromSearch)
                .activeWhen(() -> addHintMode)
                .tooltip(() -> {
                    String name = searchName();
                    if (name.isEmpty()) return trs("add.tooltip");
                    return screen.findFriend(name) != null ? trs("add.tooltip_open", name) : trs("add.tooltip_name", name);
                });
        groupButton = UiButton.icon(Icon.GROUP, UiButton.Style.SECONDARY, null, screen.groups::startCreateGroup)
                .activeWhen(() -> screen.groups.groupView == SocialGroups.GroupView.CREATE)
                .enabledWhen(() -> chat().supportsGroups())
                .tooltip(() -> chat().supportsGroups() ? trs("group.new") : trs("group.unavailable"));
        addHintMode = false;
    }

    /** Width of the sidebar: the rail while collapsed, otherwise about a third of the window. */
    int sidebarWidth() {
        return sidebarCollapsed ? RAIL_W : Math.max(130, Math.min(180, screen.ww * 36 / 100));
    }

    /** Collapses the sidebar to the avatar rail or expands it again; the chat pane takes the freed room. */
    void toggleSidebar() {
        setSidebarCollapsed(!sidebarCollapsed);
    }

    void setSidebarCollapsed(boolean collapsed) {
        if (sidebarCollapsed == collapsed) return;
        sidebarCollapsed = collapsed;
        ClientSettings.setChoice(SIDEBAR_KEY, collapsed ? SidebarMode.COLLAPSED : SidebarMode.EXPANDED);
        screen.sideW = sidebarWidth();
        sidebarButton.setIcon(collapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_LEFT);
        if (collapsed) addHintMode = false;
        listScroll.scrollToTop();
        // Wrapped lines, bubbles and the scroll position follow the new chat width.
        screen.messages.scrollChatToBottom = screen.messages.chatScroll.isAtBottom();
        screen.messages.lastMessageCount = -1;
    }

    String searchName() {
        return searchField == null ? "" : searchField.getValue().trim();
    }

    /** The exact-name friend, else the only friend matching the search, else null. */
    UserDto singleFriendMatch() {
        String name = searchName();
        if (name.isEmpty()) return null;
        UserDto exact = screen.findFriend(name);
        if (exact != null) return exact;
        String q = query();
        UserDto match = null;
        for (UserDto friend : screen.friends) {
            if (!matches(friend.name(), q)) continue;
            if (match != null) return null;
            match = friend;
        }
        return match;
    }

    /**
     * The add button works on the search text: empty focuses the field for typing a name,
     * an existing friend opens the chat, an incoming request gets accepted, anything else
     * sends a friend request.
     */
    void addFromSearch() {
        String name = searchName();
        if (name.isEmpty()) {
            addHintMode = true;
            screen.setFocused(searchField.box);
            return;
        }
        UserDto friend = screen.findFriend(name);
        if (friend != null) {
            screen.selectFriend(friend);
            return;
        }
        UserDto request = screen.people.findRequest(name);
        if (request != null) {
            screen.people.answerRequest(request, true);
            searchField.setValue("");
            return;
        }
        screen.people.sendFriendRequest(name);
    }

    /** Filter chips above the chat list: everything, online friends, or group chats. */
    enum ChatFilter {
        ALL("filter.all"), ONLINE("filter.online"), GROUPS("filter.groups");

        final String key;

        ChatFilter(String key) {
            this.key = key;
        }
    }

    enum SidebarMode {EXPANDED, COLLAPSED}

    /** An entry of the chat list: either a friend or a group. */
    record Chat(int key, String name, UserDto friend, ChatGroup group) {
        Chat(UserDto friend) {
            this(friend.id(), friend.name(), friend, null);
        }

        Chat(ChatGroup group) {
            this(group.key(), group.name(), null, group);
        }
    }

    String query() {
        return searchField == null ? "" : searchField.getValue().trim().toLowerCase(Locale.ROOT);
    }

    static boolean matches(String value, String query) {
        return query.isEmpty() || value.toLowerCase(Locale.ROOT).contains(query);
    }

    /** Everything below the search field, top to bottom. */
    private Node list() {
        Box list = column().pad(0, 0, 0, Space.S);
        if (!loggedIn()) return list.add(hint(trs("empty.not_connected")));
        String q = query();
        // Vanilla hides the field hint while focused, so the add mode explains itself here.
        if (addHintMode && q.isEmpty()) list.add(hint(trs("add.hint")));

        section(list, "invites", trs("section.invites"), Theme.ACCENT, this::inviteRow, screen.worldInvites.stream()
                .filter(i -> matches(i.hostName(), q) || matches(i.worldName(), q)).toList());
        section(list, "requests", trs("section.requests"), Theme.WARNING, this::requestRow, screen.requests.stream()
                .filter(r -> matches(r.name(), q)).toList());
        section(list, "here", trs("section.here"), 0, this::hereRow, playersHere(q));

        List<Chat> chats = chats(q);
        // Only a heading when invites, requests or players here come first.
        if (list.isEmpty()) {
            for (Chat chat : chats) list.add(chatRow(chat));
        } else {
            section(list, "chats", trs(switch (chatFilter) {
                case ALL -> "section.chats";
                case ONLINE -> "section.online";
                case GROUPS -> "section.groups";
            }), 0, this::chatRow, chats);
        }

        if (chatFilter != ChatFilter.ALL) {
            if (chats.isEmpty()) {
                list.add(hint(!q.isEmpty() ? trs("empty.no_match")
                        : chatFilter == ChatFilter.ONLINE ? trs("empty.nobody_online") : trs("empty.no_groups")));
            }
        } else if (list.isEmpty()) {
            // No local match: offer sending a friend request to the typed name.
            list.add(q.isEmpty() ? hint(trs("empty.no_friends")) : addRow(searchName()));
        }
        addMessageHits(list);
        return list;
    }

    private static boolean loggedIn() {
        return friendManager() != null && MCTunnelClient.craftshotToken != null;
    }

    /** CraftProxy players on the same server (badge in the tab list) who are not friends yet. */
    private List<UserDto> playersHere(String q) {
        Set<Integer> known = new HashSet<>();
        for (UserDto friend : screen.friends) known.add(friend.id());
        for (UserDto request : screen.requests) known.add(request.id());
        hereById.clear();
        List<UserDto> here = new ArrayList<>();
        for (ModBadgeManager.BadgeUser user : ModBadgeManager.playersHere()) {
            if (user.isFriend() || known.contains(user.id()) || !matches(user.name(), q)) continue;
            hereById.put(user.id(), user);
            here.add(new UserDto(user.id(), user.name(), user.uuid().toString()));
        }
        return here;
    }

    /** Messages found by the search field, grouped by chat (the chat with the newest hit first). */
    private void addMessageHits(Box list) {
        SocialSearch search = screen.search;
        String typed = searchName();
        if (typed.length() < 2 || !typed.equals(search.globalQuery)) return;
        if (search.globalLoading) {
            list.add(hint(trs("search.searching")));
            return;
        }
        Map<Integer, List<ChatMessage>> byChat = new LinkedHashMap<>();
        for (ChatMessage hit : search.globalHits) byChat.computeIfAbsent(hit.friendId(), k -> new ArrayList<>()).add(hit);
        if (!sectionHeading(list, "messages", trs("section.messages"), search.globalHits.size(), 0)) return;
        byChat.forEach((key, hits) -> {
            list.add(hitChatRow(key, hits.size()));
            for (ChatMessage hit : hits) list.add(hitRow(hit));
        });
    }

    /**
     * Friends and groups in one list like a messenger: newest conversation on top; without
     * messages online friends first, then by name. The search finds a group by a member's name too.
     * The chips narrow it to online friends (AFK at the bottom) or to group chats.
     */
    private List<Chat> chats(String q) {
        ChatService service = chat();
        List<Chat> chats = new ArrayList<>();
        if (chatFilter != ChatFilter.ONLINE) {
            for (ChatGroup group : service.groups()) {
                if (matches(group.name(), q) || group.members().stream().anyMatch(member -> matches(member.name(), q))) chats.add(new Chat(group));
            }
        }
        if (chatFilter != ChatFilter.GROUPS) {
            for (UserDto friend : screen.friends) {
                if (chatFilter == ChatFilter.ONLINE && !screen.presence.isOnline(friend.name())) continue;
                if (matches(friend.name(), q)) chats.add(new Chat(friend));
            }
        }
        Comparator<Chat> order = Comparator.comparingLong((Chat chat) -> service.lastActivity(chat.key())).reversed()
                .thenComparing(chat -> chat.friend() != null && !screen.presence.isOnline(chat.name()))
                .thenComparing(chat -> chat.name().toLowerCase(Locale.ROOT));
        if (chatFilter == ChatFilter.ONLINE) order = Comparator.comparing((Chat chat) -> screen.presence.isAfk(chat.name())).thenComparing(order);
        chats.sort(order);
        return chats;
    }

    // --- Drawing ---

    void draw() {
        int top = screen.headerBottom;
        int bottom = screen.wy + screen.wh - 1;
        UiRender.verticalDivider(ui.g, screen.wx + screen.sideW, top, bottom, Theme.BORDER);
        if (ClientCompat.isVisible(searchField.box) == sidebarCollapsed) searchField.setVisible(!sidebarCollapsed);
        if (sidebarCollapsed) {
            top += ui.draw(railButtons(), screen.wx, top, screen.sideW);
            ui.scroll(listScroll, screen.wx + 1, top, screen.sideW - 1, bottom - top - Space.S, 0, railChats());
            return;
        }
        // Leaving the field ends "add mode".
        if (addHintMode && !searchField.isFocused()) addHintMode = false;
        top += ui.draw(column(
                row(field(searchField, BUTTON, null).grow(), button(groupButton, BUTTON), button(addButton, BUTTON)).gap(Space.S),
                filterChips(screen.sideW - Space.M * 2)).gap(Space.S).pad(Space.M, Space.M, Space.M, Space.S), screen.wx, top, screen.sideW);
        ui.scroll(listScroll, screen.wx + Space.S + Space.XS, top, screen.sideW - Space.M, bottom - top - Space.S, Space.S + Space.XS, list());
    }

    /**
     * Top of the collapsed sidebar: a search button and a badge for requests and invites; both expand it.
     */
    private Node railButtons() {
        Box buttons = column(button("rail:search", null, Icon.SEARCH, UiButton.Style.SECONDARY, false, trs("sidebar.search"), 20, () -> {
            setSidebarCollapsed(false);
            screen.setFocused(searchField.box);
        }));
        int waiting = loggedIn() ? screen.requests.size() + screen.worldInvites.size() : 0;
        if (waiting > 0) {
            buttons.add(badged(button("rail:requests", null, screen.worldInvites.isEmpty() ? Icon.USER_ADD : Icon.WORLD, UiButton.Style.SECONDARY,
                    false, trs("sidebar.waiting", waiting), 20, () -> setSidebarCollapsed(false)), waiting));
        }
        return buttons.gap(Space.S).centered().pad(0, Space.S + Space.XS, 0, Space.S);
    }

    /** One avatar per chat in the usual order, with unread counts; the name is the tooltip. */
    private Node railChats() {
        Box list = column();
        if (!loggedIn()) return list;
        for (Chat chat : chats("")) {
            list.add(clickable(chat, row(badged(avatar(chat, 18), chat().unreadCount(chat.key()))).centered().minHeight(RAIL_ITEM_H)
                    .inset(1).background(0, Space.RADIUS_M).hover("rail:" + chat.key(), Theme.SURFACE_HOVER)
                    .selected(chat.key() == screen.selectedFriendId).tooltip(chat.name())));
        }
        return list;
    }

    /** The "All · Online N · Groups N" chips, sharing the width like a segmented control. */
    private Node filterChips(int width) {
        int online = (int) screen.friends.stream().filter(friend -> friendManager() != null && screen.presence.isOnline(friend.name())).count();
        int groups = friendManager() != null ? chat().groups().size() : 0;
        Node chips = filterChips(online, groups);
        // Too narrow for the counts: show the labels only.
        return chips.width(ui) <= width ? chips : filterChips(0, 0);
    }

    private Node filterChips(int online, int groups) {
        Box chips = row().gap(Space.S);
        for (ChatFilter filter : ChatFilter.values()) {
            boolean selected = filter == chatFilter;
            int count = filter == ChatFilter.ONLINE ? online : filter == ChatFilter.GROUPS ? groups : 0;
            Box chip = row(
                    text(trs(filter.key)).color(selected ? Theme.TEXT_ON_ACCENT : Theme.TEXT_SECONDARY),
                    count == 0 ? null : text(count > 99 ? "99+" : Integer.toString(count)).muted())
                    .gap(Space.S).centered().pad(Space.S, 0).minHeight(14).background(selected ? Theme.ACCENT : Theme.SURFACE, Space.RADIUS_M);
            if (!selected) {
                chip.hover("chip:" + filter.key, Theme.SURFACE_HOVER).onClick(() -> {
                    chatFilter = filter;
                    ClientSettings.setChoice(FILTER_KEY, filter);
                    listScroll.scrollToTop();
                });
            }
            chips.add(chip.stretch());
        }
        return chips;
    }

    // --- Rows ---

    private <T> void section(Box list, String key, String label, int accent, Function<T, Node> row, List<T> entries) {
        if (!sectionHeading(list, key, label, entries.size(), accent)) return;
        for (T entry : entries) list.add(row.apply(entry));
    }

    /** Adds the heading that folds a section; returns whether its entries are shown. */
    private boolean sectionHeading(Box list, String key, String label, int count, int accent) {
        if (count == 0) return false;
        boolean collapsed = collapsedSections.contains(key);
        String number = Integer.toString(count);
        list.add(row(icon(collapsed ? Icon.CHEVRON_RIGHT : Icon.CHEVRON_DOWN, Theme.TEXT_MUTED), text(label).muted(),
                accent != 0 ? tag(number, accent) : text(number).color(Theme.withAlpha(Theme.TEXT_MUTED, 0xB0)))
                .gap(Space.S).pad(Space.XS, 0).minHeight(18).inset(1).background(0, Space.RADIUS_M).hover("section:" + key, Theme.SURFACE)
                .onClick(() -> {
                    if (!collapsedSections.remove(key)) collapsedSections.add(key);
                }));
        return !collapsed;
    }

    private static Node hint(String text) {
        return column(text(text).muted().wrap().centered()).pad(Space.M);
    }

    private Node avatar(Chat chat, int size) {
        return chat.group() != null ? screen.groups.avatar(chat.group(), size)
                : chat.friend().isDeveloper() ? head(skin(chat.friend()), size)
                : head(skin(chat.friend()), size, screen.presence.statusColor(chat.name()));
    }

    private Box clickable(Chat chat, Box row) {
        return row.onClick(() -> screen.selectChat(chat.key(), chat.name())).onMenu((x, y) -> {
            if (chat.group() != null) screen.groups.openGroupMenu(chat.group(), x, y);
            else screen.people.openFriendMenu(chat.friend(), x, y);
        });
    }

    private Node chatRow(Chat chat) {
        SocialPresence presence = screen.presence;
        boolean selected = chat.key() == screen.selectedFriendId;
        boolean online = chat.group() != null || presence.isOnline(chat.name());
        int unread = chat().unreadCount(chat.key());
        ChatMessage last = chat().lastMessage(chat.key());
        Text subtitle;
        if (last != null) {
            String who = last.outgoing() ? trs("chat.you_prefix")
                    : chat.group() != null && last.senderName() != null ? last.senderName() + ": " : "";
            subtitle = text(who + last.previewText()).color(unread > 0 ? Theme.TEXT_SECONDARY : Theme.TEXT_MUTED);
        } else if (chat.group() != null) {
            subtitle = text(screen.groups.memberSummary(chat.group())).muted();
        } else if (chat.friend().isDeveloper()) {
            subtitle = text(trs("developer")).color(Theme.ACCENT_HOVER);
        } else if (online) {
            subtitle = text(presence.onlineText(chat.name())).color(Theme.mix(presence.statusColor(chat.name()), Theme.TEXT_MUTED, 0.35F));
        } else {
            String seen = presence.lastSeenText(chat.name());
            subtitle = text(seen != null ? seen : trs("status.offline")).muted();
        }
        return clickable(chat, listRow("chat:" + chat.key(), selected, avatar(chat, 18),
                text(chat.name()).color(online || selected ? Theme.TEXT : Theme.TEXT_SECONDARY), subtitle, badge(unread)));
    }

    private Node requestRow(UserDto request) {
        return listRow("request:" + request.id(), false, head(skin(request), 18), text(request.name()), text(trs("request.subtitle")).muted(),
                smallButton("accept:" + request.id(), Icon.CHECK, UiButton.Style.SUCCESS, trs("request.accept"),
                        () -> screen.people.answerRequest(request, true)),
                smallButton("decline:" + request.id(), Icon.CLOSE, UiButton.Style.DANGER, trs("request.decline"),
                        () -> screen.people.answerRequest(request, false)))
                .onMenu((x, y) -> screen.people.openRequestMenu(request, x, y));
    }

    /** A CraftProxy player on the same server: add as friend, or message them if they allow it. */
    private Node hereRow(UserDto user) {
        ModBadgeManager.BadgeUser badge = hereById.get(user.id());
        boolean requested = badge.isRequested();
        return listRow("here:" + user.id(), user.id() == screen.selectedFriendId, head(skin(user), 18), text(user.name()),
                text(trs(requested ? "here.requested" : "here.subtitle")).muted(),
                !badge.can_dm() ? null : smallButton("here-dm:" + user.id(), Icon.CHAT, UiButton.Style.SECONDARY, trs("menu.message"),
                        () -> screen.selectFriend(user)),
                requested ? null : smallButton("here-add:" + user.id(), Icon.USER_ADD, UiButton.Style.SUCCESS, trs("here.add"), () -> {
                    screen.people.sendFriendRequest(user.name());
                    ModBadgeManager.markRequested(badge.uuid());
                }))
                .onClick(badge.can_dm() ? () -> screen.selectFriend(user) : null)
                .onMenu((x, y) -> screen.people.openPlayerMenu(user.name(), x, y));
    }

    private Node inviteRow(WorldInviteDto invite) {
        String key = invite.hostName() + "|" + invite.worldName() + "|" + invite.tunnel_ip();
        return column(listRow("invite:" + key, false, head(SkinManager.getSkinAsyncPublic(invite.hostName()).get().texture(), 18),
                text(invite.worldName()), text(trs("invite.from", invite.hostName())).secondary(),
                button("join:" + key, tr("invite.join"), null, UiButton.Style.PRIMARY, false, null, 14, () -> screen.people.joinInvite(invite)))
                .background(Theme.SURFACE, Space.RADIUS_M).border(Theme.BORDER_STRONG)
                .onMenu((x, y) -> screen.people.openInviteMenu(invite, x, y))).pad(0, Space.XS);
    }

    /** "No friend named X" plus a button that sends X a friend request. */
    private Node addRow(String name) {
        // Name on its own line: the sidebar is too narrow for "No friend named <16 chars>".
        return column(text(trs("empty.no_friend_named")).muted().centered(), text(name).centered(),
                button("add-request", tr("add.request_button"), Icon.USER_ADD, UiButton.Style.PRIMARY, addButton.loading, null, BUTTON,
                        () -> screen.people.sendFriendRequest(name))).gap(Space.S).pad(Space.S, Space.M);
    }

    /** Name of a chat above its search results. */
    private Node hitChatRow(int key, int count) {
        String name = screen.search.chatNameFor(key);
        ChatGroup group = chat().group(key);
        UserDto friend = screen.friendById(key);
        return row(group != null ? screen.groups.avatar(group, 10) : head(skin(name, friend != null ? friend.minecraft_uuid() : null), 10),
                text(name).secondary().grow(), text(Integer.toString(count)).muted()).gap(Space.S).pad(Space.S);
    }

    /** One found message: who wrote it and when, and the text around the match. */
    private Node hitRow(ChatMessage hit) {
        String who = hit.outgoing() ? trs("search.you") : hit.senderName() != null ? hit.senderName() : "?";
        return column(row(text(who).grow(), text(hitTime(hit.timestamp())).muted()),
                text(snippet(hit.text(), screen.search.globalQuery)).secondary())
                .gap(Space.XS).pad(Space.S + Space.XS, Space.S).inset(1).background(0, Space.RADIUS_M).hover("hit:" + hit.id(), Theme.SURFACE_HOVER)
                .onClick(() -> screen.search.openSearchHit(hit));
    }

    /** "14:02" today, otherwise the date. */
    static String hitTime(long millis) {
        LocalDate day = SocialMessages.dateOf(millis);
        if (day.equals(LocalDate.now())) {
            return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(SocialMessages.TIME_FORMAT);
        }
        return day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT));
    }

    /** The text from a little before the first match on, so the match is visible in a narrow row. */
    static String snippet(String text, String query) {
        String flat = text.replace('\n', ' ');
        int at = flat.toLowerCase(Locale.ROOT).indexOf(query.toLowerCase(Locale.ROOT));
        if (at <= 12 || flat.length() != flat.toLowerCase(Locale.ROOT).length()) return flat;
        return "…" + flat.substring(at - 10);
    }
}
