package net.craftproxy.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.chat.ChatNotifications;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.chat.CraftShotChatService;
import net.craftproxy.mod.client.craftshot.CraftShotNotifications;
import net.craftproxy.mod.client.screenshots.ScreenshotUploads;
import net.craftproxy.mod.client.dto.AuthResponseDto;
import net.craftproxy.mod.client.gui.ChatToast;
import net.craftproxy.mod.client.gui.IconButton;
import net.craftproxy.mod.client.gui.LabeledButton;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.utils.InputActivity;
import net.craftproxy.mod.client.utils.MojangSession;
import net.craftproxy.mod.client.managers.ModBadgeManager;
import net.craftproxy.mod.client.managers.TunnelManager;
import net.craftproxy.mod.client.managers.WardrobeManager;
import net.craftproxy.mod.client.rpc.DiscordRPCManager;
import net.craftproxy.mod.client.screens.SettingsScreen;
import net.craftproxy.mod.client.screens.ScreenshotsScreen;
import net.craftproxy.mod.client.screens.SocialScreen;
import net.craftproxy.mod.client.social.WorldGroups;
import net.craftproxy.mod.client.screens.WardrobeScreen;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.update.AutoUpdater;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.craftproxy.mod.client.utils.SkinManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
//?} else {
/*import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
*///?}
//? if >=1.21.9 {
import net.craftproxy.mod.client.cosmetics.CustomCapeLayer;
import net.craftproxy.mod.client.managers.CapeManager;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
//?}
//? if >=1.21.9 && <26.1 {
//import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
//?}
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
//? if >=1.21 {
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
//?} else {
//import net.minecraft.client.gui.screens.controls.KeyBindsScreen;
//?}
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

public class MCTunnelClient implements ClientModInitializer {
    private static final String TRANSLATION_PREFIX = "message.craftproxy.client.";
    public static MCTunnelClient instance;
    public static TunnelClient tunnelClient;
    public static String apiToken = null;
    /** CraftShot social-core token; {@code null} until federated auth succeeds. */
    public static String craftshotToken = null;
    public static Integer craftshotUserId = null;
    private static String lastKnownMcToken = null;
    //? if >=1.21.9 {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(CraftProxy.id("keys"));
    //?} else {
    //public static final String CATEGORY = "key.category.craftproxy.keys";
    //?}
    //? if >=26.3 {
    private static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYBOARD;
    //?} else {
    //private static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYSYM;
    //?}
    private static final KeyMapping openFriendsKey = registerKey(new KeyMapping("key.craftproxy.open_friends", KEYBOARD, InputConstants.KEY_I, CATEGORY));
    private static final KeyMapping openWardrobeKey = registerKey(new KeyMapping("key.craftproxy.open_wardrobe", KEYBOARD, InputConstants.KEY_H, CATEGORY));
    private static final KeyMapping openSettingsKey = registerKey(new KeyMapping("key.craftproxy.open_settings", KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
    // Unbound by default: every F key near F2 is taken by vanilla, and a letter would clash with other mods.
    private static final KeyMapping openScreenshotsKey = registerKey(new KeyMapping("key.craftproxy.open_screenshots", KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
    // In-game CraftShot (feed, profiles, notifications); J is free in vanilla
    private static final KeyMapping openCraftShotKey = registerKey(new KeyMapping("key.craftproxy.open_craftshot", KEYBOARD, InputConstants.KEY_J, CATEGORY));
    // Calls: unbound by default, players pick keys that fit their setup.
    private static final KeyMapping callAnswerKey = registerKey(new KeyMapping("key.craftproxy.call_answer", KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
    private static final KeyMapping callMuteKey = registerKey(new KeyMapping("key.craftproxy.call_mute", KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
    private static final KeyMapping callDeafenKey = registerKey(new KeyMapping("key.craftproxy.call_deafen", KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
    // Hotkey pressed inside a menu; run on the next tick so the typed character does not reach the new screen.
    private static Runnable pendingHotkeyAction;

    // Layout for the vertical mod-button column next to the (204px wide) vanilla pause menu.
    private static final int MOD_BUTTON_MARGIN = 2;
    private static final int MOD_BUTTON_COLUMN_TOP = 92;

    private static KeyMapping registerKey(KeyMapping key) {
        //? if >=26.1 {
        return KeyMappingHelper.registerKeyMapping(key);
        //?} else {
        //return KeyBindingHelper.registerKeyBinding(key);
        //?}
    }

    @Override
    public void onInitializeClient() {
        final Minecraft mc = Minecraft.getInstance();
        tunnelClient = new TunnelClient();
        instance = this;

        ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
            lastKnownMcToken = mc.getUser().getAccessToken();
            authenticate(mc);

            if (ClientSettings.get(Toggle.DISCORD_PRESENCE)) DiscordRPCManager.init();
            AutoUpdater.start();
        });

        ClientSettings.addListener(MCTunnelClient::onSettingChanged);

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (ClientSettings.get(Toggle.MENU_BUTTONS)) {
                if (screen instanceof PauseScreen) addPauseMenuButtons(screen, scaledWidth);
                else if (screen instanceof TitleScreen) addTitleMenuButtons(screen, scaledWidth);
            }

            // Chat toasts are regular vanilla toasts; clicks are routed through the screen events
            // so the toast can open the conversation (works on title, pause and social screens).
            //? if >=1.21.9 {
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                    !ChatToast.clickAt(event.x(), event.y(), event.button())
                            && !net.craftproxy.mod.client.gui.CraftShotToast.clickAt(event.x(), event.y(), event.button()));
            //?} else {
            /*ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) ->
                    !ChatToast.clickAt(mouseX, mouseY, button)
                            && !net.craftproxy.mod.client.gui.CraftShotToast.clickAt(mouseX, mouseY, button));
            *///?}

            // Vanilla only fires key mappings without an open screen, so menus get the hotkeys here.
            //? if >=1.21.9 {
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
                    !handleMenuHotkey(s, openFriendsKey.matches(event), openWardrobeKey.matches(event))
                            && !handleSettingsHotkey(s, openSettingsKey.matches(event))
                            && !handleScreenshotsHotkey(s, openScreenshotsKey.matches(event))
                            && !handleCraftShotHotkey(s, openCraftShotKey.matches(event)));
            //?} else {
            /*ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, modifiers) ->
                    !handleMenuHotkey(s, openFriendsKey.matches(key, scancode), openWardrobeKey.matches(key, scancode))
                            && !handleSettingsHotkey(s, openSettingsKey.matches(key, scancode))
                            && !handleScreenshotsHotkey(s, openScreenshotsKey.matches(key, scancode))
                            && !handleCraftShotHotkey(s, openCraftShotKey.matches(key, scancode)));
            *///?}
        });

        // Call overlay (members, who speaks) on top of the game HUD
        //? if >=26.4 {
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(CraftProxy.id("call_overlay"),
                graphics -> net.craftproxy.mod.client.voice.CallOverlay.draw(new net.craftproxy.mod.client.compat.Gfx(graphics)));
        //?} else if >=26.1 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(CraftProxy.id("call_overlay"),
                (graphics, delta) -> net.craftproxy.mod.client.voice.CallOverlay.draw(new net.craftproxy.mod.client.compat.Gfx(graphics)));
        *///?} else if >=1.21.6 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(CraftProxy.id("call_overlay"),
                (graphics, delta) -> net.craftproxy.mod.client.voice.CallOverlay.draw(new net.craftproxy.mod.client.compat.Gfx(graphics)));
        *///?} else {
        /*net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register(
                (graphics, delta) -> net.craftproxy.mod.client.voice.CallOverlay.draw(new net.craftproxy.mod.client.compat.Gfx(graphics)));
        *///?}

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            SkinManager.tick(client);
            WorldGroups.tick(client);
            InputActivity.tick(client);
            net.craftproxy.mod.client.voice.Calls.tick();
            while (callAnswerKey.consumeClick()) net.craftproxy.mod.client.voice.Calls.answerOrHangUp();
            while (callMuteKey.consumeClick()) net.craftproxy.mod.client.voice.Calls.toggleMute();
            while (callDeafenKey.consumeClick()) net.craftproxy.mod.client.voice.Calls.toggleDeafen();

            if (pendingHotkeyAction != null) {
                Runnable action = pendingHotkeyAction;
                pendingHotkeyAction = null;
                action.run();
            }

            while (openFriendsKey.consumeClick()) {
                if (ClientCompat.currentScreen() == null && apiToken != null) {
                    ClientCompat.setScreen(SocialScreen.getInstance());
                }
            }

            while (openWardrobeKey.consumeClick()) {
                if (ClientCompat.currentScreen() == null && apiToken != null) {
                    ClientCompat.setScreen(WardrobeScreen.getInstance());
                }
            }

            while (openSettingsKey.consumeClick()) {
                if (ClientCompat.currentScreen() == null) {
                    SettingsScreen.open();
                }
            }

            while (openCraftShotKey.consumeClick()) {
                if (ClientCompat.currentScreen() == null && apiToken != null) {
                    net.craftproxy.mod.client.screens.CraftShotScreen.open();
                }
            }

            while (openScreenshotsKey.consumeClick()) {
                if (ClientCompat.currentScreen() == null) {
                    ScreenshotsScreen.open(null, null);
                }
            }

            //detect account switch

            String currentMcToken = mc.getUser().getAccessToken();

            // If the token changed...
            if (lastKnownMcToken != null && !lastKnownMcToken.equals(currentMcToken)) {
                lastKnownMcToken = currentMcToken;
                apiToken = null;
                craftshotToken = null;
                craftshotUserId = null;
                ChatServices.reset();
                net.craftproxy.mod.client.craftshot.CraftShotNotifications.reset();
                net.craftproxy.mod.client.screens.CraftShotScreen.forget();

                // If the tunnel is currently active, kill it immediately
                if (tunnelClient.isConnected()) {
                    tunnelClient.disconnect();
                    if (mc.player != null) {
                        ClientCompat.chat(tr("account_changed_disconnected").withStyle(ChatFormatting.RED));
                    }
                }

                // Check if the new token is actually a real token (not offline/temporary)
                boolean isRealToken = currentMcToken.length() > 20;

                if (isRealToken) {
                    System.out.println("[CraftProxy] Valid new account detected! Re-authenticating...");
                    authenticate(mc);
                } else {
                    System.out.println("[CraftProxy] Account cleared/offline. Waiting for valid login...");
                    loginGeneration.incrementAndGet(); // stop retries for the previous account
                    FriendManager.shutdownAndSetOffline();
                    WardrobeManager.shutdown();
                }
            }
        });
        // Run by the [Upload] link next to "Saved screenshot as ...".
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> ScreenshotUploads.registerCommand(dispatcher));
        //? if >=26.1 {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(ClientCommands.literal("host").executes(ctx -> {
        //?} else {
        //ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(ClientCommandManager.literal("host").executes(ctx -> {
        //?}


            if (mc.getSingleplayerServer() == null) {
                ctx.getSource().sendFeedback(tr("singleplayer_required").withStyle(ChatFormatting.RED));
                return 0;
            }

            if (tunnelClient.isConnected()) {
                ctx.getSource().sendFeedback(tr("already_hosting_prefix").withStyle(ChatFormatting.YELLOW).append(Component.literal(tunnelClient.getHostname()).withStyle(ChatFormatting.WHITE)));
                return 0;
            }


            TunnelManager.host(mc, tunnelClient, hostname -> {});

            return 1;
        })));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            clientStopping = true;
            if (tunnelClient.isConnected()) tunnelClient.disconnect();
            FriendManager.shutdownAndSetOffline();
            WardrobeManager.shutdown();
            ChatServices.reset();
            DiscordRPCManager.shutdown();
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            DiscordRPCManager.updateDiscordPresence(mc);
            ModBadgeManager.clear();
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (tunnelClient.isConnected()) { tunnelClient.disconnect();
                FriendManager.getInstance().clearWorldInvites();
            }
            DiscordRPCManager.updateDiscordPresence(mc);
        });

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

        // Daemon thread so it never keeps the JVM alive after the client shuts down.
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "CraftProxy-Heartbeat");
            t.setDaemon(true);
            return t;
        }).scheduleAtFixedRate(() -> {
            try {
                if (apiToken != null) {
                    FriendManager.getInstance().sendHeartbeat();
                }
            } catch (Exception ignored) {
                // ignore to keep thread alive
            }

            try {
                DiscordRPCManager.updateDiscordPresence(mc);
            } catch (Exception e) {
                System.out.println("[CraftProxy] Discord presence update failed: " + e);
                e.printStackTrace();
            }

        }, 10, 30, TimeUnit.SECONDS);

    }

    /** Opens (or toggles) the social / wardrobe screen from any menu; returns true when the key was used. */
    private static boolean handleMenuHotkey(Screen screen, boolean social, boolean wardrobe) {
        if ((!social && !wardrobe) || apiToken == null || isTyping(screen)) return false;
        Screen target = social ? SocialScreen.getInstance() : WardrobeScreen.getInstance();
        pendingHotkeyAction = () -> {
            Screen current = ClientCompat.currentScreen();
            if (current == target) {
                ClientCompat.setScreen(null);
                return;
            }
            // Close containers properly so the server knows the menu is gone.
            if (current instanceof AbstractContainerScreen<?>) current.onClose();
            ClientCompat.setScreen(target);
        };
        return true;
    }

    /** Opens in-game CraftShot from any menu, or closes it when it is already open. */
    private static boolean handleCraftShotHotkey(Screen screen, boolean craftShot) {
        if (!craftShot || apiToken == null || isTyping(screen)) return false;
        pendingHotkeyAction = () -> {
            Screen current = ClientCompat.currentScreen();
            if (current instanceof net.craftproxy.mod.client.screens.CraftShotScreen) {
                ClientCompat.setScreen(null);
                return;
            }
            if (current instanceof AbstractContainerScreen<?>) current.onClose();
            net.craftproxy.mod.client.screens.CraftShotScreen.open();
        };
        return true;
    }

    /** Opens the settings from any menu, or closes them when they are already open. */
    private static boolean handleSettingsHotkey(Screen screen, boolean settings) {
        if (!settings || isTyping(screen)) return false;
        pendingHotkeyAction = () -> {
            Screen current = ClientCompat.currentScreen();
            if (current instanceof SettingsScreen settingsScreen) {
                settingsScreen.onClose();
                return;
            }
            if (current instanceof AbstractContainerScreen<?>) {
                current.onClose();
                ClientCompat.setScreen(new SettingsScreen(null));
                return;
            }
            SettingsScreen.open();
        };
        return true;
    }

    /** Opens the screenshot manager from any menu, or closes it when it is already open. */
    private static boolean handleScreenshotsHotkey(Screen screen, boolean screenshots) {
        if (!screenshots || isTyping(screen)) return false;
        pendingHotkeyAction = () -> {
            Screen current = ClientCompat.currentScreen();
            if (current instanceof ScreenshotsScreen screenshotsScreen) {
                screenshotsScreen.onClose();
                return;
            }
            if (current instanceof AbstractContainerScreen<?>) {
                current.onClose();
                ScreenshotsScreen.open(null, null);
                return;
            }
            ScreenshotsScreen.open(current, null);
        };
        return true;
    }

    /** Runs {@code action} at the end of the next client tick, e.g. to open a screen after the chat closed. */
    public static void runNextTick(Runnable action) {
        pendingHotkeyAction = action;
    }

    /** Applies settings that have an effect outside the settings screen right away. */
    private static void onSettingChanged(Toggle toggle) {
        Minecraft mc = Minecraft.getInstance();
        switch (toggle) {
            case APPEAR_OFFLINE, SHOW_MY_BADGE -> reportPresenceIfConnected();
            case SHOW_OTHER_BADGES -> ModBadgeManager.clear();
            case DISCORD_PRESENCE -> DiscordRPCManager.setEnabled(ClientSettings.get(Toggle.DISCORD_PRESENCE));
            case DISCORD_SHOW_SERVER -> DiscordRPCManager.updateDiscordPresence(mc);
            default -> {
            }
        }
    }

    private static void reportPresenceIfConnected() {
        if (apiToken != null && FriendManager.isInitialized()) {
            FriendManager.getInstance().reportCurrentPresence();
        }
    }

    private static boolean isTyping(Screen screen) {
        if (screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen || screen instanceof KeyBindsScreen) return true;
        // Follow the focus down: text fields often sit inside tabs or container widgets
        // (e.g. the add-friend field in vanilla's friends overlay), not directly in the screen.
        GuiEventListener focused = screen.getFocused();
        for (int depth = 0; focused != null && depth < 16; depth++) {
            if (focused instanceof EditBox || focused instanceof MultiLineEditBox) return focused.isFocused();
            if (!(focused instanceof ContainerEventHandler container)) break;
            focused = container.getFocused();
        }
        return false;
    }

    private static final Identifier FRIENDS_ICON = CraftProxy.id("textures/gui/icon_friends.png");
    private static final Identifier WARDROBE_ICON = CraftProxy.id("textures/gui/icon_wardrobe.png");
    private static final Identifier DISCORD_ICON = CraftProxy.id("textures/gui/icon_discord.png");
    private static final String DISCORD_URL = Endpoints.discord();

    private static List<AbstractWidget> widgetsOf(Screen screen) {
        //? if >=26.1 {
        return Screens.getWidgets(screen);
        //?} else {
        //return Screens.getButtons(screen);
        //?}
    }

    private static Optional<AbstractWidget> findButtonByText(Screen screen, String text) {
        return widgetsOf(screen).stream()
                .filter(widget -> widget instanceof Button button && button.getMessage().getString().equals(text))
                .findFirst();
    }

    // --- Menu buttons ---------------------------------------------------------------------
    // Labeled column like other client mods use; falls back to the compact icon row when the
    // player prefers it or the column would not fit next to the vanilla buttons.

    private static final int MENU_BUTTON_H = 20;
    private static final int MENU_BUTTON_STEP = 24;

    /** One entry of the menu button column. */
    private record MenuEntry(Component label, Identifier texture, Icon glyph, Button.OnPress onPress,
                             boolean needsConnection, IntSupplier badge) {
    }

    private static MenuEntry socialEntry() {
        return new MenuEntry(tr("open_friends_button"), FRIENDS_ICON, null, button -> {
            if (apiToken != null) ClientCompat.setScreen(SocialScreen.getInstance());
        }, true, MCTunnelClient::pendingSocialCount);
    }

    private static MenuEntry wardrobeEntry() {
        return new MenuEntry(tr("open_wardrobe_button"), WARDROBE_ICON, null, button -> {
            if (apiToken != null) ClientCompat.setScreen(WardrobeScreen.getInstance());
        }, true, () -> 0);
    }

    private static MenuEntry settingsEntry() {
        return new MenuEntry(tr("open_settings_button"), null, Icon.GEAR, button -> SettingsScreen.open(), false, () -> 0);
    }

    private static MenuEntry screenshotsEntry(Screen screen) {
        return new MenuEntry(tr("open_screenshots_button"), null, Icon.IMAGE, button -> ScreenshotsScreen.open(screen, null), false, () -> 0);
    }

    /** CraftShot first in the column: it is the mod's social feed, with the unread notifications as badge. */
    private static MenuEntry craftShotEntry() {
        return new MenuEntry(tr("open_craftshot_button"), null, Icon.CAMERA, button -> {
            if (apiToken != null) net.craftproxy.mod.client.screens.CraftShotScreen.open();
        }, true, CraftShotNotifications::unread);
    }

    private static MenuEntry discordEntry(Screen screen) {
        //? if >=1.20.5 {
        Button.OnPress open = ConfirmLinkScreen.confirmLink(screen, URI.create(DISCORD_URL), false);
        //?} else {
        //Button.OnPress open = ConfirmLinkScreen.confirmLink(DISCORD_URL, screen, false);
        //?}
        return new MenuEntry(tr("open_discord_button"), DISCORD_ICON, null, open, false, () -> 0);
    }

    /** Title screen: labeled column right of the main buttons, or icons in the top-right corner. */
    private static void addTitleMenuButtons(Screen screen, int width) {
        List<MenuEntry> entries = List.of(craftShotEntry(), socialEntry(), wardrobeEntry(), screenshotsEntry(screen), settingsEntry(), discordEntry(screen));
        Optional<AbstractWidget> anchor = findButtonByText(screen, Component.translatable("menu.singleplayer").getString());
        int columnW = labeledWidth(entries);
        if (!ClientSettings.get(Toggle.COMPACT_MENU_BUTTONS) && anchor.isPresent()) {
            int top = anchor.get().getY();
            int bottom = top + entries.size() * MENU_BUTTON_STEP;
            int x = rightEdgeOfRow(screen, anchor.get().getX(), top, bottom) + 8;
            if (x + columnW <= width - 4) {
                addColumn(screen, entries, x, top, columnW);
                return;
            }
        }
        // Compact: right to left in the top-right corner.
        for (int i = 0; i < entries.size(); i++) {
            addMenuButton(screen, entries.get(i), width - 24 - i * 24, 6, 0);
        }
    }

    /** Pause menu: column right of the vanilla buttons, labeled when it fits. */
    private static void addPauseMenuButtons(Screen screen, int width) {
        List<MenuEntry> entries = List.of(craftShotEntry(), socialEntry(), wardrobeEntry(), screenshotsEntry(screen), settingsEntry());
        Optional<AbstractWidget> anchor = findButtonByText(screen, Component.translatable("menu.returnToGame").getString());
        int x = anchor.map(a -> a.getX() + a.getWidth()).orElse(width / 2 + 102) + MOD_BUTTON_MARGIN;
        int y = anchor.map(AbstractWidget::getY).orElse(MOD_BUTTON_COLUMN_TOP);
        int columnW = labeledWidth(entries);
        boolean labeled = !ClientSettings.get(Toggle.COMPACT_MENU_BUTTONS) && x + 2 + columnW <= width - 4;
        if (labeled) addColumn(screen, entries, x + 2, y, columnW);
        else addColumn(screen, entries, x, y, 0);
    }

    /**
     * Rightmost edge of the widgets that start right of {@code fromX} and overlap the rows
     * {@code top..bottom}, so the column also clears small icon buttons next to the main
     * buttons (e.g. accessibility).
     */
    private static int rightEdgeOfRow(Screen screen, int fromX, int top, int bottom) {
        int right = fromX;
        for (AbstractWidget widget : widgetsOf(screen)) {
            if (!ClientCompat.isVisible(widget) || widget.getX() < fromX) continue;
            if (widget.getY() >= bottom || widget.getY() + widget.getHeight() <= top) continue;
            right = Math.max(right, widget.getX() + widget.getWidth());
        }
        return right;
    }

    private static int labeledWidth(List<MenuEntry> entries) {
        return LabeledButton.widthFor(Minecraft.getInstance().font, entries.stream().map(MenuEntry::label).toArray(Component[]::new));
    }

    /** Stacks the entries vertically; {@code labeledWidth} 0 means square icon buttons. */
    private static void addColumn(Screen screen, List<MenuEntry> entries, int x, int y, int labeledWidth) {
        for (int i = 0; i < entries.size(); i++) {
            addMenuButton(screen, entries.get(i), x, y + i * MENU_BUTTON_STEP, labeledWidth);
        }
    }

    private static void addMenuButton(Screen screen, MenuEntry entry, int x, int y, int labeledWidth) {
        Button button;
        if (labeledWidth > 0) {
            button = new LabeledButton(x, y, labeledWidth, MENU_BUTTON_H, entry.label(), entry.texture(), entry.glyph(), entry.onPress())
                    .badge(entry.badge());
        } else {
            IconButton icon = entry.texture() != null
                    ? new IconButton(x, y, MENU_BUTTON_H, entry.texture(), entry.label(), entry.onPress())
                    : new IconButton(x, y, MENU_BUTTON_H, entry.glyph(), entry.label(), entry.onPress());
            button = icon.badge(entry.badge());
        }
        // A labeled button already says what it does; it only needs a tooltip to explain why it is disabled.
        Runnable refresh = () -> {
            boolean usable = !entry.needsConnection() || apiToken != null;
            button.active = usable;
            if (!usable) button.setTooltip(Tooltip.create(tr("not_connected")));
            else button.setTooltip(labeledWidth > 0 ? null : Tooltip.create(entry.label()));
        };
        refresh.run();
        widgetsOf(screen).add(button);
        if (entry.needsConnection()) ScreenEvents.afterTick(screen).register(s -> refresh.run());
    }

    // Friend requests plus world invites, shown as badge on the friends button.
    private static int pendingSocialCount() {
        if (!FriendManager.isInitialized()) return 0;
        FriendManager manager = FriendManager.getInstance();
        return manager.getCachedPendingRequests().size()
                + manager.getCachedWorldInvites().size()
                + ChatServices.get().unreadTotal();
    }

    public static MCTunnelClient getInstance() {
        return instance;
    }

    public TunnelClient getTunnelClient() {
        return tunnelClient;
    }

    private static volatile long lastCraftshotReauthAt;

    /**
     * Called when CraftShot rejects our token, e.g. because another client of the same player
     * replaced it. Logging in again fetches the current one; at most once a minute.
     */
    public static void onCraftshotUnauthorized() {
        long now = System.currentTimeMillis();
        if (apiToken == null || craftshotToken == null || now - lastCraftshotReauthAt < 60_000L) return;
        lastCraftshotReauthAt = now;
        System.out.println("[CraftProxy] CraftShot token rejected, re-authenticating...");
        authenticate(Minecraft.getInstance());
    }

    private record ChallengeResponse(String server_id) {
    }

    /** Server id to log in with: a one-time challenge from the backend, or the old format if it has none yet. */
    private static String requestLoginChallenge(HttpUtils api) {
        try {
            HttpUtils.Response res = api.post("/auth/minecraft/challenge", Map.of());
            if (res.isSuccessful()) {
                ChallengeResponse challenge = res.as(ChallengeResponse.class);
                if (challenge != null && challenge.server_id() != null && !challenge.server_id().isBlank()) {
                    return challenge.server_id();
                }
            }
            System.err.println("[CraftProxy] No login challenge (" + res.status() + "), using the old login");
        } catch (Exception e) {
            System.err.println("[CraftProxy] No login challenge (" + e.getMessage() + "), using the old login");
        }
        return MojangSession.legacyServerId();
    }

    /** Seconds to wait before the next login attempt; the last one repeats. */
    private static final int[] LOGIN_RETRY_DELAYS = {5, 15, 30, 60};

    /** Counts login runs; a newer run (account switch, re-login) makes pending retries of older ones stop. */
    private static final AtomicInteger loginGeneration = new AtomicInteger();

    private static volatile boolean clientStopping = false;

    private static final ScheduledExecutorService LOGIN_RETRY =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "CraftProxy-LoginRetry");
                t.setDaemon(true);
                return t;
            });

    /**
     * Logs in at the CraftProxy backend. A failed login (Mojang join, backend or network) is tried
     * again with a growing pause until it works, so one hiccup does not leave the player logged out
     * (no friends, chat or cosmetics) for the whole session.
     */
    public static void authenticate(Minecraft mc) {
        int generation = loginGeneration.incrementAndGet();
        new Thread(() -> attemptLogin(mc, generation, 0), "CraftProxy-Login").start();
    }

    private static void attemptLogin(Minecraft mc, int generation, int attempt) {
        if (generation != loginGeneration.get() || clientStopping) return;
        try {
            String username = mc.getUser().getName();
            HttpUtils api = new HttpUtils(Endpoints.craftProxyBackend());
            String serverId = requestLoginChallenge(api);

            if (!MojangSession.join(serverId)) {
                System.err.println("[CraftProxy] Mojang join failed");
                onLoginFailed(mc, generation, attempt);
                return;
            }

            Map<String, String> body = new HashMap<>();
            body.put("username", username);
            body.put("server_id", serverId);

            HttpUtils.Response res = api.post("/auth/minecraft", body);

            if (res.isSuccessful()) {
                AuthResponseDto authData = res.as(AuthResponseDto.class);
                apiToken = authData.token;
                craftshotToken = authData.craftshot_token;
                craftshotUserId = authData.craftshot_user_id;

                FriendManager.init(
                        Endpoints.craftProxyBackend(), apiToken,
                        Endpoints.craftShot(), craftshotToken);
                WardrobeManager.init(Endpoints.craftProxyBackend(), apiToken);
                WardrobeManager.getInstance().fetchMyCosmetics();

                if (craftshotToken != null && craftshotUserId != null && craftshotUserId > 0) {
                    ChatServices.set(new CraftShotChatService(
                            Endpoints.craftShot(), craftshotToken, craftshotUserId, authData.craftshot_reverb));
                    ChatNotifications.register();
                } else {
                    ChatServices.reset();
                }

                System.out.println("[CraftProxy] Successfully authenticated as " + authData.user.name);

                FriendManager.getInstance().setIngameOnline();
                onLoginSucceeded(mc, attempt);
            } else {
                apiToken = null;
                System.err.println("[CraftProxy] Auth failed! Status: " + res.status());
                String error = res.body() == null ? "" : res.body();
                System.err.println("[CraftProxy] Backend Error: " + (error.length() > 300 ? error.substring(0, 300) + "..." : error));
                FriendManager.shutdown();
                WardrobeManager.shutdown();
                onLoginFailed(mc, generation, attempt);
            }
        } catch (Exception e) {
            apiToken = null;
            FriendManager.shutdown();
            WardrobeManager.shutdown();
            e.printStackTrace();
            onLoginFailed(mc, generation, attempt);
        }
    }

    private static void onLoginFailed(Minecraft mc, int generation, int attempt) {
        if (generation != loginGeneration.get() || clientStopping) return;
        int delay = LOGIN_RETRY_DELAYS[Math.min(attempt, LOGIN_RETRY_DELAYS.length - 1)];
        System.err.println("[CraftProxy] Login failed, trying again in " + delay + "s (attempt " + (attempt + 1) + ")");
        if (attempt == 0) {
            mc.execute(() -> {
                if (mc.player != null) {
                    ClientCompat.chat(tr("login_failed_retrying").withStyle(ChatFormatting.RED));
                }
            });
        }
        LOGIN_RETRY.schedule(() -> attemptLogin(mc, generation, attempt + 1), delay, TimeUnit.SECONDS);
    }

    private static void onLoginSucceeded(Minecraft mc, int attempt) {
        if (attempt == 0) return;
        mc.execute(() -> {
            if (mc.player != null) {
                ClientCompat.chat(tr("login_recovered").withStyle(ChatFormatting.GREEN));
            }
        });
    }

    public static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }
}
