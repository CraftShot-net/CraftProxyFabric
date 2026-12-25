package net.craftproxy.mod.legacy.mc.client.server;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelFuture;
import net.craftproxy.mod.legacy.ChatText;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.server.players.PlayerList;
import net.craftproxy.mod.legacy.mc.world.level.GameType;
import net.craftproxy.mod.legacy.mc.world.level.storage.WorldData;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkSystem;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.world.Teleporter;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record IntegratedServer(net.minecraft.server.integrated.IntegratedServer server) {
    public boolean isPublished() {
        return server.getPublic();
    }

    public GameType getDefaultGameType() {
        // The server itself only knows the mode the world was opened with
        return GameType.of(server.worldServers[0].getWorldInfo().getGameType());
    }

    /** Minecraft picks the port itself on this version; {@link #getPort()} tells which. */
    public boolean publishServer(GameType type, boolean cheats, int port) {
        return server.getPublic() || server.shareToLAN(type.vanilla, cheats) != null;
    }

    /** Port the open world listens on, or -1. */
    public int getPort() {
        List<ChannelFuture> endpoints = ReflectionHelper.getPrivateValue(NetworkSystem.class, server.getNetworkSystem(),
                "endpoints", "field_151274_e");
        for (ChannelFuture endpoint : new ArrayList<>(endpoints)) {
            if (endpoint.channel().localAddress() instanceof InetSocketAddress address) return address.getPort();
        }
        return -1;
    }

    public WorldData getWorldData() {
        return new WorldData(server.getWorldName(), server.worldServers[0].getWorldInfo().areCommandsAllowed());
    }

    public PlayerList getPlayerList() {
        return new PlayerList(server.getConfigurationManager());
    }

    public int getPlayerCount() {
        return server.getCurrentPlayerCount();
    }

    public int getMaxPlayers() {
        return server.getMaxPlayers();
    }

    public void execute(Runnable task) {
        server.addScheduledTask(task);
    }

    // --- Host controls: the methods HostControls calls; all but the getters only on the server thread ---

    public void setWorldAllowCommands(boolean allowed) {
        server.worldServers[0].getWorldInfo().setAllowCommands(allowed);
    }

    /** There is no getter: ask for a player who has no rights of their own. */
    public boolean getGuestCommandAccess() {
        return players().canSendCommands(new GameProfile(new UUID(0L, 1L), "craftproxy"));
    }

    public void setGuestCommandAccess(boolean allowed) {
        players().setCommandsAllowedForAll(allowed);
    }

    public void setDefaultGameType(GameType type) {
        server.worldServers[0].getWorldInfo().setGameType(type.vanilla);
        // Forces it on everyone who joins an open world, like opening the world does
        if (server.getPublic()) server.setGameType(type.vanilla);
    }

    public void setGuestGameMode(UUID host, GameType type) {
        for (EntityPlayerMP player : new ArrayList<>(players().getPlayerList())) {
            if (!player.getUniqueID().equals(host)) player.setGameType(type.vanilla);
        }
    }

    public void kick(UUID id, Component reason) {
        EntityPlayerMP player = players().getPlayerByUUID(id);
        if (player != null) player.playerNetServerHandler.kickPlayerFromServer(ChatText.convert(reason).getFormattedText());
    }

    public void teleport(UUID hostId, UUID targetId) {
        EntityPlayerMP host = players().getPlayerByUUID(hostId);
        EntityPlayerMP target = players().getPlayerByUUID(targetId);
        if (host == null || target == null) return;
        host.mountEntity(null);
        if (host.dimension != target.dimension) {
            players().transferPlayerToDimension(host, target.dimension, new NoPortal(server.worldServerForDimension(target.dimension)));
        }
        host.playerNetServerHandler.setPlayerLocation(target.posX, target.posY, target.posZ, target.rotationYaw, target.rotationPitch);
    }

    private ServerConfigurationManager players() {
        return server.getConfigurationManager();
    }

    /** Changes the dimension without looking for or building a portal. */
    private static final class NoPortal extends Teleporter {
        NoPortal(WorldServer world) {
            super(world);
        }

        @Override
        public void placeInPortal(Entity entity, float yaw) {
        }
    }
}
