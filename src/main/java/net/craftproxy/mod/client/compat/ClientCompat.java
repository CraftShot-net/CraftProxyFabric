package net.craftproxy.mod.client.compat;

import com.mojang.authlib.GameProfile;
import net.craftproxy.mod.client.screens.BanScreen;
import net.craftproxy.mod.client.screens.CraftShotScreen;
import net.craftproxy.mod.client.screens.SocialScreen;
import net.craftproxy.mod.client.social.AccountBan;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
//? if >=26.2 {
import net.minecraft.server.MinecraftServer;
//?}

import java.net.URI;
import java.util.UUID;

/**
 * Small helpers for Minecraft APIs that moved or changed shape between the supported versions.
 */
public final class ClientCompat {
    public static final int LAN_PORT = 25565;

    private ClientCompat() {
    }

    public static Identifier id(String namespace, String path) {
        //? if >=1.21 {
        return Identifier.fromNamespaceAndPath(namespace, path);
        //?} else {
        //return new Identifier(namespace, path);
        //?}
    }

    public static Screen currentScreen() {
        //? if >=26.2 {
        return Minecraft.getInstance().gui.screen();
        //?} else {
        //return Minecraft.getInstance().screen;
        //?}
    }

    public static void setScreen(Screen screen) {
        if (AccountBan.current() != null && (screen instanceof SocialScreen || screen instanceof CraftShotScreen)) {
            Screen current = currentScreen();
            if (current instanceof BanScreen) return;
            screen = new BanScreen(current);
        }
        //? if >=26.2 {
        Minecraft.getInstance().gui.setScreen(screen);
        //?} else {
        //Minecraft.getInstance().setScreen(screen);
        //?}
    }

    public static void addToast(Toast toast) {
        //? if >=26.2 {
        Minecraft.getInstance().gui.toastManager().addToast(toast);
        //?} else if >=1.21.2 {
        //Minecraft.getInstance().getToastManager().addToast(toast);
        //?} else {
        //Minecraft.getInstance().getToasts().addToast(toast);
        //?}
    }

    /** Opens the integrated server to LAN on {@link #LAN_PORT}, with the game mode and guest commands set in the host menu. */
    public static void publishLan(IntegratedServer server) {
        if (server.isPublished()) return;
        //? if >=26.3 {
        server.publishServer(MinecraftServer.MultiplayerScope.LAN, LAN_PORT);
        //?} else if >=26.2 {
        //server.publishServer(MinecraftServer.MultiplayerScope.LAN, server.getDefaultGameType(), HostControls.guestCommands(server), LAN_PORT);
        //?} else {
        //server.publishServer(server.getDefaultGameType(), HostControls.guestCommands(server), LAN_PORT);
        //?}
    }

    /** Shows a message in the local player's chat. */
    public static void chat(Component message) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        //? if >=26.1 {
        player.sendSystemMessage(message);
        //?} else {
        //player.displayClientMessage(message, false);
        //?}
    }

    /** Shows a short message above the hotbar (action bar). */
    public static void overlay(Component message) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        //? if >=26.1 {
        player.sendOverlayMessage(message);
        //?} else {
        //player.displayClientMessage(message, true);
        //?}
    }

    /** Leaves the current level the same way on every version. */
    public static void disconnectLevel(Minecraft mc) {
        if (mc.level == null) return;
        //? if >=1.21.6 {
        mc.level.disconnect(Component.empty());
        //?} else {
        //mc.level.disconnect();
        //?}
    }

    /** Style that copies {@code text} to the clipboard on click and shows {@code hover} as tooltip. */
    public static Style copyOnClick(Style style, String text, Component hover) {
        //? if >=1.21.5 {
        return style.withClickEvent(new ClickEvent.CopyToClipboard(text))
                .withHoverEvent(new HoverEvent.ShowText(hover));
        //?} else {
        /*return style.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, text))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));
        *///?}
    }

    /** Style that runs {@code command} on click and shows {@code hover} as tooltip. */
    public static Style runOnClick(Style style, String command, Component hover) {
        //? if >=1.21.5 {
        return style.withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(hover));
        //?} else {
        /*return style.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover));
        *///?}
    }

    /** Opens {@code uri} in the system browser without asking. */
    public static void openUri(URI uri) {
        //? if >=26.3 {
        com.mojang.blaze3d.Blaze3D.openUri(uri);
        //?} else if >=1.21.11 {
        //net.minecraft.util.Util.getPlatform().openUri(uri);
        //?} else {
        //net.minecraft.Util.getPlatform().openUri(uri);
        //?}
    }

    /** Asks the player to confirm, then opens {@code url} in the browser; returns to {@code parent} afterwards. */
    public static void openLink(Screen parent, String url) {
        //? if >=1.20.5 {
        ConfirmLinkScreen.confirmLinkNow(parent, URI.create(url));
        //?} else {
        //ConfirmLinkScreen.confirmLinkNow(url, parent, false);
        //?}
    }

    /** Style drawn with the font {@code font} (a {@code assets/<ns>/font/<path>.json}). */
    public static Style withFont(Style style, Identifier font) {
        //? if >=1.21.9 {
        return style.withFont(new net.minecraft.network.chat.FontDescription.Resource(font));
        //?} else {
        //return style.withFont(font);
        //?}
    }

    public static UUID profileId(GameProfile profile) {
        //? if >=1.21.9 {
        return profile.id();
        //?} else {
        //return profile.getId();
        //?}
    }

    /** Whether Ctrl (Cmd on macOS) is held. */
    public static boolean controlDown() {
        //? if >=1.21.9 {
        return Minecraft.getInstance().hasControlDown();
        //?} else {
        //return Screen.hasControlDown();
        //?}
    }

    public static boolean shiftDown() {
        //? if >=1.21.9 {
        return Minecraft.getInstance().hasShiftDown();
        //?} else {
        //return Screen.hasShiftDown();
        //?}
    }

    /** Whether a vanilla widget is shown (the field became protected in 26.4). */
    public static boolean isVisible(AbstractWidget widget) {
        //? if >=26.4 {
        return widget.isVisible();
        //?} else {
        //return widget.visible;
        //?}
    }

    public static void setVisible(AbstractWidget widget, boolean visible) {
        //? if >=26.4 {
        widget.setVisible(visible);
        //?} else {
        //widget.visible = visible;
        //?}
    }

    /** Plays a non-positional UI sound. Vanilla's default UI volume is 0.25. */
    public static void playUiSound(Holder<SoundEvent> sound, float pitch, float volume) {
        //? if >=26.4 {
        SimpleSoundInstance instance = SimpleSoundInstance.forUI(sound, pitch, volume);
        //?} else {
        //SimpleSoundInstance instance = SimpleSoundInstance.forUI(sound.value(), pitch, volume);
        //?}
        Minecraft.getInstance().getSoundManager().play(instance);
    }

    public static String gameVersionName() {
        //? if >=1.21.6 {
        return net.minecraft.SharedConstants.getCurrentVersion().name();
        //?} else {
        //return net.minecraft.SharedConstants.getCurrentVersion().getName();
        //?}
    }
}
