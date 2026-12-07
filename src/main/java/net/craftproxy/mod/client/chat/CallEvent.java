package net.craftproxy.mod.client.chat;

/**
 * Call signalling pushed by CraftShot.
 *
 * @param type       what happened
 * @param key        conversation key in the UI (friend id or group key)
 * @param group      whether it is a group call
 * @param chatName   group name, {@code null} for direct calls
 * @param userId     who rang, cancelled or declined
 * @param username   their Minecraft name
 * @param uuid       their Minecraft UUID (only for rings), may be {@code null}
 */
public record CallEvent(Type type, int key, boolean group, String chatName, int userId, String username, String uuid) {
    public enum Type {RING, CANCEL, DECLINE}
}
