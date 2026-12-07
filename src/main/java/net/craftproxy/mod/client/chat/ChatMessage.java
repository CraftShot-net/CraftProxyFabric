package net.craftproxy.mod.client.chat;

import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * One message of a conversation: a direct message with a friend or a message in a group chat.
 *
 * @param id           unique id (assigned by the service / backend)
 * @param friendId     key of the conversation: the friend's id, or a {@link ChatGroup#key() group key}
 * @param outgoing     {@code true} if the local player sent it
 * @param text         message text (may be empty for image-only messages)
 * @param timestamp    epoch milliseconds
 * @param state        delivery state of outgoing messages
 * @param images       absolute URLs of attached images, never {@code null}
 * @param editedAt     epoch milliseconds of the last edit, 0 when it was never edited
 * @param deleted      {@code true} for a deleted message that only stays as a placeholder (no text, no images)
 * @param senderName   Minecraft name of the sender, {@code null} when unknown (needed in group chats)
 * @param senderUuid   Minecraft UUID of the sender, {@code null} when unknown
 * @param reactions    emoji reactions in the order they were first used, never {@code null}
 */
public record ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                          List<String> images, long editedAt, boolean deleted, String senderName, String senderUuid,
                          List<Reaction> reactions) {
    public enum State {SENDING, SENT, FAILED}

    /** One emoji under a message and who reacted with it. */
    public record Reaction(String emoji, List<Integer> userIds, List<String> usernames) {
        public Reaction {
            userIds = userIds == null ? List.of() : List.copyOf(userIds);
            usernames = usernames == null ? List.of() : List.copyOf(usernames);
        }

        public boolean by(int userId) {
            return userIds.contains(userId);
        }
    }

    public ChatMessage {
        images = images == null || deleted ? List.of() : List.copyOf(images);
        text = text == null || deleted ? "" : text;
        reactions = reactions == null || deleted ? List.of() : List.copyOf(reactions);
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                       List<String> images, long editedAt, boolean deleted, String senderName, String senderUuid) {
        this(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, List.of());
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                       List<String> images, long editedAt, boolean deleted) {
        this(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, null, null);
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                       List<String> images) {
        this(id, friendId, outgoing, text, timestamp, state, images, 0L, false);
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state) {
        this(id, friendId, outgoing, text, timestamp, state, List.of());
    }

    public ChatMessage withState(State state) {
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions);
    }

    public ChatMessage withText(String text, long editedAt) {
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions);
    }

    public ChatMessage withReactions(List<Reaction> reactions) {
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions);
    }

    /** The placeholder that stays in the conversation once the message was deleted. */
    public ChatMessage asDeleted() {
        return new ChatMessage(id, friendId, outgoing, "", timestamp, state, List.of(), 0L, true, senderName, senderUuid);
    }

    public boolean edited() {
        return editedAt > 0;
    }

    public boolean hasImages() {
        return !images.isEmpty();
    }

    /** Whether the message belongs to a group chat instead of a direct conversation. */
    public boolean inGroup() {
        return ChatGroup.isGroupKey(friendId);
    }

    /** Whether {@code other} comes from the same person (bubbles of one sender are grouped together). */
    public boolean sameSender(ChatMessage other) {
        if (other == null || outgoing != other.outgoing) return false;
        if (outgoing || !inGroup()) return true;
        return senderName != null && senderName.equalsIgnoreCase(other.senderName);
    }

    /** One-line text for lists and toasts: image-only messages get a placeholder instead of nothing. */
    public String previewText() {
        if (deleted) return I18n.get("screen.craftproxy.social.chat.deleted");
        if (text != null && !text.isBlank()) return text;
        return hasImages() ? I18n.get("screen.craftproxy.social.chat.attachment") : "";
    }
}
