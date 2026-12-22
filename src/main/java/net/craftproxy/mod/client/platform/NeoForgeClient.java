package net.craftproxy.mod.client.platform;

//? if neoforge {
/*import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.Gfx;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

// NeoForge entrypoint: connects the NeoForge events to MCTunnelClient.
// Mods are constructed off the main thread, so nothing here may touch MCTunnelClient before the events.
@Mod(value = CraftProxy.MOD_ID, dist = Dist.CLIENT)
public final class NeoForgeClient {
    private boolean started;

    public NeoForgeClient(IEventBus modBus) {
        modBus.addListener(RegisterKeyMappingsEvent.class, event -> MCTunnelClient.keyMappings().forEach(event::register));
        modBus.addListener(RegisterGuiLayersEvent.class, event -> event.registerAboveAll(CraftProxy.id("call_overlay"),
                (graphics, delta) -> MCTunnelClient.drawHud(new Gfx(graphics))));
        modBus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(this::registerEvents));
    }

    private void registerEvents() {
        MCTunnelClient.init();

        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> {
            if (!started) {
                started = true;
                MCTunnelClient.onStarted();
            }
            MCTunnelClient.onTickEnd();
        });
        NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, event -> MCTunnelClient.onStopping());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class, event -> MCTunnelClient.onJoin());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> MCTunnelClient.onDisconnect());
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event -> MCTunnelClient.registerCommands(event.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, event ->
                MCTunnelClient.onScreenInit(event.getScreen(), event.getScreen().width, event::addListener));
        NeoForge.EVENT_BUS.addListener(ScreenEvent.MouseButtonPressed.Pre.class, event -> {
            if (MCTunnelClient.onScreenClick(event.getMouseX(), event.getMouseY(), event.getButton())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener(ScreenEvent.KeyPressed.Pre.class, event -> {
            if (MCTunnelClient.onScreenKey(event.getScreen(), key -> key.matches(event.getKeyCode(), event.getScanCode()))) event.setCanceled(true);
        });
    }
}
*///?}
