package net.craftproxy.mod.client.chat;

import java.util.List;

/**
 * A group chat. Conversations are addressed by one {@code int} key everywhere in the chat UI:
 * friends by their user id, groups by {@link #keyOf(int)}, which lies far above any user id.
 *
 * @param key            conversation key used by {@link ChatService}
 * @param conversationId backend id of the conversation
 * @param name           group name
 * @param ownerId        user id of the owner (may rename and add or remove members)
 * @param world          created by itself for the players of a hosted world
 * @param members        the other members, without the local player
 */
public record ChatGroup(int key, int conversationId, String name, int ownerId, boolean world, List<Member> members) {
    /** First key of the group range; user ids stay far below it. */
    public static final int KEY_BASE = 1 << 30;

    public ChatGroup {
        name = name == null || name.isBlank() ? "Group" : name;
        members = members == null ? List.of() : List.copyOf(members);
    }

    public record Member(int id, String name, String uuid) {
    }

    public static boolean isGroupKey(int key) {
        return key >= KEY_BASE;
    }

    public static int keyOf(int conversationId) {
        return KEY_BASE + conversationId;
    }

    public boolean isOwner(int userId) {
        return ownerId == userId;
    }

    public boolean hasMember(int userId) {
        for (Member member : members) {
            if (member.id() == userId) return true;
        }
        return false;
    }
}
