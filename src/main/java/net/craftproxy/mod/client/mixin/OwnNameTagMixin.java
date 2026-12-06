package net.craftproxy.mod.client.mixin;

// Shows your own name tag in third person when "Show your name tag" is on.
// Vanilla never shows it: LivingEntityRenderer#shouldShowName hides every name tag of the camera
// entity, which is the local player unless you spectate someone. This only adds the local player
// and otherwise keeps the vanilla rules: no tag in first person, with the HUD hidden (F1), while
// invisible, while something rides you, or when your team hides name tags. The CraftProxy badge
// comes on top through NameTagBadgeMixin, as for other players. With the setting off nothing changes.

import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.scores.Team;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
public abstract class OwnNameTagMixin {

    //? if >=1.21.2 {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("HEAD"), cancellable = true)
    private void craftproxy$showOwnNameTag(LivingEntity entity, double distanceSq, CallbackInfoReturnable<Boolean> cir) {
        if (craftproxy$shouldShowOwn(entity)) cir.setReturnValue(true);
    }
    //?} else {
    /*@Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void craftproxy$showOwnNameTag(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (craftproxy$shouldShowOwn(entity)) cir.setReturnValue(true);
    }
    *///?}

    private static boolean craftproxy$shouldShowOwn(LivingEntity entity) {
        if (!ClientSettings.get(Toggle.SHOW_OWN_NAMETAG)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || entity != mc.player || entity != mc.getCameraEntity()) return false;
        if (mc.options.getCameraType().isFirstPerson()) return false;
        //? if >=26.2 {
        if (mc.gui.hud.isHidden()) return false;
        //?} else {
        /*if (mc.options.hideGui) return false;
        *///?}
        if (entity.isInvisibleTo(mc.player) || entity.isVehicle()) return false;

        Team team = entity.getTeam();
        if (team != null) {
            Team.Visibility visibility = team.getNameTagVisibility();
            // You are in your own team, so "hide for own team" hides your tag as well.
            if (visibility == Team.Visibility.NEVER || visibility == Team.Visibility.HIDE_FOR_OWN_TEAM) return false;
        }
        return true;
    }
}
