package net.craftproxy.mod.legacy.mc.client;

import com.mojang.authlib.minecraft.MinecraftSessionService;
import net.craftproxy.mod.legacy.mc.client.gui.Font;
import net.craftproxy.mod.legacy.mc.client.gui.components.toasts.ToastComponent;
import net.craftproxy.mod.legacy.mc.client.gui.screens.Screen;
import net.craftproxy.mod.legacy.mc.client.gui.screens.VanillaScreen;
import net.craftproxy.mod.legacy.mc.client.multiplayer.ClientLevel;
import net.craftproxy.mod.legacy.mc.client.multiplayer.ClientPacketListener;
import net.craftproxy.mod.legacy.mc.client.multiplayer.ServerData;
import net.craftproxy.mod.legacy.mc.client.player.LocalPlayer;
import net.craftproxy.mod.legacy.mc.client.renderer.texture.TextureManager;
import net.craftproxy.mod.legacy.mc.client.resources.SkinManager;
import net.craftproxy.mod.legacy.mc.client.server.IntegratedServer;
import net.craftproxy.mod.legacy.mc.client.sounds.SoundManager;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.multiplayer.WorldClient;
import org.lwjgl.opengl.Display;

import java.io.File;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** View of the running game with the names of newer versions. The public fields are refreshed by {@link #getInstance} and every tick. */
public final class Minecraft {
    private static final Minecraft INSTANCE = new Minecraft();

    public volatile LocalPlayer player;
    public volatile ClientLevel level;
    public volatile Screen screen;
    public final Font font = new Font();
    public final Options options = new Options();
    public final MouseHandler mouseHandler = new MouseHandler();
    public final KeyboardHandler keyboardHandler = new KeyboardHandler();
    public final File gameDirectory = game().mcDataDir;

    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final Window window = new Window();
    private final TextureManager textures = new TextureManager();
    private final SoundManager sounds = new SoundManager();
    private final SkinManager skins = new SkinManager();
    private final LanguageManager languages = new LanguageManager();
    private final ToastComponent toasts = new ToastComponent();

    private Minecraft() {
    }

    private static net.minecraft.client.Minecraft game() {
        return net.minecraft.client.Minecraft.getMinecraft();
    }

    public static Minecraft getInstance() {
        INSTANCE.refresh();
        return INSTANCE;
    }

    /** For fields of screens: {@link #getInstance} creates screens itself while refreshing. */
    public static Minecraft unrefreshed() {
        return INSTANCE;
    }

    public void refresh() {
        EntityPlayerSP currentPlayer = game().thePlayer;
        LocalPlayer oldPlayer = player;
        if (currentPlayer == null) player = null;
        else if (oldPlayer == null || oldPlayer.entity() != currentPlayer) player = new LocalPlayer(currentPlayer);

        WorldClient currentWorld = game().theWorld;
        ClientLevel oldLevel = level;
        if (currentWorld == null) level = null;
        else if (oldLevel == null || oldLevel.world() != currentWorld) level = new ClientLevel(currentWorld);

        screen = VanillaScreen.of(game().currentScreen);
    }

    /**
     * Runs on the game thread; right away when already there. Not through the game's own queue: that one stays
     * locked while a task runs, and leaving a world inside it waits forever for a network thread that needs the lock.
     */
    public void execute(Runnable task) {
        if (game().isCallingFromMinecraftThread()) task.run();
        else tasks.add(task);
    }

    /** Runs what other threads handed over; called every frame. */
    public void runTasks() {
        for (Runnable task; (task = tasks.poll()) != null; ) {
            refresh();
            try {
                task.run();
            } catch (Exception e) {
                System.err.println("[CraftProxy] Task failed: " + e);
                e.printStackTrace();
            }
        }
    }

    public void setScreen(Screen screen) {
        GuiScreen target = screen instanceof VanillaScreen vanilla ? vanilla.wrapped() : screen;
        game().displayGuiScreen(target);
        refresh();
    }

    public User getUser() {
        return new User(game().getSession());
    }

    public MinecraftSessionService getMinecraftSessionService() {
        return game().getSessionService();
    }

    public IntegratedServer getSingleplayerServer() {
        net.minecraft.server.integrated.IntegratedServer server = game().getIntegratedServer();
        return server == null || !game().isIntegratedServerRunning() ? null : new IntegratedServer(server);
    }

    public ClientPacketListener getConnection() {
        return game().getNetHandler() == null ? null : new ClientPacketListener(game().getNetHandler());
    }

    public ServerData getCurrentServer() {
        net.minecraft.client.multiplayer.ServerData server = game().getCurrentServerData();
        return server == null ? null : new ServerData(server.serverName, server.serverIP, server.isOnLAN());
    }

    public boolean isWindowActive() {
        return Display.isActive();
    }

    public Window getWindow() {
        return window;
    }

    public TextureManager getTextureManager() {
        return textures;
    }

    public SoundManager getSoundManager() {
        return sounds;
    }

    public SkinManager getSkinManager() {
        return skins;
    }

    public LanguageManager getLanguageManager() {
        return languages;
    }

    /** The models are not loaded from files on this version. */
    public Object getEntityModels() {
        return null;
    }

    public ToastComponent getToasts() {
        return toasts;
    }
}
