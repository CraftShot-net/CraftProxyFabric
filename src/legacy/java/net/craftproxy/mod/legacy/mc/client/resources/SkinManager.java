package net.craftproxy.mod.legacy.mc.client.resources;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;
import net.minecraft.client.Minecraft;

import java.util.Map;

public final class SkinManager {
    public Map<MinecraftProfileTexture.Type, MinecraftProfileTexture> getInsecureSkinInformation(GameProfile profile) {
        return Minecraft.getMinecraft().getSessionService().getTextures(profile, false);
    }

    public ResourceLocation registerTexture(MinecraftProfileTexture texture, MinecraftProfileTexture.Type type) {
        return ResourceLocation.of(Minecraft.getMinecraft().getSkinManager().loadSkin(texture, type));
    }
}
