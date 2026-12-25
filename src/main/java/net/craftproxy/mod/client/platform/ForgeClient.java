package net.craftproxy.mod.client.platform;

//? if forge && >=1.13 {
/*import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.Gfx;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

// Connects the Forge events to MCTunnelClient. Only loaded on the client, see ForgeEntrypoint.
// Mods are constructed off the main thread, so nothing here may touch MCTunnelClient before the events.
public final class ForgeClient {
    private static boolean started;

    private ForgeClient() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(ForgeClient::onRegisterKeys);
        modBus.addListener(ForgeClient::onRegisterOverlays);
        modBus.addListener(ForgeClient::onSetup);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        MCTunnelClient.keyMappings().forEach(event::register);
    }

    private static void onRegisterOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("call_overlay", (gui, graphics, partialTick, width, height) -> MCTunnelClient.drawHud(new Gfx(graphics)));
    }

    private static void onSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MCTunnelClient.init();

            IEventBus bus = MinecraftForge.EVENT_BUS;
            bus.addListener(ForgeClient::onTick);
            bus.addListener((GameShuttingDownEvent e) -> MCTunnelClient.onStopping());
            bus.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> MCTunnelClient.onJoin());
            bus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> MCTunnelClient.onDisconnect());
            bus.addListener((RegisterClientCommandsEvent e) -> MCTunnelClient.registerCommands(e.getDispatcher()));
            bus.addListener((ScreenEvent.Init.Post e) -> MCTunnelClient.onScreenInit(e.getScreen(), e.getScreen().width, e::addListener));
            bus.addListener((ScreenEvent.MouseButtonPressed.Pre e) -> {
                if (MCTunnelClient.onScreenClick(e.getMouseX(), e.getMouseY(), e.getButton())) e.setCanceled(true);
            });
            bus.addListener((ScreenEvent.KeyPressed.Pre e) -> {
                if (MCTunnelClient.onScreenKey(e.getScreen(), key -> key.matches(e.getKeyCode(), e.getScanCode()))) e.setCanceled(true);
            });
        });
    }

    private static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!started) {
            started = true;
            MCTunnelClient.onStarted();
        }
        MCTunnelClient.onTickEnd();
    }
}
*///?}
