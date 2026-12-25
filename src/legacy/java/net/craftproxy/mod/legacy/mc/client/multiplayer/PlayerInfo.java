package net.craftproxy.mod.legacy.mc.client.multiplayer;

import com.mojang.authlib.GameProfile;
import net.craftproxy.mod.legacy.mc.world.level.GameType;
import net.minecraft.client.network.NetworkPlayerInfo;

public record PlayerInfo(NetworkPlayerInfo info) {
    public GameProfile getProfile() {
        return info.getGameProfile();
    }

    public int getLatency() {
        return info.getResponseTime();
    }

    public GameType getGameMode() {
        return GameType.of(info.getGameType());
    }
}
