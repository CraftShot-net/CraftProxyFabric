package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;

import java.util.List;
import java.util.Locale;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** Message search: the search bar of the open chat and the results across all chats in the sidebar. */
final class SocialSearch extends SocialPart {
    /** Typing waits this long before it searches. */
    static final long SEARCH_DELAY_MS = 300;

    /** Search bar under the chat header: the hits of the open chat (newest first) and the one shown. */
    boolean chatSearchOpen;
    String chatSearchQuery = "";
    List<ChatMessage> searchHits = List.of();
    int searchIndex = -1;
    boolean searchLoading;
    int searchGeneration;
    /** Message the chat scrolls to as soon as it is laid out (a search hit, maybe still loading). */
    String jumpTo;
    /** Hit to show when the running chat search returns (opened from the sidebar results). */
    String searchFocus;
    /** Results of the sidebar search across all chats. */
    String globalQuery = "";
    List<ChatMessage> globalHits = List.of();
    boolean globalLoading;
    int globalGeneration;
    String typedChatSearch = "", typedGlobalSearch = "";
    long chatSearchTypedAt, globalSearchTypedAt;
    UiTextField chatSearchField;
    UiButton searchButton;
    UiButton searchOlderButton;
    UiButton searchNewerButton;
    UiButton searchCloseButton;

    SocialSearch(SocialScreen screen) {
        super(screen);
    }

    void toggleChatSearch() {
        if (chatSearchOpen) closeChatSearch();
        else openChatSearch();
    }

    /** Opens the search bar of the open chat (Ctrl+F); text still in the field is searched again. */
    void openChatSearch() {
        if (!screen.hasChat() || !chat().supportsSearch()) return;
        chatSearchOpen = true;
        chatSearchField.setVisible(true);
        screen.setFocused(chatSearchField.box);
        String text = chatSearchField.getValue().strip();
        typedChatSearch = text;
        runChatSearch(text);
    }

    void closeChatSearch() {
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
        if (hadFocus && ClientCompat.isVisible(screen.chatField.box)) screen.setFocused(screen.chatField.box);
    }

    /** Searches typed text once the player paused typing (called every frame). */
    void updateSearches() {
        long now = System.currentTimeMillis();
        if (chatSearchOpen) {
            String text = chatSearchField.getValue().strip();
            if (!text.equals(typedChatSearch)) {
                typedChatSearch = text;
                chatSearchTypedAt = now;
            }
            if (!text.equals(chatSearchQuery) && now - chatSearchTypedAt >= SEARCH_DELAY_MS) runChatSearch(text);
        }
        String global = screen.sidebar.sidebarCollapsed || !chat().supportsSearch() ? "" : screen.sidebar.searchName();
        if (!global.equals(typedGlobalSearch)) {
            typedGlobalSearch = global;
            globalSearchTypedAt = now;
        }
        if (!global.equals(globalQuery) && now - globalSearchTypedAt >= SEARCH_DELAY_MS) runGlobalSearch(global);
    }

    void runChatSearch(String query) {
        chatSearchQuery = query;
        int generation = ++searchGeneration;
        searchHits = List.of();
        searchIndex = -1;
        jumpTo = null;
        if (query.length() < 2 || !screen.hasChat()) {
            searchLoading = false;
            return;
        }
        searchLoading = true;
        chat().search(query, screen.selectedFriendId).whenComplete((hits, error) -> minecraft.execute(() -> {
            if (generation != searchGeneration) return;
            searchLoading = false;
            String focus = searchFocus;
            searchFocus = null;
            if (error != null) {
                screen.showNotice(tr("search.failed"), Icon.CLOSE, Theme.DANGER);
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
    void showSearchHit(int index) {
        if (index < 0 || index >= searchHits.size()) return;
        searchIndex = index;
        ChatMessage hit = searchHits.get(index);
        jumpTo = hit.id();
        chat().loadUntil(screen.selectedFriendId, hit.id()).thenAccept(found -> minecraft.execute(() -> {
            if (!found && hit.id().equals(jumpTo)) {
                jumpTo = null;
                screen.showNotice(tr("search.too_old"), Icon.INFO, Theme.WARNING);
            }
        }));
    }

    /** {@code +1} goes to the next older hit, {@code -1} to the next newer one. */
    void stepSearch(int direction) {
        if (searchHits.isEmpty()) return;
        int next = Math.max(0, Math.min(searchHits.size() - 1, searchIndex + direction));
        if (next != searchIndex) showSearchHit(next);
    }

    boolean isSearchHit(ChatMessage message) {
        return chatSearchOpen && chatSearchQuery.length() >= 2 && !message.isCall() && !message.deleted()
                && message.text().toLowerCase(Locale.ROOT).contains(chatSearchQuery.toLowerCase(Locale.ROOT));
    }

    /** Id of the hit the search bar is on, or {@code null}. */
    String currentSearchHit() {
        return chatSearchOpen && searchIndex >= 0 && searchIndex < searchHits.size() ? searchHits.get(searchIndex).id() : null;
    }

    void runGlobalSearch(String query) {
        globalQuery = query;
        int generation = ++globalGeneration;
        globalHits = List.of();
        if (query.length() < 2) {
            globalLoading = false;
            return;
        }
        globalLoading = true;
        chat().search(query, -1).whenComplete((hits, error) -> minecraft.execute(() -> {
            if (generation != globalGeneration) return;
            globalLoading = false;
            globalHits = error == null ? hits : List.of();
        }));
    }

    /** A result of the sidebar search: opens its chat with the search bar on that message. */
    void openSearchHit(ChatMessage hit) {
        String query = globalQuery;
        screen.openConversation(hit.friendId());
        if (screen.selectedFriendId != hit.friendId()) return;
        chatSearchOpen = true;
        chatSearchField.setVisible(true);
        chatSearchField.setValue(query);
        typedChatSearch = query;
        searchFocus = hit.id();
        runChatSearch(query);
    }

    /** Name of chat {@code key} for search results: the friend, the group, or what the chat service knows. */
    String chatNameFor(int key) {
        ChatGroup group = chat().group(key);
        if (group != null) return group.name();
        UserDto friend = screen.friendById(key);
        if (friend != null) return friend.name();
        String name = chat().displayName(key);
        return name != null ? name : "?";
    }

    /** Marks where the searched text appears in a message; brighter in the hit the search bar is on. */
    void drawSearchMarks(Gfx g, SocialMessages.ChatItem item, int bx, int y) {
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
                int x0 = bx + 6 + screen.messages.textWidth(text.substring(starts[i], from));
                int x1 = bx + 6 + screen.messages.textWidth(text.substring(starts[i], to));
                UiRender.fill(g, x0, ty - 1, x1, ty + 9, color);
            }
        }
    }

    void init() {
        chatSearchField = screen.addField(chatSearchField, new UiTextField(font, 100, tr("search.chat_hint"), Icon.SEARCH));
        chatSearchField.setVisible(chatSearchOpen);
        searchButton = UiButton.icon(Icon.SEARCH, UiButton.Style.GHOST, null, this::toggleChatSearch)
                .activeWhen(() -> chatSearchOpen).tooltip(() -> trs("search.chat"));
        searchOlderButton = UiButton.icon(Icon.CHEVRON_UP, UiButton.Style.GHOST, null, () -> stepSearch(1))
                .enabledWhen(() -> searchIndex + 1 < searchHits.size()).tooltip(() -> trs("search.older"));
        searchNewerButton = UiButton.icon(Icon.CHEVRON_DOWN, UiButton.Style.GHOST, null, () -> stepSearch(-1))
                .enabledWhen(() -> searchIndex > 0).tooltip(() -> trs("search.newer"));
        searchCloseButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("search.close"), this::closeChatSearch);
    }

    /** Field, "3 of 12" and the buttons to the next hits. */
    Node bar() {
        boolean searched = chatSearchQuery.length() >= 2;
        Node status = searchLoading ? spinner(30, Theme.TEXT_MUTED) : !searched ? null
                : searchHits.isEmpty() ? text(trs("search.none")).color(Theme.DANGER_HOVER)
                : text(trs("search.count", searchIndex + 1, searchHits.size())).secondary();
        return row(field(chatSearchField, 20, null).grow(), status,
                row(button(searchOlderButton, 18), button(searchNewerButton, 18), button(searchCloseButton, 18)).gap(Space.XS));
    }
}
