package net.craftproxy.mod.client.mixin;

// CraftProxy badge in front of the name above a player's head.
// From 1.21.2 the name tag text comes from EntityRenderer#getNameTag while the render state is
// extracted; before that PlayerRenderer#renderNameTag gets it as an argument. The score line below
// the name goes through a separate call and keeps no badge.

//? if >=1.21.2 {
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class NameTagBadgeMixin {

    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true)
    private void craftproxy$addBadge(Entity entity, CallbackInfoReturnable<Component> cir) {
        if (!(entity instanceof Player player)) return;
        Component decorated = ModBadgeManager.decorate(player.getUUID(), cir.getReturnValue());
        if (decorated != cir.getReturnValue()) cir.setReturnValue(decorated);
    }
}
//?} else if >=1.20.5 {
/*import com.mojang.blaze3d.vertex.PoseStack;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(PlayerRenderer.class)
public abstract class NameTagBadgeMixin {

    @ModifyVariable(
            method = "renderNameTag(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At("HEAD"), argsOnly = true)
    private Component craftproxy$addBadge(Component name, AbstractClientPlayer player, Component original,
                                          PoseStack poseStack, MultiBufferSource buffers, int light, float partialTick) {
        return ModBadgeManager.decorate(player.getUUID(), name);
    }
}
*///?} else {
/*import com.mojang.blaze3d.vertex.PoseStack;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(PlayerRenderer.class)
public abstract class NameTagBadgeMixin {

    @ModifyVariable(
            method = "renderNameTag(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/network/chat/Component;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), argsOnly = true)
    private Component craftproxy$addBadge(Component name, AbstractClientPlayer player, Component original,
                                          PoseStack poseStack, MultiBufferSource buffers, int light) {
        return ModBadgeManager.decorate(player.getUUID(), name);
    }
}
*///?}
