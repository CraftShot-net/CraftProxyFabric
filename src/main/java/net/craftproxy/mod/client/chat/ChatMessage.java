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
 * @param voiceUrl     absolute URL of an attached voice message (16-bit PCM WAV), {@code null} when there is none
 * @param voiceMs      length of the voice message in milliseconds, 0 when unknown
 * @param call         call log entry instead of a message (who did it is the sender), {@code null} for messages
 */
public record ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                          List<String> images, long editedAt, boolean deleted, String senderName, String senderUuid,
                          List<Reaction> reactions, String voiceUrl, int voiceMs, Call call) {
    public enum State {SENDING, SENT, FAILED}

    /** What happened in a call of the chat; the sender of the entry is who did it. */
    public enum CallEvent {STARTED, ACCEPTED, DECLINED, MISSED, ENDED}

    /**
     * A call log entry.
     *
     * @param event           what happened
     * @param durationSeconds length of an ended call, 0 otherwise
     */
    public record Call(CallEvent event, int durationSeconds) {
        /** Only a missed call is news: it counts as unread and shows a toast, the rest of the log stays quiet. */
        public boolean quiet() {
            return event != CallEvent.MISSED;
        }
    }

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
        if (deleted) {
            voiceUrl = null;
            voiceMs = 0;
        }
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                       List<String> images, long editedAt, boolean deleted, String senderName, String senderUuid,
                       List<Reaction> reactions, String voiceUrl, int voiceMs) {
        this(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions, voiceUrl, voiceMs, null);
    }

    public ChatMessage(String id, int friendId, boolean outgoing, String text, long timestamp, State state,
                       List<String> images, long editedAt, boolean deleted, String senderName, String senderUuid,
                       List<Reaction> reactions) {
        this(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions, null, 0);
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
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions, voiceUrl, voiceMs, call);
    }

    public ChatMessage withText(String text, long editedAt) {
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions, voiceUrl, voiceMs, call);
    }

    public ChatMessage withReactions(List<Reaction> reactions) {
        return new ChatMessage(id, friendId, outgoing, text, timestamp, state, images, editedAt, deleted, senderName, senderUuid, reactions, voiceUrl, voiceMs, call);
    }

    /** The placeholder that stays in the conversation once the message was deleted. */
    public ChatMessage asDeleted() {
        return new ChatMessage(id, friendId, outgoing, "", timestamp, state, List.of(), 0L, true, senderName, senderUuid);
    }

    public boolean edited() {
        return editedAt > 0;
    }

    public boolean isCall() {
        return call != null;
    }

    public boolean hasVoice() {
        return voiceUrl != null;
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
        if (other == null || outgoing != other.outgoing || isCall() || other.isCall()) return false;
        if (outgoing || !inGroup()) return true;
        return senderName != null && senderName.equalsIgnoreCase(other.senderName);
    }

    /** One-line text for lists and toasts: image-only messages get a placeholder instead of nothing. */
    public String previewText() {
        if (deleted) return I18n.get("screen.craftproxy.social.chat.deleted");
        if (call != null) return callText();
        if (text != null && !text.isBlank()) return text;
        if (hasVoice()) return I18n.get("screen.craftproxy.social.chat.voice");
        return hasImages() ? I18n.get("screen.craftproxy.social.chat.attachment") : "";
    }

    /**
     * Line of a call log entry: "You started a call", "Missed call from Ari", "Call ended · 12:34".
     * Without the sender's name (list previews of direct chats) the text leaves the name out.
     */
    public String callText() {
        if (call == null) return "";
        String key = "screen.craftproxy.social.call_log." + call.event().name().toLowerCase(java.util.Locale.ROOT);
        String text;
        if (call.event() == CallEvent.ENDED) {
            text = I18n.get(key);
            int s = call.durationSeconds();
            if (s > 0) {
                String length = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                        : String.format("%d:%02d", s / 60, s % 60);
                text += " · " + length;
            }
        } else if (outgoing) {
            text = I18n.get(key + ".you");
        } else {
            text = senderName != null ? I18n.get(key + ".other", senderName) : I18n.get(key + ".anonymous");
        }
        return text;
    }
}
