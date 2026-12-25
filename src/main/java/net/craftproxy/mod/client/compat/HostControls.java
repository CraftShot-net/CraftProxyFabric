package net.craftproxy.mod.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
//? if >=1.13 {
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
//?}
//? if >=1.13 && <1.20.5 {
/*import com.mojang.authlib.GameProfile;
*///?}
//? if >=1.13 && <26.2 {
/*import net.craftproxy.mod.client.mixin.WorldSettingsAccessorMixin;
import net.minecraft.world.level.LevelSettings;
*///?}

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the host of a world can do: commands, game mode, kicking and teleporting. Hides how this differs between the
 * Minecraft versions. Every change runs on the server thread, so reading it back works from the next tick on.
 */
public final class HostControls {
    public static final List<GameType> GAME_MODES = List.of(GameType.SURVIVAL, GameType.CREATIVE, GameType.ADVENTURE, GameType.SPECTATOR);

    private HostControls() {
    }

    // --- Commands ---

    /** Whether the host may use commands. */
    public static boolean hostCommands(IntegratedServer server) {
        //? if >=1.20.5 || <1.13 {
        return server.getWorldData().isAllowCommands();
        //?} else {
        //return server.getWorldData().getAllowCommands();
        //?}
    }

    /** Whether everyone who joins may use commands. */
    public static boolean guestCommands(IntegratedServer server) {
        //? if >=26.3 || <1.13 {
        return server.getGuestCommandAccess();
        //?} else if >=1.20.5 {
        //return server.getPlayerList().isAllowCommandsForAllPlayers();
        //?} else {
        /*// There is no getter: ask for a player who has no rights of their own.
        return server.getPlayerList().isOp(new GameProfile(new UUID(0L, 1L), "craftproxy"));
        *///?}
    }

    /** Without commands for the host there are none for guests either: newer versions only know it this way. */
    public static void setHostCommands(IntegratedServer server, boolean allowed) {
        changeCommands(server, () -> {
            boolean guests = allowed && guestCommands(server);
            applyHostCommands(server, allowed);
            applyGuestCommands(server, guests);
        });
    }

    public static void setGuestCommands(IntegratedServer server, boolean allowed) {
        changeCommands(server, () -> {
            if (allowed) applyHostCommands(server, true);
            applyGuestCommands(server, allowed);
        });
    }

    /** Since 26.3 Minecraft puts everyone without commands into the default game mode, here also the host: undone again. */
    private static void changeCommands(IntegratedServer server, Runnable change) {
        //? if >=26.3 {
        UUID hostId = hostId();
        server.execute(() -> {
            ServerPlayer host = server.getPlayerList().getPlayer(hostId);
            GameType mode = host == null ? null : host.gameMode.getGameModeForPlayer();
            change.run();
            if (host != null) host.setGameMode(mode);
        });
        //?} else {
        //server.execute(change);
        //?}
    }

    private static void applyHostCommands(IntegratedServer server, boolean allowed) {
        //? if >=26.2 || <1.13 {
        server.setWorldAllowCommands(allowed);
        //?} else {
        /*if (!(server.getWorldData() instanceof WorldSettingsAccessorMixin world)) return;
        LevelSettings old = world.craftproxy$getSettings();
        //? if >=26.1 {
        /^world.craftproxy$setSettings(new LevelSettings(old.levelName(), old.gameType(), old.difficultySettings(), allowed, old.dataConfiguration()));
        ^///?} else {
        world.craftproxy$setSettings(new LevelSettings(old.levelName(), old.gameType(), old.hardcore(), old.difficulty(), allowed,
                old.gameRules(), old.getDataConfiguration()));
        //?}
        *///?}
    }

    private static void applyGuestCommands(IntegratedServer server, boolean allowed) {
        //? if >=26.3 || <1.13 {
        server.setGuestCommandAccess(allowed);
        //?} else if >=26.2 {
        //server.setCommandsAllowedForOtherPlayers(allowed);
        //?} else {
        /*PlayerList players = server.getPlayerList();
        //? if >=1.20.5 {
        players.setAllowCommandsForAllPlayers(allowed);
        //?} else {
        /^players.setAllowCheatsForAllPlayers(allowed);
        ^///?}
        // Tells the clients, which only then offer commands
        for (ServerPlayer player : players.getPlayers()) players.sendPlayerPermissionLevel(player);
        *///?}
    }

    // --- Game mode ---

    /** Game mode of players who join. */
    public static GameType gameMode(IntegratedServer server) {
        return server.getDefaultGameType();
    }

    /** Changes the world's default game mode and switches the guests who are already there; the host keeps theirs. */
    public static void setGameMode(IntegratedServer server, GameType mode) {
        UUID host = hostId();
        server.execute(() -> {
            server.setDefaultGameType(mode);
            //? if >=26.2 && <26.3 {
            /*server.setGameTypeForOtherPlayers(mode);
            *///?} else if >=1.13 {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!player.getUUID().equals(host)) player.setGameMode(mode);
            }
            //?} else {
            /*server.setGuestGameMode(host, mode);
            *///?}
        });
    }

    public static Component name(GameType mode) {
        return Component.translatable("selectWorld.gameMode." + mode.getName());
    }

    // --- Players ---

    public static void kick(IntegratedServer server, UUID player, Component reason) {
        server.execute(() -> {
            //? if >=1.13 {
            ServerPlayer target = server.getPlayerList().getPlayer(player);
            if (target != null) target.connection.disconnect(reason);
            //?} else {
            /*server.kick(player, reason);
            *///?}
        });
    }

    /** Moves the host to {@code player}, also into another dimension. */
    public static void teleportTo(IntegratedServer server, UUID player) {
        UUID hostId = hostId();
        server.execute(() -> {
            //? if >=1.13 {
            PlayerList players = server.getPlayerList();
            ServerPlayer host = players.getPlayer(hostId);
            ServerPlayer target = players.getPlayer(player);
            if (host == null || target == null) return;
            //? if >=1.21.6 {
            host.teleportTo(target.level(), target.getX(), target.getY(), target.getZ(), Set.of(), target.getYRot(), target.getXRot(), true);
            //?} else {
            /*host.teleportTo(target.serverLevel(), target.getX(), target.getY(), target.getZ(), Set.of(), target.getYRot(), target.getXRot());
            *///?}
            //?} else {
            /*server.teleport(hostId, player);
            *///?}
        });
    }

    /** Closes the world for others. Before 26.2 Minecraft cannot undo opening it, so there only the guests leave. */
    public static void close(IntegratedServer server, List<UUID> guests, Component reason) {
        for (UUID guest : guests) kick(server, guest, reason);
        //? if >=26.2 {
        server.execute(server::unpublishServer);
        //?}
    }

    public static UUID hostId() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : mc.player.getUUID();
    }
}
