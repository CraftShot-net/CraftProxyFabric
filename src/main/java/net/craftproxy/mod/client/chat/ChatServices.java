package net.craftproxy.mod.client.chat;

/**
 * Holds the active {@link ChatService}. Defaults to the in-memory {@link LocalChatService};
 * a backend implementation only needs to call {@link #set} (e.g. after authentication).
 */
public final class ChatServices {
    private static volatile ChatService current = new LocalChatService();

    static {
        current.addCallListener(net.craftproxy.mod.client.voice.Calls::onEvent);
        current.addPresenceListener(net.craftproxy.mod.client.social.FriendPresence::onPush);
    }

    private ChatServices() {
    }

    public static ChatService get() {
        return current;
    }

    public static void set(ChatService service) {
        ChatService previous = current;
        current = service;
        service.addCallListener(net.craftproxy.mod.client.voice.Calls::onEvent);
        service.addPresenceListener(net.craftproxy.mod.client.social.FriendPresence::onPush);
        // A call belongs to the account it was made with.
        if (previous != service) net.craftproxy.mod.client.voice.Calls.reset();

        // Release background pollers of a replaced service.
        if (previous instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** Falls back to the local placeholder (e.g. on logout or account switch). */
    public static void reset() {
        set(new LocalChatService());
    }
}
