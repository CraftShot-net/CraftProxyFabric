package net.craftproxy.mod.client.compat;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
//? if >=26.4 {
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
//?} else {
//import net.minecraft.client.renderer.texture.DynamicTexture;
//?}
import net.minecraft.resources.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Runtime textures from downloaded or generated images. Render thread only.
 */
public final class Textures {
    private Textures() {
    }

    /** Uploads {@code image} and registers it under {@code id}; the texture owns the image afterwards. */
    public static void register(Identifier id, NativeImage image, String debugName) {
        //? if >=26.4 {
        // The GPU texture is a copy, so the image is not needed afterwards (like vanilla skins).
        TextureResources texture;
        try (image) {
            texture = TextureResources.from2dImage(() -> debugName, image);
        }
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
        //?} else if >=1.21.5 {
        /*DynamicTexture texture = new DynamicTexture(() -> debugName, image);
        Minecraft.getInstance().getTextureManager().register(id, texture);
        *///?} else {
        /*DynamicTexture texture = new DynamicTexture(image);
        Minecraft.getInstance().getTextureManager().register(id, texture);
        *///?}
    }

    /**
     * Decodes a PNG of any size. {@code NativeImage.read(byte[])} copies the file to LWJGL's small thread
     * stack on older versions and fails with "Out of stack space" from about 64 KB.
     */
    public static NativeImage readPng(byte[] png) throws IOException {
        return NativeImage.read(new ByteArrayInputStream(png));
    }

    /**
     * Copies ARGB pixels (row by row, like {@code BufferedImage.getRGB}) into a new image.
     * Safe off the render thread; the caller owns the result.
     */
    public static NativeImage fromArgb(int[] argb, int width, int height) {
        NativeImage image = new NativeImage(width, height, false);
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int c = argb[row + x];
                // NativeImage stores ABGR: swap red and blue.
                int abgr = (c & 0xFF00FF00) | ((c >> 16) & 0xFF) | ((c & 0xFF) << 16);
                //? if >=1.21.3 {
                image.setPixelABGR(x, y, abgr);
                //?} else {
                //image.setPixelRGBA(x, y, abgr);
                //?}
            }
        }
        return image;
    }

    /** Frees the GPU texture and its pixels. */
    public static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }
}
