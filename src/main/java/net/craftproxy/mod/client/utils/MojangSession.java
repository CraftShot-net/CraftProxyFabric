package net.craftproxy.mod.client.utils;

import net.craftproxy.mod.client.config.Endpoints;
import net.minecraft.client.Minecraft;

import java.util.Map;
import java.util.UUID;

/**
 * Proves to CraftProxy servers that this player owns their account, the same way a Minecraft server
 * checks a joining player: the client tells Mojang it joins {@code serverId}, the server asks Mojang
 * whether it did. The access token only ever goes to Mojang.
 * <p>
 * The server id comes from the CraftProxy server (a challenge). Otherwise a Minecraft server, which
 * learns the server id of everyone who joins it, could pass a player's id on and log in as them.
 */
public final class MojangSession {

    private MojangSession() {
    }

    /** Tells Mojang that this player joins {@code serverId}; returns whether Mojang accepted it. */
    public static boolean join(String serverId) {
        Minecraft mc = Minecraft.getInstance();
        HttpUtils mojangApi = new HttpUtils(Endpoints.mojangSession());
        HttpUtils.Response res = mojangApi.post("/session/minecraft/join", Map.of(
                "accessToken", mc.getUser().getAccessToken(),
                "selectedProfile", mc.getUser().getProfileId().toString().replace("-", ""),
                "serverId", serverId));
        return res.isSuccessful();
    }

    /**
     * Server id for CraftProxy servers that hand out no challenge yet (before their update): a random
     * UUID without dashes, the format they accept once from older mod versions.
     */
    public static String legacyServerId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
