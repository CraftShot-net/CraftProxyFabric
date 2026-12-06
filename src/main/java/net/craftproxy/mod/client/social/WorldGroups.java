package net.craftproxy.mod.client.social;

import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.server.IntegratedServer;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * World groups, host side: while the player hosts their singleplayer world for others (opened to LAN,
 * usually through the CraftProxy tunnel), the players in it are reported to CraftShot. Everyone of them
 * who runs CraftProxy lands in one group chat for this world, friends or not; the backend decides who
 * counts, so only the host's mod reports and the guests need nothing.
 * <p>
 * Reports go out when the player list changes and then once a minute while others are there, since
 * a guest may start CraftProxy's session only after joining.
 */
public final class WorldGroups {
    private static final int CHECK_TICKS = 40;
    private static final long RESYNC_MS = 60_000L;
    /** After a failure (old backend, rate limit, offline) the next attempt waits this long. */
    private static final long RETRY_MS = 5 * 60_000L;

    private static int ticks;
    private static Set<UUID> lastPlayers = Set.of();
    private static String lastWorld;
    private static volatile long nextSyncAt;
    private static volatile long failedUntil;
    private static volatile boolean inFlight;

    private WorldGroups() {
    }

    /** Called every client tick. */
    public static void tick(Minecraft mc) {
        if (++ticks < CHECK_TICKS) return;
        ticks = 0;

        IntegratedServer server = mc.getSingleplayerServer();
        ClientPacketListener connection = mc.getConnection();
        ChatService chat = ChatServices.get();
        if (server == null || !server.isPublished() || connection == null || !chat.supportsGroups()
                || !ClientSettings.get(ClientSettings.Toggle.WORLD_GROUPS)) {
            reset();
            return;
        }

        UUID self = mc.getUser().getProfileId();
        Set<UUID> players = new HashSet<>();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = ClientCompat.profileId(info.getProfile());
            if (id != null && !id.equals(self)) players.add(id);
        }
        String world = server.getWorldData().getLevelName();
        if (players.isEmpty()) {
            // Alone again: the next guest triggers a report right away.
            lastPlayers = Set.of();
            return;
        }

        long now = System.currentTimeMillis();
        boolean changed = !players.equals(lastPlayers) || !world.equals(lastWorld);
        // A change reports at once, but never during the wait after a failure.
        if (inFlight || now < failedUntil || (!changed && now < nextSyncAt)) return;

        lastPlayers = Set.copyOf(players);
        lastWorld = world;
        inFlight = true;
        chat.syncWorldGroup(world, List.copyOf(players)).whenComplete((key, error) -> {
            long done = System.currentTimeMillis();
            nextSyncAt = done + RESYNC_MS;
            if (error != null) {
                failedUntil = done + RETRY_MS;
                System.out.println("[CraftProxy] World group sync failed: " + error.getMessage());
            }
            inFlight = false;
        });
    }

    /** Not hosting (any more): the next hosted world starts fresh. */
    private static void reset() {
        lastPlayers = Set.of();
        lastWorld = null;
        nextSyncAt = 0;
    }
}
