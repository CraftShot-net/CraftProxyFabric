package net.craftproxy.mod.legacy.mc.client.multiplayer;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public record ClientPacketListener(NetHandlerPlayClient handler) {
    public Collection<PlayerInfo> getOnlinePlayers() {
        List<PlayerInfo> players = new ArrayList<>();
        for (NetworkPlayerInfo info : handler.getPlayerInfoMap()) players.add(new PlayerInfo(info));
        return players;
    }

    public PlayerInfo getPlayerInfo(UUID id) {
        NetworkPlayerInfo info = handler.getPlayerInfo(id);
        return info == null ? null : new PlayerInfo(info);
    }
}
