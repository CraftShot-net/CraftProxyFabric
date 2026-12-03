package net.craftproxy.mod.client.mixin;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** CraftProxy badge in front of the names in the tab list (the column width follows the name). */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void craftproxy$addBadge(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        Component decorated = ModBadgeManager.decorate(ClientCompat.profileId(info.getProfile()), cir.getReturnValue());
        if (decorated != cir.getReturnValue()) cir.setReturnValue(decorated);
    }
}
