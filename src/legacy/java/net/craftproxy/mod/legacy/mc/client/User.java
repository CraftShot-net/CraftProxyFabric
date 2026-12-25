package net.craftproxy.mod.legacy.mc.client;

import com.mojang.authlib.GameProfile;
import net.minecraft.util.Session;

import java.util.UUID;

public record User(Session session) {
    public String getName() {
        return session.getUsername();
    }

    public String getAccessToken() {
        return session.getToken();
    }

    public GameProfile getGameProfile() {
        return session.getProfile();
    }

    public UUID getProfileId() {
        return session.getProfile().getId();
    }
}
