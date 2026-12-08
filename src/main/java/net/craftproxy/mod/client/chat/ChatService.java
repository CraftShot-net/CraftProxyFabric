package net.craftproxy.mod.client.chat;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Direct messages between friends. The UI only talks to this interface, so a real backend
 * can replace {@link LocalChatService} later through {@link ChatServices#set(ChatService)}.
 * <p>
 * Listeners may be called from any thread; UI code must hop to the render thread itself.
 */
public interface ChatService {
    /** {@code false} while the service is only a local placeholder without a server. */
    boolean isConnected();

    /** Messages of the conversation with {@code friendId}, oldest first. */
    List<ChatMessage> history(int friendId);

    /** Sends a message; the returned future completes with the stored (sent or failed) message. */
    CompletableFuture<ChatMessage> send(int friendId, String text);

    int unreadCount(int friendId);

    void markRead(int friendId);

    /** Called with the friend id whenever a conversation changed (new message, state change). */
    void addListener(Consumer<Integer> listener);

    void removeListener(Consumer<Integer> listener);

    /**
     * Latest message of the conversation for list previews, or {@code null} when there is none.
     * Unlike {@link #history} this must not trigger any loading.
     */
    default ChatMessage lastMessage(int friendId) {
        List<ChatMessage> history = history(friendId);
        return history.isEmpty() ? null : history.get(history.size() - 1);
    }

    /** Epoch millis of the latest activity in the conversation, 0 when there is none (used for sorting). */
    default long lastActivity(int friendId) {
        ChatMessage last = lastMessage(friendId);
        return last == null ? 0L : last.timestamp();
    }

    /** Name of a chat partner known to the service, or {@code null} (fallback for toasts). */
    default String displayName(int friendId) {
        return null;
    }

    /** Total unread messages across all conversations. */
    default int unreadTotal() {
        return 0;
    }

    /** Called when a new incoming message arrives (not for history loads or outgoing messages). */
    default void addIncomingListener(Consumer<ChatMessage> listener) {
    }

    default void removeIncomingListener(Consumer<ChatMessage> listener) {
    }

    /** Maximum message length accepted by {@link #send}. */
    default int maxLength() {
        return 256;
    }

    /** Whether {@link #send(int, String, List)} accepts image attachments. */
    default boolean supportsImages() {
        return false;
    }

    /** Largest attachment in bytes the backend accepts. */
    default int maxImageBytes() {
        return 0;
    }

    /** Most attachments allowed on one message. */
    default int maxImages() {
        return 0;
    }

    /**
     * Sends a message with image attachments; the text may be empty when there is at least one image.
     * Failures complete exceptionally, ideally with a {@link ChatSendException}.
     */
    default CompletableFuture<ChatMessage> send(int friendId, String text, List<ChatAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return send(friendId, text);
        }
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Attachments are not supported"));
    }

    /** Whether voice messages can be sent ({@link #sendVoice}). */
    default boolean supportsVoice() {
        return false;
    }

    /** Longest voice message the backend accepts, in milliseconds. */
    default int maxVoiceMs() {
        return 0;
    }

    /** Sends a voice message (a 16-bit PCM WAV file) of {@code durationMs}. */
    default CompletableFuture<ChatMessage> sendVoice(int friendId, byte[] wav, int durationMs) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Voice messages are not supported"));
    }

    /** Whether chats can be called (voice calls through the relay). */
    default boolean supportsCalls() {
        return false;
    }

    /** Joins the call of chat {@code key}; with {@code ring} the other members get rung. */
    default CompletableFuture<CallGrant> joinCall(int key, boolean ring) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Calls are not supported"));
    }

    /** Tells the other members that the local player cancelled ({@code "cancel"}) or declined ({@code "decline"}) a ring. */
    default void callSignal(int key, String action) {
    }

    /** Called with rings, cancels and declines from others (on any thread). */
    default void addCallListener(Consumer<CallEvent> listener) {
    }

    /** Called when a friend's online status or server changes, pushed live (on any thread). */
    default void addPresenceListener(Consumer<net.craftproxy.mod.client.managers.FriendManager.FriendPresenceDto> listener) {
    }

    /** Whether live pushes arrive right now; without them presence has to be polled. */
    default boolean isPushConnected() {
        return false;
    }

    // --- History and search ---

    /** Whether the chat {@code key} has messages older than the loaded ones. */
    default boolean hasOlder(int key) {
        return false;
    }

    /** Loads the next page of older messages of chat {@code key}; completes with whether any were added. */
    default CompletableFuture<Boolean> loadOlder(int key) {
        return CompletableFuture.completedFuture(false);
    }

    /**
     * Loads older pages of chat {@code key} until the message {@code messageId} is in {@link #history};
     * completes with whether it is there.
     */
    default CompletableFuture<Boolean> loadUntil(int key, String messageId) {
        for (ChatMessage message : history(key)) {
            if (message.id().equals(messageId)) return CompletableFuture.completedFuture(true);
        }
        return CompletableFuture.completedFuture(false);
    }

    /** Whether message text can be searched with {@link #search}. */
    default boolean supportsSearch() {
        return false;
    }

    /**
     * Messages whose text contains {@code query}, newest first: in chat {@code key}, or in every chat with -1.
     * The {@link ChatMessage#friendId()} of each result is the key of its chat.
     */
    default CompletableFuture<List<ChatMessage>> search(String query, int key) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Search is not supported"));
    }

    /** Whether the player may edit and delete their own sent messages. */
    default boolean supportsEditing() {
        return false;
    }

    /**
     * Replaces the text of an own message; completes with the stored message.
     * Failures complete exceptionally, ideally with a {@link ChatSendException}.
     */
    default CompletableFuture<ChatMessage> edit(ChatMessage message, String text) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Editing is not supported"));
    }

    /** Deletes an own message; it stays in the history as a placeholder ({@link ChatMessage#deleted()}). */
    default CompletableFuture<Void> delete(ChatMessage message) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Deleting is not supported"));
    }

    /** Whether the player may react to messages with emoji. */
    default boolean supportsReactions() {
        return false;
    }

    /**
     * Adds the reaction {@code emoji} of the local player to {@code message}, or takes it back when it is
     * already there; completes with the stored message.
     */
    default CompletableFuture<ChatMessage> react(ChatMessage message, String emoji) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Reactions are not supported"));
    }

    /** Why a player or message is reported; the names are what CraftShot's moderation expects. */
    enum ReportReason {
        SPAM, HARASSMENT, INAPPROPRIATE, ILLEGAL, OTHER;

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Whether players and received messages can be reported to the moderators. */
    default boolean supportsReports() {
        return false;
    }

    /** Reports a message someone else sent in one of the player's chats. */
    default CompletableFuture<Void> reportMessage(ChatMessage message, ReportReason reason) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Reports are not supported"));
    }

    /** Reports a player by Minecraft name. */
    default CompletableFuture<Void> reportPlayer(String username, ReportReason reason) {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Reports are not supported"));
    }

    // --- Group chats: addressed by ChatGroup#key() wherever the methods above take a friend id ---

    /** Whether the service has group chats at all. */
    default boolean supportsGroups() {
        return false;
    }

    /** The groups the local player is a member of. */
    default List<ChatGroup> groups() {
        return List.of();
    }

    /** The group with this conversation key, or {@code null}. */
    default ChatGroup group(int key) {
        for (ChatGroup group : groups()) {
            if (group.key() == key) return group;
        }
        return null;
    }

    /** User id of the local player in the chat backend, -1 when unknown. */
    default int myUserId() {
        return -1;
    }

    /** Most members (besides the local player) a new group may have. */
    default int maxGroupMembers() {
        return 0;
    }

    /** Creates a group with these users; completes with the new group's key. */
    default CompletableFuture<Integer> createGroup(String name, List<Integer> userIds) {
        return unsupportedGroups();
    }

    /** Renames a group (owner only). */
    default CompletableFuture<Void> renameGroup(int key, String name) {
        return unsupportedGroups();
    }

    /** Leaves a group; it disappears from {@link #groups()}. */
    default CompletableFuture<Void> leaveGroup(int key) {
        return unsupportedGroups();
    }

    /** Adds a user to a group (owner only). */
    default CompletableFuture<Void> addGroupMember(int key, int userId) {
        return unsupportedGroups();
    }

    /** Removes a member from a group (owner only). */
    default CompletableFuture<Void> removeGroupMember(int key, int userId) {
        return unsupportedGroups();
    }

    /**
     * Hosting a world: reports who plays in it, and those with CraftProxy end up in the world's
     * group chat. Completes with the group's key, or -1 when there is no group (yet).
     */
    default CompletableFuture<Integer> syncWorldGroup(String world, List<java.util.UUID> players) {
        return unsupportedGroups();
    }

    private static <T> CompletableFuture<T> unsupportedGroups() {
        return CompletableFuture.failedFuture(
                new ChatSendException(ChatSendException.Reason.UNSUPPORTED, "Groups are not supported"));
    }
}
