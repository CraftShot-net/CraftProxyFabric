package net.craftproxy.mod.client.mixin;

import net.craftproxy.mod.client.screenshots.ScreenshotUploads;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

/**
 * Adds an "upload to CraftShot" link to the "Saved screenshot as ..." chat message (F2).
 * With the setting off (or the CraftShot mod doing it already) the vanilla consumer is kept as is.
 */
@Mixin(Screenshot.class)
public class ScreenshotMixin {

    @ModifyVariable(method = "grab(Ljava/io/File;Lcom/mojang/blaze3d/pipeline/RenderTarget;Ljava/util/function/Consumer;)V", at = @At("HEAD"), argsOnly = true)
    private static Consumer<Component> craftproxy$offerUpload(Consumer<Component> original) {
        if (!ScreenshotUploads.enabled()) return original;
        return message -> original.accept(ScreenshotUploads.decorate(message));
    }
}
