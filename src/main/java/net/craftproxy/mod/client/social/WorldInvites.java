package net.craftproxy.mod.client.social;

import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.TunnelManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.sounds.SoundEvents;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Sending and joining world invites: hosting the singleplayer world through the tunnel
 * (opening it to LAN first) and connecting to a friend's tunnel.
 */
public final class WorldInvites {
    private static final long INVITE_COOLDOWN_MS = 2000L;
    /** Longest wait for the tunnel login before an invite counts as failed and may be sent again. */
    private static final long PENDING_TIMEOUT_MS = 30_000L;
    private static final Map<String, Long> inviteCooldowns = new ConcurrentHashMap<>();
    /** Invites still waiting for the tunnel or the backend, by friend: the button stays locked meanwhile. */
    private static final Map<String, Long> pendingInvites = new ConcurrentHashMap<>();

    private WorldInvites() {
    }

    public static boolean isInSingleplayerWorld() {
        return Minecraft.getInstance().getSingleplayerServer() != null;
    }

    public static boolean isOnCooldown(String friendName) {
        Long pendingSince = pendingInvites.get(friendName);
        if (pendingSince != null && System.currentTimeMillis() - pendingSince < PENDING_TIMEOUT_MS) return true;
        Long startedAt = inviteCooldowns.get(friendName);
        return startedAt != null && System.currentTimeMillis() - startedAt < INVITE_COOLDOWN_MS;
    }

    /** Whether an invite to {@code friendName} can be sent right now. */
    public static boolean canInvite(String friendName) {
        return isInSingleplayerWorld() && !isOnCooldown(friendName);
    }

    /**
     * Opens the world to LAN if needed, starts the tunnel if it is not running yet and sends the
     * invite. {@code onResult} receives whether the backend accepted it (on an arbitrary thread).
     */
    public static void sendInvite(String friendName, String friendUuid, Consumer<Boolean> onResult) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() == null) {
            return;
        }

        if (isOnCooldown(friendName)) {
            return;
        }
        pendingInvites.put(friendName, System.currentTimeMillis());
        Consumer<Boolean> done = success -> {
            pendingInvites.remove(friendName);
            inviteCooldowns.put(friendName, System.currentTimeMillis());
            onResult.accept(success);
        };
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 1.2f);
        }

        String worldName = mc.getSingleplayerServer().getWorldData().getLevelName();

        if (!mc.getSingleplayerServer().isPublished()) {
            ClientCompat.publishLan(mc.getSingleplayerServer());
        }

        // The invite needs the tunnel's hostname. A tunnel that is still logging in is waited for,
        // not restarted: restarting would drop whatever was already waiting on it.
        Consumer<String> send = hostname -> {
            if (hostname == null) done.accept(false);
            else executeApiInvite(friendName, friendUuid, worldName, hostname, done);
        };
        var tunnel = MCTunnelClient.getInstance().getTunnelClient();
        if (tunnel.isReady() || tunnel.isStarting()) {
            tunnel.whenReady(send);
        } else {
            TunnelManager.host(mc, tunnel, send);
        }
    }

    private static void executeApiInvite(String friendName, String friendUuid, String worldName, String tunnelIp, Consumer<Boolean> onResult) {
        FriendManager.getInstance().sendWorldInvite(friendName, friendUuid, worldName, tunnelIp).thenAccept(success -> {
            if (success) {
                System.out.println("[CraftProxy] Sent invite to " + friendName + " for world " + worldName + " at " + tunnelIp);
            } else {
                System.err.println("[CraftProxy] Error sending invite to " + friendName + " for world " + worldName + " at " + tunnelIp);
            }
            onResult.accept(success);
        }).exceptionally(ex -> {
            System.err.println("[CraftProxy] Error sending invite to " + friendName + " for world " + worldName + " at " + tunnelIp);
            ex.printStackTrace();
            onResult.accept(false);
            return null;
        });
    }

    /** Leaves the current world/tunnel and connects to the invite's tunnel address. */
    public static void join(FriendManager.WorldInviteDto invite) {
        if (FriendManager.isInitialized()) FriendManager.getInstance().dismissWorldInvite(invite);
        joinServer(invite.worldName(), invite.tunnel_ip());
    }

    /** Leaves the current world or server and connects to {@code address}, shown as {@code name} while connecting. */
    public static void joinServer(String name, String address) {
        Minecraft mc = Minecraft.getInstance();
        ClientCompat.setScreen(null);
        ClientCompat.disconnectLevel(mc);
        if (MCTunnelClient.getInstance().getTunnelClient().isConnected()) {
            MCTunnelClient.getInstance().getTunnelClient().disconnect();
        }

        ServerAddress serverAddress = ServerAddress.parseString(address);
        //? if >=1.20.2 {
        ServerData serverData = new ServerData(name, address, ServerData.Type.OTHER);
        //?} else {
        /*ServerData serverData = new ServerData(name, address, false);
        *///?}

        ConnectScreen.startConnecting(
                new TitleScreen(),
                mc,
                serverAddress,
                serverData,
                //? if >=1.20.5 {
                false,
                null
                //?} else {
                /*false
                *///?}
        );
    }
}
