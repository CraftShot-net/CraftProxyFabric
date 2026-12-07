package net.craftproxy.mod.client.chat;

/**
 * Permission to join the call of a chat, from CraftShot.
 *
 * @param key    conversation key in the UI (friend id or group key)
 * @param host   voice relay host
 * @param port   voice relay UDP port
 * @param token  signed join token for the relay (valid for about two minutes)
 * @param secret AES-256 key of the call, shared by all members (audio is encrypted end to end)
 * @param userId own CraftShot user id, as the relay knows the members
 */
public record CallGrant(int key, String host, int port, String token, byte[] secret, int userId) {
}
