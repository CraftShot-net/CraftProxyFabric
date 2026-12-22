package net.craftproxy.mod.client.platform;

//? if fabric {
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.Gfx;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
//?}
//? if fabric && >=26.1 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
//?}
//? if fabric && <26.1 {
//import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
//?}
//? if fabric && >=1.21.6 {
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
//?}
//? if fabric && <1.21.6 {
//import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
//?}
//? if fabric && >=1.21.9 {
import net.craftproxy.mod.client.cosmetics.CustomCapeLayer;
import net.craftproxy.mod.client.managers.CapeManager;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
//?}
//? if fabric && >=1.21.9 && <26.1 {
//import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
//?}

//? if fabric {
/** Fabric entrypoint: connects the Fabric API events to {@link MCTunnelClient}. */
public final class FabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        //? if >=26.1 {
        MCTunnelClient.keyMappings().forEach(KeyMappingHelper::registerKeyMapping);
        //?} else {
        //MCTunnelClient.keyMappings().forEach(KeyBindingHelper::registerKeyBinding);
        //?}
        MCTunnelClient.init();

        ClientLifecycleEvents.CLIENT_STARTED.register(client -> MCTunnelClient.onStarted());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> MCTunnelClient.onStopping());
        ClientTickEvents.END_CLIENT_TICK.register(client -> MCTunnelClient.onTickEnd());
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> MCTunnelClient.onJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> MCTunnelClient.onDisconnect());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> MCTunnelClient.registerCommands(dispatcher));

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            //? if >=26.1 {
            MCTunnelClient.onScreenInit(screen, width, widget -> Screens.getWidgets(screen).add(widget));
            //?} else {
            //MCTunnelClient.onScreenInit(screen, width, widget -> Screens.getButtons(screen).add(widget));
            //?}
            //? if >=1.21.9 {
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                    !MCTunnelClient.onScreenClick(event.x(), event.y(), event.button()));
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
                    !MCTunnelClient.onScreenKey(s, key -> key.matches(event)));
            //?} else {
            /*ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) ->
                    !MCTunnelClient.onScreenClick(mouseX, mouseY, button));
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, keyCode, scanCode, modifiers) ->
                    !MCTunnelClient.onScreenKey(s, key -> key.matches(keyCode, scanCode)));
            *///?}
        });

        //? if >=26.4 {
        HudElementRegistry.addLast(CraftProxy.id("call_overlay"), graphics -> MCTunnelClient.drawHud(new Gfx(graphics)));
        //?} else if >=1.21.6 {
        //HudElementRegistry.addLast(CraftProxy.id("call_overlay"), (graphics, delta) -> MCTunnelClient.drawHud(new Gfx(graphics)));
        //?} else {
        //HudRenderCallback.EVENT.register((graphics, delta) -> MCTunnelClient.drawHud(new Gfx(graphics)));
        //?}

        // Before 1.21.9 capes are injected through AbstractClientPlayerMixin instead.
        //? if >=26.1 {
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((entityType, entityRenderer, registrationHelper, context) -> {
        //?} else if >=1.21.9 {
        //LivingEntityFeatureRendererRegistrationCallback.EVENT.register((entityType, entityRenderer, registrationHelper, context) -> {
        //?}
        //? if >=1.21.9 {
            if (entityRenderer instanceof AvatarRenderer<?> avatarRenderer) {
                registrationHelper.register(new CustomCapeLayer(avatarRenderer, context.getModelSet(), context.getEquipmentAssets()));
            }
        });

        LivingEntityFeatureRenderEvents.ALLOW_CAPE_RENDER.register(state -> {
            if (state instanceof AvatarRenderState avatarState) {
                return CapeManager.getCapeFor(avatarState.id) == null;
            }
            return true;
        });
        //?}
    }
}
//?}
