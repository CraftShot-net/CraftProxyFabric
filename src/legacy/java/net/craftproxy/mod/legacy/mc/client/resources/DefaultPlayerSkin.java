package net.craftproxy.mod.legacy.mc.client.resources;

import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;

import java.util.UUID;

public final class DefaultPlayerSkin {
    private DefaultPlayerSkin() {
    }

    public static ResourceLocation getDefaultSkin(UUID id) {
        return ResourceLocation.of(net.minecraft.client.resources.DefaultPlayerSkin.getDefaultSkin(id));
    }

    public static String getSkinModelName(UUID id) {
        return net.minecraft.client.resources.DefaultPlayerSkin.getSkinType(id);
    }
}
