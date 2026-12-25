package net.craftproxy.mod.legacy;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.screenshots.ScreenshotUploads;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.client.gui.screens.VanillaScreen;
import net.craftproxy.mod.legacy.mc.client.gui.screens.WidgetButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.List;

/** Entrypoint on Minecraft 1.8.9: connects the Forge events to {@link MCTunnelClient}. */
@Mod(modid = CraftProxy.MOD_ID, useMetadata = true, clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]", acceptableRemoteVersions = "*")
public final class CraftProxyForge {
    private boolean started;

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        MCTunnelClient.keyMappings().forEach(ClientRegistry::registerKeyBinding);
        MCTunnelClient.init();
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new PlayerCosmetics());
        ClientCommandHandler.instance.registerCommand(new Command("host", args -> MCTunnelClient.host()));
        ClientCommandHandler.instance.registerCommand(new Command("craftproxy", CraftProxyForge::command));
        // Forge has no event for closing the game on this version
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (started) MCTunnelClient.onStopping();
        }, "CraftProxy-Stop"));
    }

    private static void command(String[] args) throws CommandException {
        String argument = args.length > 1 ? args[1] : "";
        switch (args.length == 0 ? "" : args[0]) {
            case "copy" -> GuiScreen.setClipboardString(argument);
            case "screenshots" -> ScreenshotUploads.view(0);
            case "upload" -> ScreenshotUploads.upload(CommandBase.parseInt(argument, 1));
            case "view" -> ScreenshotUploads.view(CommandBase.parseInt(argument, 1));
            case "post" -> ScreenshotUploads.showPost(argument);
            default -> {
            }
        }
    }

    @FunctionalInterface
    private interface Action {
        void accept(String[] args) throws CommandException;
    }

    private static final class Command extends CommandBase {
        private final String name;
        private final Action action;

        Command(String name, Action action) {
            this.name = name;
            this.action = action;
        }

        @Override
        public String getCommandName() {
            return name;
        }

        @Override
        public String getCommandUsage(ICommandSender sender) {
            return "/" + name;
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 0;
        }

        @Override
        public void processCommand(ICommandSender sender, String[] args) throws CommandException {
            action.accept(args);
        }
    }

    // --- Game ---

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        net.craftproxy.mod.legacy.mc.client.Minecraft.getInstance();
        if (!started) {
            started = true;
            PlayerCosmetics.installTabList();
            MCTunnelClient.onStarted();
        }
        MCTunnelClient.onTickEnd();
    }

    // Both come from a network thread
    @SubscribeEvent
    public void onJoin(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        net.craftproxy.mod.legacy.mc.client.Minecraft.getInstance().execute(MCTunnelClient::onJoin);
    }

    @SubscribeEvent
    public void onLeave(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        net.craftproxy.mod.legacy.mc.client.Minecraft.getInstance().execute(MCTunnelClient::onDisconnect);
    }

    // --- Drawing ---

    @SubscribeEvent
    public void onHud(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        MCTunnelClient.drawHud(new Gfx(new GuiGraphics()));
    }

    @SubscribeEvent
    public void onFrameStart(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) net.craftproxy.mod.legacy.mc.client.Minecraft.getInstance().runTasks();
    }

    /** Toasts lie above everything, open screens included. */
    @SubscribeEvent
    public void onFrameEnd(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !started) return;
        Minecraft mc = Minecraft.getMinecraft();
        mc.entityRenderer.setupOverlayRendering();
        GlStateManager.pushMatrix();
        net.craftproxy.mod.legacy.mc.client.Minecraft.getInstance().getToasts()
                .render(new GuiGraphics(), new ScaledResolution(mc).getScaledWidth());
        GlStateManager.popMatrix();
    }

    // --- Screens of Minecraft and other mods ---

    @SubscribeEvent
    public void onScreenInit(GuiScreenEvent.InitGuiEvent.Post event) {
        GuiGraphics.updateScale();
        MCTunnelClient.onScreenInit(VanillaScreen.of(event.gui), event.gui.width,
                widget -> event.buttonList.add(new WidgetButton(widget)));
    }

    @SubscribeEvent
    public void onButton(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (!(event.button instanceof WidgetButton button)) return;
        event.setCanceled(true);
        button.playPressSound(Minecraft.getMinecraft().getSoundHandler());
        button.press();
    }

    @SubscribeEvent
    public void onScreenDrawn(GuiScreenEvent.DrawScreenEvent.Post event) {
        if (!(VanillaScreen.of(event.gui) instanceof VanillaScreen screen)) return;
        for (GuiButton button : screen.buttons()) {
            if (!(button instanceof WidgetButton own) || !own.isMouseOver() || own.widget.getTooltip() == null) continue;
            UiRender.tooltip(new Gfx(new GuiGraphics()), UiFont.get(), List.of(own.widget.getTooltip().text().getString()),
                    event.mouseX, event.mouseY, event.gui.width, event.gui.height);
        }
    }

    @SubscribeEvent
    public void onMouse(GuiScreenEvent.MouseInputEvent.Pre event) {
        if (!Mouse.getEventButtonState()) return;
        Minecraft mc = Minecraft.getMinecraft();
        double x = Mouse.getEventX() * (double) event.gui.width / mc.displayWidth;
        double y = event.gui.height - Mouse.getEventY() * (double) event.gui.height / mc.displayHeight - 1;
        if (MCTunnelClient.onScreenClick(x, y, Mouse.getEventButton())) event.setCanceled(true);
    }

    @SubscribeEvent
    public void onKey(GuiScreenEvent.KeyboardInputEvent.Pre event) {
        if (!Keyboard.getEventKeyState() || Keyboard.isRepeatEvent()) return;
        int code = Keyboard.getEventKey();
        if (MCTunnelClient.onScreenKey(VanillaScreen.of(event.gui), key -> key.matches(code, 0))) event.setCanceled(true);
    }
}
