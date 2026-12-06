package net.craftproxy.mod.client.chat;

import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.gui.ChatToast;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.utils.DesktopNotifications;
import net.craftproxy.mod.client.utils.TaskbarBadge;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Bridges incoming chat messages to a toast. Registered once per active chat service
 * (i.e. after authentication), so it also works while the social screen is closed.
 */
public final class ChatNotifications {
    private ChatNotifications() {
    }

    public static void register() {
        ChatServices.get().addIncomingListener(ChatNotifications::show);
        TaskbarBadge.start();
    }

    /** Called on a network thread; toasts must be added on the render thread. */
    private static void show(ChatMessage message) {
        String title = title(message);
        String preview = preview(message);
        desktop(message, title, preview);
        if (!ClientSettings.get(ClientSettings.Toggle.MESSAGE_TOASTS)) return;
        // Group toasts carry the group name and show the head of whoever wrote.
        String skinName = message.inGroup() && message.senderName() != null ? message.senderName() : title;
        Minecraft.getInstance().execute(() ->
                ChatToast.show(message.friendId(), title, skinName, preview));
    }

    /**
     * Only the OS notification, for a message that arrived in the chat that is open on screen
     * while the game window is in the background (no toast, it is already visible in game).
     */
    public static void showWhileAway(ChatMessage message) {
        desktop(message, title(message), preview(message));
    }

    private static void desktop(ChatMessage message, String title, String preview) {
        DesktopNotifications.notifyIfAway("dm:" + message.friendId(), title, preview);
    }

    /** The friend's name, or the group's name for a group message. */
    private static String title(ChatMessage message) {
        if (message.inGroup()) {
            String group = ChatServices.get().displayName(message.friendId());
            return group != null ? group : "?";
        }
        return senderName(message.friendId());
    }

    /** "Name: text" in groups, so the toast says who wrote. */
    private static String preview(ChatMessage message) {
        if (message.inGroup() && message.senderName() != null) {
            return message.senderName() + ": " + message.previewText();
        }
        return message.previewText();
    }

    /**
     * A group showed up while playing. World groups get a line in the game chat (the players
     * are in the game together right now); with world groups switched off, the player leaves it.
     */
    static void groupJoined(ChatGroup group) {
        if (!group.world()) return;
        if (!ClientSettings.get(ClientSettings.Toggle.WORLD_GROUPS)) {
            if (!group.isOwner(ChatServices.get().myUserId())) ChatServices.get().leaveGroup(group.key());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            ClientCompat.chat(Component.translatable("message.craftproxy.client.world_group_ready",
                    Component.literal(group.name()).withStyle(ChatFormatting.GOLD),
                    Component.keybind("key.craftproxy.open_friends").withStyle(ChatFormatting.YELLOW))
                    .withStyle(ChatFormatting.GRAY));
        });
    }

    private static String senderName(int friendId) {
        if (FriendManager.isInitialized()) {
            String name = FriendManager.getInstance().nameForId(friendId);
            if (!"?".equals(name)) return name;
        }
        String known = ChatServices.get().displayName(friendId);
        return known != null ? known : "?";
    }
}
