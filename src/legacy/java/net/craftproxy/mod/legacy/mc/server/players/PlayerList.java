package net.craftproxy.mod.legacy.mc.server.players;

import net.craftproxy.mod.legacy.ChatText;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.minecraft.server.management.ServerConfigurationManager;

public record PlayerList(ServerConfigurationManager players) {
    public void broadcastSystemMessage(Component message, boolean overlay) {
        players.sendChatMsg(ChatText.convert(message));
    }
}
