package net.craftproxy.mod.client.utils;

import com.mojang.authlib.exceptions.AuthenticationException;
import net.minecraft.client.Minecraft;

import java.util.UUID;

/**
 * Proves to CraftProxy servers that this player owns their account, the same way a Minecraft server
 * checks a joining player: the client tells Mojang it joins {@code serverId}, the server asks Mojang
 * whether it did. The access token only ever goes to Mojang.
 * <p>
 * The server id comes from the CraftProxy server (a challenge). Otherwise a Minecraft server, which
 * learns the server id of everyone who joins it, could pass a player's id on and log in as them.
 * <p>
 * The join goes through Minecraft's own session service, so it reaches whatever session server the
 * launcher set up. A sandboxing launcher (Modrinth's sandbox) hands the game a token for its own
 * auth proxy; sent straight to Mojang, that token is rejected.
 */
public final class MojangSession {

    private MojangSession() {
    }

    /** Tells Mojang that this player joins {@code serverId}; returns whether Mojang accepted it. */
    public static boolean join(String serverId) {
        Minecraft mc = Minecraft.getInstance();
        String accessToken = mc.getUser().getAccessToken();
        try {
            //? if >=1.21.11 {
            mc.services().sessionService().joinServer(mc.getUser().getProfileId(), accessToken, serverId);
            //?} else if >=1.20.2 {
            /*mc.getMinecraftSessionService().joinServer(mc.getUser().getProfileId(), accessToken, serverId);
            *///?} else {
            /*mc.getMinecraftSessionService().joinServer(mc.getUser().getGameProfile(), accessToken, serverId);
            *///?}
            return true;
        } catch (AuthenticationException e) {
            System.err.println("[CraftProxy] Mojang join for server id " + serverId + " failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Server id for CraftProxy servers that hand out no challenge yet (before their update): a random
     * UUID without dashes, the format they accept once from older mod versions.
     */
    public static String legacyServerId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
