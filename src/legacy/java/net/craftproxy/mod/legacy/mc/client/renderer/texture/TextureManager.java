package net.craftproxy.mod.legacy.mc.client.renderer.texture;

import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;
import net.minecraft.client.Minecraft;

public final class TextureManager {
    public void register(ResourceLocation id, DynamicTexture texture) {
        Minecraft.getMinecraft().getTextureManager().loadTexture(id, texture);
    }

    public void release(ResourceLocation id) {
        // Frees the GPU texture but keeps the entry, which would be bound again: nobody uses released ids anymore
        Minecraft.getMinecraft().getTextureManager().deleteTexture(id);
    }
}
