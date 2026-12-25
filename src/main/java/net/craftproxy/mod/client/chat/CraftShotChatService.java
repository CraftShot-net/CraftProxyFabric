package net.craftproxy.mod.client.chat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.dto.ReverbConfigDto;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.minecraft.client.resources.language.I18n;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Direct messages backed by the CraftShot API ({@code /api/v2/messages/*}).
 * <p>
 * The interface is synchronous for rendering, so everything is cached in memory:
 * <ul>
 *     <li>the conversation list (unread counts, last message preview, last activity) is polled
 *     right after login and then every {@value #LIST_POLL_SECONDS}s (every {@value #LIVE_POLL_SECONDS}s
 *     while pushes arrive), so badges and sorting work without opening any chat;</li>
 *     <li>the full history is only loaded for conversations that are actually opened;</li>
 *     <li>Reverb pushes new messages instantly, polling stays as a fallback.</li>
 * </ul>
 * All state changes from the network run on the single poller thread.
 */
public class CraftShotChatService implements ChatService, AutoCloseable {
    private static final Gson GSON = new Gson();
    private static final int MAX_LENGTH = 2000;
    /** Backend validation: {@code attachments.* image|max:5120} (KiB) and at most 10 files. */
    private static final int MAX_IMAGE_BYTES = 5120 * 1024;
    private static final int MAX_IMAGES = 10;
    /** Backend validation: {@code voice file|max:4096} (KiB), {@code voice_duration max:120000}. */
    private static final int MAX_VOICE_BYTES = 4096 * 1024;
    private static final int MAX_VOICE_MS = 60_000;
    /** Backend validation of {@code conversations/init}: {@code user_ids max:20}, {@code name max:100}. */
    private static final int MAX_GROUP_MEMBERS = 20;
    private static final int MAX_GROUP_NAME = 100;
    private static final long ACTIVE_POLL_SECONDS = 3;
    private static final long LIST_POLL_SECONDS = 15;
    /** While every change is pushed: only a safety net. */
    private static final long LIVE_POLL_SECONDS = 900;
    /** {@code before_id} larger than any message id: the backend then returns the newest page. */
    private static final int NEWEST_PAGE = Integer.MAX_VALUE;
    private static final Comparator<ChatMessage> BY_ID = Comparator.comparingLong(m -> parseId(m.id()));

    private final HttpUtils api;
    private final String baseUrl;
    private final int myUserId;
    private final Map<Integer, Conversation> conversations = new ConcurrentHashMap<>();
    private final Map<Integer, String> names = new ConcurrentHashMap<>();
    /** Group chats by {@link ChatGroup#key()}; their conversations live in {@link #conversations} under the same key. */
    private final Map<Integer, ChatGroup> groups = new ConcurrentHashMap<>();
    private final List<Consumer<Integer>> listeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<ChatMessage>> incomingListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<CallEvent>> callListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<FriendManager.FriendPresenceDto>> presenceListeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService poller;
    private final ReverbClient reverb;
    private volatile int activeFriendId = -1;
    private volatile boolean synced;
    private volatile boolean closed;
    // Poller thread only
    private long listPolledAt;
    /** The last list came through and said that its changes are pushed. */
    private boolean listLive;
    private long activePolledAt;
    private int activePolledFriendId = -1;
    private final AtomicBoolean refreshQueued = new AtomicBoolean();

    public CraftShotChatService(String baseUrl, String token, int myUserId) {
        this(baseUrl, token, myUserId, null);
    }

    public CraftShotChatService(String baseUrl, String token, int myUserId, ReverbConfigDto reverbConfig) {
        this.api = new HttpUtils(baseUrl).authToken(token)
                .onUnauthorized(MCTunnelClient::onCraftshotUnauthorized);
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.myUserId = myUserId;
        this.poller = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "CraftShotChat");
            thread.setDaemon(true);
            return thread;
        });
        // List first and immediately: it feeds the unread badge on the title screen.
        this.poller.scheduleWithFixedDelay(this::pollConversationsIfDue, 0, LIST_POLL_SECONDS, TimeUnit.SECONDS);
        this.poller.scheduleWithFixedDelay(this::pollActiveIfDue, 1, ACTIVE_POLL_SECONDS, TimeUnit.SECONDS);

        this.reverb = reverbConfig != null && reverbConfig.isComplete()
                ? new ReverbClient(reverbConfig, baseUrl, token, myUserId, this::onReverbEvent, this::onReverbSubscribed)
                : null;
    }

    @Override
    public boolean isConnected() {
        return !closed;
    }

    @Override
    public List<ChatMessage> history(int friendId) {
        // Friends without a conversation stay without one until the first message is sent.
        Conversation conversation = conversations.get(friendId);
        if (conversation == null) {
            return List.of();
        }
        if (!conversation.loaded) {
            loadHistory(conversation, friendId);
        }
        return conversation.messages;
    }

    @Override
    public ChatMessage lastMessage(int friendId) {
        Conversation conversation = conversations.get(friendId);
        if (conversation == null) {
            return null;
        }
        List<ChatMessage> messages = conversation.messages;
        return messages.isEmpty() ? conversation.preview : messages.get(messages.size() - 1);
    }

    @Override
    public long lastActivity(int friendId) {
        Conversation conversation = conversations.get(friendId);
        return conversation == null ? 0L : conversation.lastActivity;
    }

    @Override
    public String displayName(int friendId) {
        ChatGroup group = groups.get(friendId);
        return group != null ? group.name() : names.get(friendId);
    }

    @Override
    public CompletableFuture<ChatMessage> send(int friendId, String text) {
        return send(friendId, text, List.of());
    }

    @Override
    public CompletableFuture<ChatMessage> send(int friendId, String text, List<ChatAttachment> attachments) {
        List<ChatAttachment> files = attachments == null ? List.of() : List.copyOf(attachments);
        String trimmed = text == null ? "" : text.strip();
        if (trimmed.isEmpty() && files.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Empty message"));
        }
        if (files.size() > MAX_IMAGES) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Too many attachments"));
        }
        for (ChatAttachment file : files) {
            if (file.data().length > MAX_IMAGE_BYTES) {
                return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.TOO_LARGE, "Attachment too large"));
            }
        }
        if (trimmed.length() > MAX_LENGTH) {
            trimmed = trimmed.substring(0, MAX_LENGTH);
        }
        final String content = trimmed;

        return post(friendId, path -> {
            if (files.isEmpty()) {
                return api.post(path, Map.of("content", content));
            }
            List<HttpUtils.FilePart> parts = new ArrayList<>();
            for (ChatAttachment file : files) {
                parts.add(new HttpUtils.FilePart("attachments[]", file.fileName(), file.mimeType(), file.data()));
            }
            return api.postMultipart(path, content.isEmpty() ? Map.of() : Map.of("content", content), parts);
        });
    }

    @Override
    public boolean supportsCalls() {
        return true;
    }

    @Override
    public CompletableFuture<CallGrant> joinCall(int key, boolean ring) {
        return CompletableFuture.supplyAsync(() -> {
            Conversation conversation = ensureConversation(key);
            HttpUtils.Response raw;
            try {
                raw = api.post("/api/v2/messages/" + conversation.conversationId + "/call", Map.of("ring", ring));
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            if (!raw.isSuccessful()) {
                throw new ChatSendException(raw.status() == 403 ? ChatSendException.Reason.FORBIDDEN
                        : raw.status() == 429 ? ChatSendException.Reason.RATE_LIMITED
                        : ChatSendException.Reason.FAILED, "Call failed (" + raw.status() + ")");
            }
            CallGrantDto dto = raw.as(CallGrantDto.class);
            if (dto == null || dto.token() == null || dto.key() == null || dto.host() == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Call failed");
            }
            return new CallGrant(key, dto.host(), dto.port(), dto.token(),
                    java.util.Base64.getDecoder().decode(dto.key()), dto.user_id());
        });
    }

    @Override
    public void callSignal(int key, String action) {
        Conversation conversation = conversations.get(key);
        if (conversation == null) return;
        CompletableFuture.runAsync(() -> {
            try {
                api.post("/api/v2/messages/" + conversation.conversationId + "/call/signal", Map.of("action", action));
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    public void addCallListener(Consumer<CallEvent> listener) {
        callListeners.add(listener);
    }

    @Override
    public void addPresenceListener(Consumer<FriendManager.FriendPresenceDto> listener) {
        presenceListeners.add(listener);
    }

    @Override
    public boolean isPushConnected() {
        return reverb != null && reverb.isConnected();
    }

    /** {@code presence.updated}: a mutual or DM partner went online or offline or changed servers. */
    private void onPresenceEvent(JsonObject payload) {
        if (!payload.has("user_id") || !payload.has("is_online")) return;
        FriendManager.FriendPresenceDto presence = GSON.fromJson(payload, FriendManager.FriendPresenceDto.class);
        for (Consumer<FriendManager.FriendPresenceDto> listener : presenceListeners) {
            try {
                listener.accept(presence);
            } catch (Exception e) {
                System.out.println("[CraftProxy] Presence listener failed: " + e);
            }
        }
    }

    /** {@code call.ring} / {@code call.signal}: rings, cancels and declines of other members. */
    private void onCallEvent(String event, JsonObject payload) {
        if (!payload.has("conversation_id")) return;
        int conversationId = payload.get("conversation_id").getAsInt();
        boolean ring = event.equals("call.ring");
        JsonObject who = payload.has(ring ? "caller" : "user") && payload.get(ring ? "caller" : "user").isJsonObject()
                ? payload.getAsJsonObject(ring ? "caller" : "user") : null;
        if (who == null || !who.has("id")) return;
        int userId = who.get("id").getAsInt();
        String username = who.has("username") && !who.get("username").isJsonNull() ? who.get("username").getAsString() : "?";
        String uuid = who.has("uuid") && !who.get("uuid").isJsonNull() ? who.get("uuid").getAsString() : null;
        boolean group = payload.has("group") && payload.get("group").getAsBoolean();
        String chatName = payload.has("name") && !payload.get("name").isJsonNull() ? payload.get("name").getAsString() : null;

        int key = friendIdForConversation(conversationId);
        if (key < 0) {
            for (ChatGroup g : groups.values()) {
                if (g.conversationId() == conversationId) key = g.key();
            }
        }
        if (key < 0 && !group) {
            // A direct chat that was never opened here: its key is the other player's id.
            key = userId;
            conversations.putIfAbsent(key, new Conversation(conversationId));
        }
        if (key < 0) return;
        CallEvent.Type type = ring ? CallEvent.Type.RING
                : "decline".equals(payload.has("action") ? payload.get("action").getAsString() : "") ? CallEvent.Type.DECLINE
                : CallEvent.Type.CANCEL;
        CallEvent callEvent = new CallEvent(type, key, group, chatName, userId, username, uuid);
        for (Consumer<CallEvent> listener : callListeners) {
            try {
                listener.accept(callEvent);
            } catch (Exception e) {
                System.out.println("[CraftProxy] Call listener failed: " + e);
            }
        }
    }

    @Override
    public boolean supportsVoice() {
        return true;
    }

    @Override
    public int maxVoiceMs() {
        return MAX_VOICE_MS;
    }

    @Override
    public CompletableFuture<ChatMessage> sendVoice(int friendId, byte[] wav, int durationMs) {
        if (wav == null || wav.length == 0) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Empty voice message"));
        }
        if (wav.length > MAX_VOICE_BYTES) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.TOO_LARGE, "Voice message too large"));
        }
        return post(friendId, path -> api.postMultipart(path,
                Map.of("voice_duration", String.valueOf(Math.max(1, durationMs))),
                List.of(new HttpUtils.FilePart("voice", "voice.wav", "audio/wav", wav))));
    }

    private interface Request {
        HttpUtils.Response send(String path) throws HttpUtils.HttpUtilsException;
    }

    /** Posts a new message to the conversation with {@code friendId} and stores the answer. */
    private CompletableFuture<ChatMessage> post(int friendId, Request request) {
        return CompletableFuture.supplyAsync(() -> {
            Conversation conversation = ensureConversation(friendId);
            String path = "/api/v2/messages/" + conversation.conversationId;
            HttpUtils.Response raw;
            try {
                raw = request.send(path);
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }

            if (!raw.isSuccessful()) {
                throw new ChatSendException(failureReason(raw), "Message could not be sent (" + raw.status() + ")");
            }
            SendResponse response = raw.as(SendResponse.class);
            if (response == null || !response.success() || response.message() == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Message could not be sent");
            }

            ChatMessage message = toChatMessage(response.message(), friendId);
            if (appendIfNew(conversation, response.message(), friendId)) {
                notifyListeners(friendId);
            }
            return message;
        });
    }

    @Override
    public boolean supportsEditing() {
        return true;
    }

    @Override
    public CompletableFuture<ChatMessage> edit(ChatMessage message, String text) {
        String content = text == null ? "" : text.strip();
        if (content.length() > MAX_LENGTH) {
            content = content.substring(0, MAX_LENGTH);
        }
        if (!message.outgoing() || message.deleted() || parseId(message.id()) < 0
                || (content.isEmpty() && !message.hasImages())) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Message cannot be edited"));
        }
        final String newText = content;
        int friendId = message.friendId();
        return CompletableFuture.supplyAsync(() -> {
            Conversation conversation = conversations.get(friendId);
            if (conversation == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Unknown conversation");
            }
            HttpUtils.Response raw;
            try {
                raw = api.patch(messagePath(conversation, message), Map.of("content", newText));
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            if (!raw.isSuccessful()) {
                throw new ChatSendException(failureReason(raw), "Message could not be edited (" + raw.status() + ")");
            }
            SendResponse response = raw.as(SendResponse.class);
            ChatMessage stored = response != null && response.message() != null
                    ? toChatMessage(response.message(), friendId)
                    : message.withText(newText, System.currentTimeMillis());
            if (updateMessage(conversation, message.id(), existing -> stored)) {
                notifyListeners(friendId);
            }
            return stored;
        });
    }

    @Override
    public CompletableFuture<Void> delete(ChatMessage message) {
        if (!message.outgoing() || message.deleted() || parseId(message.id()) < 0) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Message cannot be deleted"));
        }
        int friendId = message.friendId();
        return CompletableFuture.runAsync(() -> {
            Conversation conversation = conversations.get(friendId);
            if (conversation == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Unknown conversation");
            }
            HttpUtils.Response raw;
            try {
                raw = api.delete(messagePath(conversation, message));
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            // 404: already gone (deleted elsewhere), the placeholder is right either way.
            if (!raw.isSuccessful() && raw.status() != 404) {
                throw new ChatSendException(failureReason(raw), "Message could not be deleted (" + raw.status() + ")");
            }
            if (updateMessage(conversation, message.id(), ChatMessage::asDeleted)) {
                notifyListeners(friendId);
            }
        });
    }

    @Override
    public boolean supportsReactions() {
        return true;
    }

    @Override
    public CompletableFuture<ChatMessage> react(ChatMessage message, String emoji) {
        if (message.deleted() || parseId(message.id()) < 0 || emoji == null || emoji.isBlank()) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Cannot react to this message"));
        }
        int friendId = message.friendId();
        return CompletableFuture.supplyAsync(() -> {
            Conversation conversation = conversations.get(friendId);
            if (conversation == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Unknown conversation");
            }
            HttpUtils.Response raw;
            try {
                raw = api.post(messagePath(conversation, message) + "/reactions", Map.of("emoji", emoji));
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            if (!raw.isSuccessful()) {
                throw new ChatSendException(failureReason(raw), "Reaction failed (" + raw.status() + ")");
            }
            SendResponse response = raw.as(SendResponse.class);
            if (response == null || response.message() == null) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Reaction failed");
            }
            ChatMessage stored = toChatMessage(response.message(), friendId);
            // Only the reactions: a reaction never changes the text, and the cached message may be a placeholder.
            if (updateMessage(conversation, message.id(), existing -> existing.withReactions(stored.reactions()))) {
                notifyListeners(friendId);
            }
            return stored;
        });
    }

    @Override
    public boolean supportsReports() {
        return true;
    }

    @Override
    public CompletableFuture<Void> reportMessage(ChatMessage message, ReportReason reason) {
        if (message.outgoing() || parseId(message.id()) < 0) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Cannot report this message"));
        }
        return report("message", message.id(), reason);
    }

    @Override
    public CompletableFuture<Void> reportPlayer(String username, ReportReason reason) {
        return report("user", username, reason);
    }

    /** Goes to CraftShot's moderation, which posts it to the moderators' Discord channel. */
    private CompletableFuture<Void> report(String type, String key, ReportReason reason) {
        return CompletableFuture.runAsync(() -> {
            HttpUtils.Response raw;
            try {
                raw = api.post("/api/v2/report", Map.of("type", type, "key", key, "reason", reason.key()));
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            if (!raw.isSuccessful()) {
                throw new ChatSendException(raw.status() == 429 ? ChatSendException.Reason.RATE_LIMITED
                        : ChatSendException.Reason.FAILED, "Report failed (" + raw.status() + ")");
            }
        });
    }

    private static String messagePath(Conversation conversation, ChatMessage message) {
        return "/api/v2/messages/" + conversation.conversationId + "/message/" + message.id();
    }

    /** Maps an error response of the send endpoint to something the player can act on. */
    private static ChatSendException.Reason failureReason(HttpUtils.Response response) {
        String body = response.body() == null ? "" : response.body();
        return switch (response.status()) {
            // 413 comes from the web server before Laravel even sees the upload.
            case 413 -> ChatSendException.Reason.TOO_LARGE;
            case 403 -> ChatSendException.Reason.FORBIDDEN;
            case 429 -> ChatSendException.Reason.RATE_LIMITED;
            // Laravel validation: "attachments.0 ... greater than 5120 kilobytes" or "... must be an image".
            case 422 -> body.contains("kilobytes") ? ChatSendException.Reason.TOO_LARGE
                    : body.contains("attachments") ? ChatSendException.Reason.UNSUPPORTED
                    : ChatSendException.Reason.FAILED;
            default -> ChatSendException.Reason.FAILED;
        };
    }

    @Override
    public int unreadCount(int friendId) {
        Conversation conversation = conversations.get(friendId);
        return conversation == null ? 0 : conversation.unread.get();
    }

    @Override
    public void markRead(int friendId) {
        activeFriendId = friendId;

        Conversation conversation = conversations.get(friendId);
        if (conversation == null) {
            return;
        }
        // Only talk to the server when something was actually unread; the social screen
        // calls this on every conversation change.
        if (conversation.unread.getAndSet(0) > 0) {
            sendReadReceipt(conversation);
            notifyListeners(friendId);
        }
        if (!conversation.loaded) {
            loadHistory(conversation, friendId);
        }
    }

    @Override
    public int maxLength() {
        return MAX_LENGTH;
    }

    @Override
    public boolean supportsImages() {
        return true;
    }

    @Override
    public int maxImageBytes() {
        return MAX_IMAGE_BYTES;
    }

    @Override
    public int maxImages() {
        return MAX_IMAGES;
    }

    // --- groups ---

    @Override
    public boolean supportsGroups() {
        return true;
    }

    @Override
    public List<ChatGroup> groups() {
        return List.copyOf(groups.values());
    }

    @Override
    public ChatGroup group(int key) {
        return groups.get(key);
    }

    @Override
    public int myUserId() {
        return myUserId;
    }

    @Override
    public int maxGroupMembers() {
        return MAX_GROUP_MEMBERS;
    }

    @Override
    public CompletableFuture<Integer> createGroup(String name, List<Integer> userIds) {
        List<Integer> ids = userIds == null ? List.of() : userIds.stream().distinct().filter(id -> id != myUserId).toList();
        // One other user would make the backend open the direct conversation instead.
        if (ids.size() < 2 || ids.size() > MAX_GROUP_MEMBERS) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "A group needs 2 to " + MAX_GROUP_MEMBERS + " members"));
        }
        String groupName = trimName(name);
        return CompletableFuture.supplyAsync(() -> {
            Map<String, Object> body = groupName.isEmpty()
                    ? Map.of("user_ids", ids)
                    : Map.of("user_ids", ids, "name", groupName);
            HttpUtils.Response raw = call(() -> api.post("/api/v2/messages/conversations/init", body));
            InitResponse response = raw.as(InitResponse.class);
            if (response == null || response.conversation_id() <= 0) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, "Group could not be created");
            }
            int key = ChatGroup.keyOf(response.conversation_id());
            // The same members already had a group: it comes back, under the name asked for.
            ChatGroup existing = groups.get(key);
            if (existing != null && !groupName.isEmpty() && !groupName.equals(existing.name()) && existing.isOwner(myUserId)) {
                call(() -> api.patch("/api/v2/messages/" + response.conversation_id() + "/name", Map.of("name", groupName)));
            }
            refreshListNow();
            return key;
        });
    }

    @Override
    public CompletableFuture<Void> renameGroup(int key, String name) {
        String groupName = trimName(name);
        ChatGroup group = groups.get(key);
        if (group == null || groupName.isEmpty()) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Unknown group or empty name"));
        }
        return CompletableFuture.runAsync(() -> {
            call(() -> api.patch("/api/v2/messages/" + group.conversationId() + "/name", Map.of("name", groupName)));
            ChatGroup current = groups.get(key);
            if (current != null) {
                groups.put(key, new ChatGroup(key, current.conversationId(), groupName, current.ownerId(), current.world(), current.members()));
                notifyListeners(key);
            }
        });
    }

    @Override
    public CompletableFuture<Void> leaveGroup(int key) {
        ChatGroup group = groups.get(key);
        if (group == null) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.runAsync(() -> {
            HttpUtils.Response raw = request(() -> api.post("/api/v2/messages/" + group.conversationId() + "/leave", Map.of()));
            // 404: not a member any more anyway.
            if (!raw.isSuccessful() && raw.status() != 404) {
                throw new ChatSendException(failureReason(raw), "Could not leave the group (" + raw.status() + ")");
            }
            forgetGroup(key);
        });
    }

    @Override
    public CompletableFuture<Void> addGroupMember(int key, int userId) {
        ChatGroup group = groups.get(key);
        if (group == null) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Unknown group"));
        }
        return CompletableFuture.runAsync(() -> {
            call(() -> api.post("/api/v2/messages/" + group.conversationId() + "/members", Map.of("user_id", userId)));
            refreshListNow();
        });
    }

    @Override
    public CompletableFuture<Void> removeGroupMember(int key, int userId) {
        ChatGroup group = groups.get(key);
        if (group == null) {
            return CompletableFuture.failedFuture(new ChatSendException(ChatSendException.Reason.FAILED, "Unknown group"));
        }
        return CompletableFuture.runAsync(() -> {
            call(() -> api.delete("/api/v2/messages/" + group.conversationId() + "/members/" + userId));
            refreshListNow();
        });
    }

    @Override
    public CompletableFuture<Integer> syncWorldGroup(String world, List<java.util.UUID> players) {
        List<String> uuids = players.stream().map(java.util.UUID::toString).toList();
        return CompletableFuture.supplyAsync(() -> {
            HttpUtils.Response raw = call(() -> api.post("/api/v2/world-groups/sync", Map.of("world", world, "players", uuids)));
            WorldSyncResponse response = raw.as(WorldSyncResponse.class);
            if (response == null || response.conversation_id() == null) {
                return -1;
            }
            int key = ChatGroup.keyOf(response.conversation_id());
            if (response.added() > 0 || !groups.containsKey(key)) {
                refreshListNow();
            }
            return key;
        });
    }

    private static String trimName(String name) {
        String trimmed = name == null ? "" : name.strip();
        return trimmed.length() > MAX_GROUP_NAME ? trimmed.substring(0, MAX_GROUP_NAME) : trimmed;
    }

    /** Runs a request; network errors become a {@link ChatSendException}. */
    private static HttpUtils.Response request(java.util.function.Supplier<HttpUtils.Response> call) {
        try {
            return call.get();
        } catch (HttpUtils.HttpUtilsException e) {
            throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
        }
    }

    /** Like {@link #request}, but an error status fails as well. */
    private static HttpUtils.Response call(java.util.function.Supplier<HttpUtils.Response> call) {
        HttpUtils.Response raw = request(call);
        if (!raw.isSuccessful()) {
            throw new ChatSendException(failureReason(raw), "Request failed (" + raw.status() + ")");
        }
        return raw;
    }

    /** Reloads the conversation list on the poller thread and waits for it (members, new groups). */
    private void refreshListNow() {
        try {
            poller.submit(() -> pollConversations(false)).get(10, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // The regular poll picks it up.
        }
    }

    @Override
    public void addListener(Consumer<Integer> listener) {
        listeners.add(listener);
    }

    @Override
    public void removeListener(Consumer<Integer> listener) {
        listeners.remove(listener);
    }

    @Override
    public int unreadTotal() {
        int total = 0;
        for (Conversation conversation : conversations.values()) {
            total += conversation.unread.get();
        }
        return total;
    }

    @Override
    public void addIncomingListener(Consumer<ChatMessage> listener) {
        incomingListeners.add(listener);
    }

    @Override
    public void removeIncomingListener(Consumer<ChatMessage> listener) {
        incomingListeners.remove(listener);
    }

    @Override
    public void close() {
        closed = true;
        poller.shutdownNow();
        if (reverb != null) {
            reverb.close();
        }
    }

    // --- push ---

    /** The chat list changed; a short wait turns several changes into one request. */
    private void refreshSoon() {
        if (!refreshQueued.compareAndSet(false, true)) return;
        poller.schedule(() -> {
            refreshQueued.set(false);
            pollConversations(false);
            pollActive(); // The player may have written on the website
        }, 250, TimeUnit.MILLISECONDS);
    }

    /** Pushes arrive (again): load once what happened while they did not (Reverb thread). */
    private void onReverbSubscribed() {
        try {
            poller.execute(() -> {
                pollConversations(true);
                activePolledAt = 0;
                pollActiveIfDue();
            });
        } catch (RejectedExecutionException ignored) {
            // Service closed.
        }
        if (FriendManager.isInitialized()) FriendManager.getInstance().onPushConnected();
    }

    /** Called on the Reverb thread; the event is applied on the poller thread. */
    private void onReverbEvent(String event, JsonObject payload) {
        if (payload == null) {
            return;
        }
        try {
            switch (event) {
                case "message.sent" -> {
                    MessageDto message = payload.has("message") ? GSON.fromJson(payload.get("message"), MessageDto.class) : null;
                    if (message != null) {
                        poller.execute(() -> applyPushed(message, true));
                    }
                }
                case "message.updated" -> {
                    MessageDto message = payload.has("message") ? GSON.fromJson(payload.get("message"), MessageDto.class) : null;
                    if (message != null) {
                        poller.execute(() -> applyUpdate(message));
                    }
                }
                case "message.deleted" -> {
                    if (payload.has("conversation_id") && payload.has("message_id")) {
                        int conversationId = payload.get("conversation_id").getAsInt();
                        String messageId = payload.get("message_id").getAsString();
                        poller.execute(() -> applyDelete(conversationId, messageId));
                    }
                }
                case "call.ring", "call.signal" -> onCallEvent(event, payload);
                case "presence.updated" -> onPresenceEvent(payload);
                case "conversations.updated" -> refreshSoon();
                case "friends.updated" -> {
                    if (FriendManager.isInitialized()) FriendManager.getInstance().onFriendsChanged();
                }
                case "world-invites.updated" -> {
                    if (FriendManager.isInitialized()) FriendManager.getInstance().onWorldInvitesChanged();
                }
                default -> {
                }
            }
        } catch (RejectedExecutionException ignored) {
            // Service closed.
        } catch (Exception e) {
            System.out.println("[CraftProxy] Invalid chat push: " + e.getMessage());
        }
    }

    /** An edited message (or changed reactions): only messages already in the cache change. */
    private void applyUpdate(MessageDto message) {
        int friendId = friendIdForConversation(message.conversation_id());
        if (friendId < 0) {
            return;
        }
        ChatMessage updated = toChatMessage(message, friendId);
        if (updateMessage(conversations.get(friendId), updated.id(), existing -> updated)) {
            notifyListeners(friendId);
        }
    }

    private void applyDelete(int conversationId, String messageId) {
        int friendId = friendIdForConversation(conversationId);
        if (friendId < 0) {
            return;
        }
        Conversation conversation = conversations.get(friendId);
        boolean changed = updateMessage(conversation, messageId,
                message -> message.deleted() ? message : message.asDeleted());
        ChatMessage preview = conversation.preview;
        if (preview != null && preview.id().equals(messageId) && !preview.deleted()) {
            conversation.preview = preview.asDeleted();
            changed = true;
        }
        if (changed) {
            notifyListeners(friendId);
        }
    }

    /** Replaces the cached message with {@code id}; returns true when it changed. */
    private static boolean updateMessage(Conversation conversation, String id, UnaryOperator<ChatMessage> change) {
        if (conversation == null) {
            return false;
        }
        synchronized (conversation) {
            List<ChatMessage> updated = new ArrayList<>(conversation.messages);
            for (int i = 0; i < updated.size(); i++) {
                ChatMessage existing = updated.get(i);
                if (existing.id().equals(id)) {
                    ChatMessage replacement = change.apply(existing);
                    if (replacement.equals(existing)) {
                        return false;
                    }
                    updated.set(i, replacement);
                    conversation.replaceMessages(updated);
                    return true;
                }
            }
        }
        return false;
    }

    private void applyPushed(MessageDto message, boolean firstAttempt) {
        int friendId = friendIdForConversation(message.conversation_id());
        if (friendId < 0) {
            // First message of a conversation we did not know yet: refresh the list once.
            // The refreshed unread count already includes this message.
            if (firstAttempt) {
                pollConversations(false);
                applyPushed(message, false);
            }
            return;
        }
        onNewMessage(conversations.get(friendId), message, friendId, firstAttempt);
    }

    /** Stores a newly received message and updates unread count, read receipt and toast. */
    private void onNewMessage(Conversation conversation, MessageDto message, int friendId, boolean countUnread) {
        if (!appendIfNew(conversation, message, friendId)) {
            return;
        }
        // A message deleted before it was ever seen only shows up as a placeholder, without a toast.
        // The call log stays quiet except for missed calls (the ring already had its toast).
        ChatMessage.Call call = toCall(message.call());
        if (message.sender_id() != myUserId && !Boolean.TRUE.equals(message.deleted()) && (call == null || !call.quiet())) {
            if (!ChatGroup.isGroupKey(friendId) && message.sender() != null && message.sender().username() != null) {
                names.put(friendId, message.sender().username());
            }
            if (isVisible(friendId)) {
                sendReadReceipt(conversation);
                ChatNotifications.showWhileAway(toChatMessage(message, friendId));
            } else {
                // The list may have counted this message before its push got here
                if (countUnread && message.id() > conversation.countedUpTo) {
                    conversation.unread.incrementAndGet();
                }
                if (message.id() > conversation.toastedUpTo) fireIncoming(toChatMessage(message, friendId));
            }
        }
        notifyListeners(friendId);
    }

    /** True when the conversation is currently visible in the open social screen. */
    private boolean isVisible(int friendId) {
        return friendId == activeFriendId && isScreenOpen();
    }

    private static boolean isScreenOpen() {
        return FriendManager.isInitialized() && FriendManager.getInstance().isScreenOpen();
    }

    private int friendIdForConversation(int conversationId) {
        for (Map.Entry<Integer, Conversation> entry : conversations.entrySet()) {
            if (entry.getValue().conversationId == conversationId) {
                return entry.getKey();
            }
        }
        return -1;
    }

    // --- background loading ---

    private Conversation ensureConversation(int friendId) {
        Conversation existing = conversations.get(friendId);
        if (existing != null) {
            return existing;
        }
        if (ChatGroup.isGroupKey(friendId)) {
            throw new ChatSendException(ChatSendException.Reason.FORBIDDEN, "Not a member of this group");
        }

        InitResponse response = api
                .post("/api/v2/messages/conversations/init", Map.of("user_ids", List.of(friendId)))
                .as(InitResponse.class);

        if (response == null || response.conversation_id() <= 0) {
            throw new IllegalStateException("Could not open conversation");
        }

        Conversation created = new Conversation(response.conversation_id());
        Conversation raced = conversations.putIfAbsent(friendId, created);
        return raced != null ? raced : created;
    }

    private void loadHistory(Conversation conversation, int friendId) {
        synchronized (conversation) {
            if (conversation.loading || conversation.loaded) {
                return;
            }
            conversation.loading = true;
        }

        CompletableFuture.runAsync(() -> {
            try {
                MessagesResponse response = api
                        .get("/api/v2/messages/conversations/" + conversation.conversationId
                                + "/messages?include_deleted=1&before_id=" + NEWEST_PAGE)
                        .as(MessagesResponse.class);

                if (response != null && response.messages() != null) {
                    conversation.hasOlder = !Boolean.FALSE.equals(response.has_more()) && !response.messages().isEmpty();
                    List<ChatMessage> loaded = new ArrayList<>();
                    for (MessageDto message : response.messages()) {
                        loaded.add(toChatMessage(message, friendId));
                    }
                    synchronized (conversation) {
                        // Keep messages pushed while the request was running.
                        long newestLoaded = loaded.isEmpty() ? 0 : parseId(loaded.get(loaded.size() - 1).id());
                        for (ChatMessage existing : conversation.messages) {
                            if (parseId(existing.id()) > newestLoaded) {
                                loaded.add(existing);
                            }
                        }
                        conversation.replaceMessages(loaded);
                    }
                }
                conversation.loaded = true;
                notifyListeners(friendId);
            } catch (Exception ignored) {
                // Keep the conversation unloaded so the next call retries.
            } finally {
                conversation.loading = false;
            }
        });
    }

    @Override
    public boolean hasOlder(int key) {
        Conversation conversation = conversations.get(key);
        return conversation != null && conversation.loaded && conversation.hasOlder;
    }

    @Override
    public CompletableFuture<Boolean> loadOlder(int key) {
        Conversation conversation = conversations.get(key);
        if (conversation == null || !conversation.loaded || !conversation.hasOlder || conversation.loadingOlder) {
            return CompletableFuture.completedFuture(false);
        }
        return CompletableFuture.supplyAsync(() -> fetchOlder(conversation, key));
    }

    @Override
    public CompletableFuture<Boolean> loadUntil(int key, String messageId) {
        Conversation conversation = conversations.get(key);
        long target = parseId(messageId);
        if (conversation == null || target < 0) {
            return CompletableFuture.completedFuture(false);
        }
        return CompletableFuture.supplyAsync(() -> {
            // The newest page first, if the chat was never opened.
            for (int wait = 0; !conversation.loaded && wait < 100; wait++) {
                loadHistory(conversation, key);
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            // At most 40 pages (2000 messages) back.
            for (int page = 0; page < 40; page++) {
                List<ChatMessage> messages = conversation.messages;
                if (!messages.isEmpty() && parseId(messages.get(0).id()) <= target) {
                    return messages.stream().anyMatch(m -> m.id().equals(messageId));
                }
                if (!conversation.hasOlder || !fetchOlder(conversation, key)) {
                    break;
                }
            }
            return conversation.messages.stream().anyMatch(m -> m.id().equals(messageId));
        });
    }

    /** Loads the page before the oldest loaded message (blocking); returns whether messages were added. */
    private boolean fetchOlder(Conversation conversation, int key) {
        synchronized (conversation.olderLock) {
            conversation.loadingOlder = true;
            try {
                List<ChatMessage> current = conversation.messages;
                if (current.isEmpty() || !conversation.hasOlder) {
                    return false;
                }
                MessagesResponse response = api
                        .get("/api/v2/messages/conversations/" + conversation.conversationId
                                + "/messages?include_deleted=1&before_id=" + parseId(current.get(0).id()))
                        .as(MessagesResponse.class);
                if (response == null || response.messages() == null) {
                    return false;
                }
                conversation.hasOlder = Boolean.TRUE.equals(response.has_more()) && !response.messages().isEmpty();
                if (response.messages().isEmpty()) {
                    return false;
                }
                synchronized (conversation) {
                    Set<String> known = new HashSet<>();
                    List<ChatMessage> merged = new ArrayList<>(conversation.messages);
                    for (ChatMessage message : merged) known.add(message.id());
                    for (MessageDto dto : response.messages()) {
                        if (known.add(String.valueOf(dto.id()))) merged.add(toChatMessage(dto, key));
                    }
                    merged.sort(BY_ID);
                    conversation.replaceMessages(merged);
                }
                notifyListeners(key);
                return true;
            } catch (Exception e) {
                return false;
            } finally {
                conversation.loadingOlder = false;
            }
        }
    }

    @Override
    public boolean supportsSearch() {
        return true;
    }

    @Override
    public CompletableFuture<List<ChatMessage>> search(String query, int key) {
        String q = query == null ? "" : query.strip();
        if (q.length() < 2) {
            return CompletableFuture.completedFuture(List.of());
        }
        Conversation only = key >= 0 ? conversations.get(key) : null;
        if (key >= 0 && only == null) {
            // A chat without any message yet.
            return CompletableFuture.completedFuture(List.of());
        }
        return CompletableFuture.supplyAsync(() -> {
            String path = "/api/v2/messages/search?q=" + java.net.URLEncoder.encode(q.length() > 100 ? q.substring(0, 100) : q,
                    java.nio.charset.StandardCharsets.UTF_8) + (only != null ? "&conversation_id=" + only.conversationId : "");
            HttpUtils.Response raw;
            try {
                raw = api.get(path);
            } catch (HttpUtils.HttpUtilsException e) {
                throw new ChatSendException(ChatSendException.Reason.FAILED, e.getMessage());
            }
            if (!raw.isSuccessful()) {
                throw new ChatSendException(failureReason(raw), "Search failed (" + raw.status() + ")");
            }
            SearchResponse response = raw.as(SearchResponse.class);
            List<ChatMessage> results = new ArrayList<>();
            if (response == null || response.results() == null) {
                return results;
            }
            for (SearchResultDto hit : response.results()) {
                int chatKey = searchKey(hit);
                if (chatKey < 0) continue;
                SenderDto sender = hit.sender();
                results.add(new ChatMessage(String.valueOf(hit.id()), chatKey, hit.sender_id() == myUserId,
                        hit.content() == null ? "" : hit.content(), parseTimestamp(hit.created_at(), 0L), ChatMessage.State.SENT,
                        List.of(), 0L, false, sender == null ? null : sender.username(), sender == null ? null : sender.uuid()));
            }
            return results;
        });
    }

    /** Key of the chat a search result belongs to; a direct chat not known yet gets registered (like a ring). */
    private int searchKey(SearchResultDto hit) {
        int key = friendIdForConversation(hit.conversation_id());
        if (key >= 0) return key;
        SearchConversationDto chat = hit.conversation();
        if (chat == null) return -1;
        if ("group".equalsIgnoreCase(chat.type())) {
            return ChatGroup.keyOf(hit.conversation_id());
        }
        OtherUserDto other = chat.other_user();
        if (other == null) return -1;
        if (other.username() != null) names.put(other.id(), other.username());
        conversations.putIfAbsent(other.id(), new Conversation(hit.conversation_id()));
        return other.id();
    }

    /** Fetches new messages of the open conversation (fallback when Reverb is down). */
    private void pollActive() {
        if (closed || !isScreenOpen()) {
            return;
        }
        int friendId = activeFriendId;
        Conversation conversation = friendId < 0 ? null : conversations.get(friendId);
        if (conversation == null) {
            return;
        }
        if (!conversation.loaded) {
            loadHistory(conversation, friendId);
            return;
        }

        try {
            MessagesResponse response = api
                    .get("/api/v2/messages/conversations/" + conversation.conversationId
                            + "/messages?include_deleted=1&since_id=" + conversation.lastMessageId)
                    .as(MessagesResponse.class);
            if (response == null) {
                return;
            }
            if (response.messages() != null) {
                for (MessageDto message : response.messages()) {
                    onNewMessage(conversation, message, friendId, true);
                }
            }
            if (response.deleted_ids() != null && !response.deleted_ids().isEmpty()) {
                // Deleted messages stay as placeholders, like they come from the history.
                boolean changed = false;
                for (Integer id : Set.copyOf(response.deleted_ids())) {
                    changed |= updateMessage(conversation, String.valueOf(id),
                            message -> message.deleted() ? message : message.asDeleted());
                }
                if (changed) {
                    notifyListeners(friendId);
                }
            }
        } catch (Exception ignored) {
            // Network hiccup; the next poll retries.
        }
    }

    /** Pushes arrive, the backend sends every change that way, and the list is loaded. */
    private boolean isLive() {
        return listLive && isPushConnected();
    }

    private void pollConversationsIfDue() {
        long now = System.currentTimeMillis();
        if (isLive() && now - listPolledAt < LIVE_POLL_SECONDS * 1000) {
            return;
        }
        pollConversations(false);
    }

    private void pollActiveIfDue() {
        long now = System.currentTimeMillis();
        int friendId = isScreenOpen() ? activeFriendId : -1;
        // A chat that was just opened is always checked once
        if (isLive() && friendId == activePolledFriendId && now - activePolledAt < LIVE_POLL_SECONDS * 1000) {
            return;
        }
        activePolledFriendId = friendId;
        activePolledAt = now;
        pollActive();
    }

    /**
     * Refreshes unread counts, previews and last activity of all private conversations.
     *
     * @param missedPushes pushes were down until now, so new messages still need their toast
     */
    private void pollConversations(boolean missedPushes) {
        if (closed) {
            return;
        }
        try {
            listPolledAt = System.currentTimeMillis();
            listLive = false; // Until it worked
            ConversationsResponse response = api.get("/api/v2/messages").as(ConversationsResponse.class);
            if (response == null || response.conversations() == null) {
                return;
            }

            boolean pushActive = isPushConnected();
            Set<Integer> seenGroups = new HashSet<>();
            for (ConversationDto dto : response.conversations()) {
                int friendId;
                if ("group".equalsIgnoreCase(dto.type())) {
                    friendId = ChatGroup.keyOf(dto.id());
                    seenGroups.add(friendId);
                    ChatGroup group = toGroup(dto, friendId);
                    ChatGroup previous = groups.put(friendId, group);
                    if (!group.equals(previous)) {
                        notifyListeners(friendId);
                    }
                    // Not on the first load: those groups were there before this session.
                    if (previous == null && synced) {
                        ChatNotifications.groupJoined(group);
                    }
                } else if ("private".equalsIgnoreCase(dto.type())
                        && dto.other_users() != null
                        && dto.other_users().size() == 1) {
                    OtherUserDto other = dto.other_users().get(0);
                    friendId = other.id();
                    if (other.username() != null) {
                        names.put(friendId, other.username());
                    }
                } else {
                    continue;
                }
                Conversation conversation = conversations.computeIfAbsent(friendId, id -> new Conversation(dto.id()));

                LatestMessageDto latest = dto.latest_message();
                long activity = parseTimestamp(dto.last_message_at(),
                        latest == null ? 0L : parseTimestamp(latest.created_at(), 0L));
                conversation.lastActivity = Math.max(conversation.lastActivity, activity);
                if (latest != null) {
                    boolean outgoing = latest.sender_id() != null
                            ? latest.sender_id() == myUserId
                            : "Du".equals(latest.sender_name());
                    conversation.preview = new ChatMessage(
                            latest.id() == null ? "preview" : String.valueOf(latest.id()),
                            friendId, outgoing, displayText(latest.content(), latest.has_attachments(), Boolean.TRUE.equals(latest.has_voice())),
                            activity, ChatMessage.State.SENT, List.of(), 0L, false,
                            outgoing ? null : latest.sender_name(), null, List.of(), null, 0, toCall(latest.call()));
                }

                if (isVisible(friendId)) {
                    // Read on screen, but the server has not seen the receipt yet.
                    if (dto.unread_count() > 0) {
                        sendReadReceipt(conversation);
                    }
                    continue;
                }

                int previous = conversation.unread.getAndSet(dto.unread_count());
                if (latest != null && latest.id() != null) conversation.countedUpTo = latest.id();
                // Without a live socket this poll is the only signal for new messages.
                if (synced && (!pushActive || missedPushes) && dto.unread_count() > previous
                        && conversation.preview != null && !conversation.preview.outgoing()) {
                    if (latest != null && latest.id() != null) conversation.toastedUpTo = latest.id();
                    fireIncoming(conversation.preview);
                }
            }
            // Left or removed elsewhere: the group goes away here as well.
            for (Integer key : Set.copyOf(groups.keySet())) {
                if (!seenGroups.contains(key)) {
                    forgetGroup(key);
                }
            }
            synced = true;
            listLive = Boolean.TRUE.equals(response.live());
        } catch (Exception ignored) {
            // Network hiccup; the next poll retries.
        }
    }

    private static ChatGroup toGroup(ConversationDto dto, int key) {
        List<ChatGroup.Member> members = new ArrayList<>();
        if (dto.other_users() != null) {
            for (OtherUserDto user : dto.other_users()) {
                members.add(new ChatGroup.Member(user.id(), user.username() == null ? "?" : user.username(), user.uuid()));
            }
        }
        members.sort(Comparator.comparing(member -> member.name().toLowerCase(java.util.Locale.ROOT)));
        return new ChatGroup(key, dto.id(), dto.name(), dto.owner_id() == null ? -1 : dto.owner_id(),
                Boolean.TRUE.equals(dto.world()), members);
    }

    private void forgetGroup(int key) {
        groups.remove(key);
        conversations.remove(key);
        if (activeFriendId == key) {
            activeFriendId = -1;
        }
        notifyListeners(key);
    }

    private void sendReadReceipt(Conversation conversation) {
        CompletableFuture.runAsync(() -> {
            try {
                api.post("/api/v2/messages/" + conversation.conversationId + "/read", Map.of());
            } catch (Exception ignored) {
                // Read receipts are best effort.
            }
        });
    }

    /** Returns true when the message was not in the cache yet. */
    private boolean appendIfNew(Conversation conversation, MessageDto message, int friendId) {
        String id = String.valueOf(message.id());
        synchronized (conversation) {
            for (ChatMessage existing : conversation.messages) {
                if (existing.id().equals(id)) {
                    return false;
                }
            }
            List<ChatMessage> updated = new ArrayList<>(conversation.messages);
            updated.add(toChatMessage(message, friendId));
            updated.sort(BY_ID);
            conversation.replaceMessages(updated);
        }
        return true;
    }

    private ChatMessage toChatMessage(MessageDto message, int friendId) {
        SenderDto sender = message.sender();
        return new ChatMessage(
                String.valueOf(message.id()),
                friendId,
                message.sender_id() == myUserId,
                message.content() == null ? "" : message.content(),
                parseTimestamp(message.created_at(), System.currentTimeMillis()),
                ChatMessage.State.SENT,
                imageUrls(message.attachments()),
                parseTimestamp(message.edited_at(), 0L),
                Boolean.TRUE.equals(message.deleted()),
                sender == null ? null : sender.username(),
                sender == null ? null : sender.uuid(),
                reactions(message.reactions()),
                storageUrl(message.voice()),
                message.voice_duration() == null ? 0 : message.voice_duration(),
                toCall(message.call())
        );
    }

    /** Call log entry of a message, {@code null} for ordinary messages and unknown events of newer backends. */
    private static ChatMessage.Call toCall(CallDto call) {
        if (call == null || call.event() == null) {
            return null;
        }
        try {
            ChatMessage.CallEvent event = ChatMessage.CallEvent.valueOf(call.event().toUpperCase(java.util.Locale.ROOT));
            return new ChatMessage.Call(event, call.duration() == null ? 0 : Math.max(0, call.duration()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The backend stores attachments as paths on its public disk ({@code messages/attachments/x.png}),
     * served without auth under {@code /storage/}.
     */
    private List<String> imageUrls(JsonElement attachments) {
        if (attachments == null || !attachments.isJsonArray()) {
            return List.of();
        }
        List<String> urls = new ArrayList<>();
        for (JsonElement element : attachments.getAsJsonArray()) {
            if (!element.isJsonPrimitive()) {
                continue;
            }
            String path = element.getAsString();
            if (path.startsWith("http://") || path.startsWith("https://")) {
                urls.add(path);
            } else if (!path.isBlank()) {
                urls.add(baseUrl + "/storage/" + (path.startsWith("/") ? path.substring(1) : path));
            }
        }
        return urls;
    }

    private String storageUrl(String path) {
        if (path == null || path.isBlank()) return null;
        if (path.startsWith("http://") || path.startsWith("https://")) return path;
        return baseUrl + "/storage/" + (path.startsWith("/") ? path.substring(1) : path);
    }

    private static List<ChatMessage.Reaction> reactions(List<ReactionDto> reactions) {
        if (reactions == null) {
            return List.of();
        }
        List<ChatMessage.Reaction> result = new ArrayList<>();
        for (ReactionDto reaction : reactions) {
            if (reaction != null && reaction.emoji() != null && reaction.user_ids() != null && !reaction.user_ids().isEmpty()) {
                result.add(new ChatMessage.Reaction(reaction.emoji(), reaction.user_ids(), reaction.usernames()));
            }
        }
        return result;
    }

    /** List previews have no attachment paths; show a placeholder instead of an empty line. */
    private static String displayText(String content, boolean hasAttachments, boolean hasVoice) {
        if (content != null && !content.isBlank()) {
            return content;
        }
        if (hasVoice) return I18n.get("screen.craftproxy.social.chat.voice");
        return hasAttachments ? I18n.get("screen.craftproxy.social.chat.attachment") : "";
    }

    private static long parseTimestamp(String iso, long fallback) {
        if (iso == null || iso.isBlank()) {
            return fallback;
        }
        try {
            return OffsetDateTime.parse(iso).toInstant().toEpochMilli(); // Instant.parse takes offsets only since Java 12
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private void fireIncoming(ChatMessage message) {
        for (Consumer<ChatMessage> listener : incomingListeners) {
            listener.accept(message);
        }
    }

    private void notifyListeners(int friendId) {
        for (Consumer<Integer> listener : listeners) {
            listener.accept(friendId);
        }
    }

    // --- DTOs (Gson) ---

    private record InitResponse(String redirect, int conversation_id) {
    }

    private record WorldSyncResponse(Integer conversation_id, int added) {
    }

    private record SendResponse(boolean success, MessageDto message) {
    }

    /** {@code has_more} only comes with pages ({@code before_id}). */
    private record MessagesResponse(List<MessageDto> messages, List<Integer> deleted_ids, Boolean has_more) {
    }

    private record SearchResponse(List<SearchResultDto> results) {
    }

    private record SearchResultDto(int id, int conversation_id, int sender_id, String content, String created_at,
                                   SenderDto sender, SearchConversationDto conversation) {
    }

    /** {@code other_user} is the chat partner in direct chats, {@code null} in groups. */
    private record SearchConversationDto(String type, String name, OtherUserDto other_user) {
    }

    private record ConversationsResponse(int my_id, List<ConversationDto> conversations, Boolean live) {
    }

    /** {@code world} is missing on older backends. */
    private record ConversationDto(int id, String type, String name, int unread_count, String last_message_at,
                                   LatestMessageDto latest_message, List<OtherUserDto> other_users,
                                   Integer owner_id, Boolean world) {
    }

    /** {@code id}, {@code sender_id} and {@code created_at} are missing on older backends. */
    private record LatestMessageDto(Integer id, Integer sender_id, String content, boolean has_attachments,
                                    String sender_name, String created_at, Boolean has_voice, CallDto call) {
    }

    /** {@code event}: started, accepted, declined, missed or ended; {@code duration} in seconds for ended calls. */
    private record CallDto(String event, Integer duration) {
    }

    private record CallGrantDto(String host, int port, String token, String key, int user_id) {
    }

    private record OtherUserDto(int id, String username, String uuid) {
    }

    private record SenderDto(int id, String username, String uuid) {
    }

    /** {@code deleted} is only set on placeholders ({@code include_deleted=1}). */
    private record MessageDto(int id, int conversation_id, int sender_id, String content, JsonElement attachments,
                              String created_at, String edited_at, Boolean deleted, SenderDto sender,
                              List<ReactionDto> reactions, String voice, Integer voice_duration, CallDto call) {
    }

    private record ReactionDto(String emoji, List<Integer> user_ids, List<String> usernames) {
    }

    private static final class Conversation {
        final int conversationId;
        /** Immutable snapshot, replaced while holding the conversation's lock. */
        volatile List<ChatMessage> messages = List.of();
        /** Latest message from the conversation list, used until the history is loaded. */
        volatile ChatMessage preview;
        final AtomicInteger unread = new AtomicInteger();
        volatile long lastActivity;
        volatile long lastMessageId;
        /** Newest message the unread count from the conversation list includes. */
        volatile long countedUpTo;
        /** Newest message the list already showed a toast for, so its push shows no second one. */
        volatile long toastedUpTo;
        volatile boolean loaded;
        volatile boolean loading;
        /** Unknown until the first page arrived; then the backend's {@code has_more}. */
        volatile boolean hasOlder = true;
        volatile boolean loadingOlder;
        final Object olderLock = new Object();

        Conversation(int conversationId) {
            this.conversationId = conversationId;
        }

        void replaceMessages(List<ChatMessage> updated) {
            messages = List.copyOf(updated);
            if (!updated.isEmpty()) {
                ChatMessage newest = updated.get(updated.size() - 1);
                lastMessageId = Math.max(lastMessageId, parseId(newest.id()));
                lastActivity = Math.max(lastActivity, newest.timestamp());
            }
        }
    }
}
