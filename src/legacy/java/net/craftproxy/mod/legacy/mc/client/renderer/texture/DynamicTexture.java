package net.craftproxy.mod.legacy.mc.client.renderer.texture;

import net.craftproxy.mod.legacy.blaze3d.platform.NativeImage;

public class DynamicTexture extends net.minecraft.client.renderer.texture.DynamicTexture {
    public DynamicTexture(NativeImage image) {
        super(image.image());
    }
}
