package net.craftproxy.mod.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Player preferences of the CraftProxy client, stored in {@code config/craftproxy.json}.
 * Most settings are boolean toggles; a few remember a choice among enum values (stored as the
 * lowercase constant name). Unknown or missing keys and values fall back to their defaults,
 * so new settings can be added without migrating old files.
 */
public final class ClientSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("craftproxy.json");

    /** A boolean setting; {@code key} is the JSON key and the suffix of its translation keys. */
    public enum Toggle {
        // Privacy
        APPEAR_OFFLINE("appear_offline", false),
        SHOW_MY_BADGE("show_my_badge", true),
        DISCORD_PRESENCE("discord_presence", true),
        DISCORD_SHOW_SERVER("discord_show_server", true),
        WORLD_GROUPS("world_groups", true),
        // Watch time and views in in-game CraftShot for the feed ranking (CraftShotTelemetry)
        CRAFTSHOT_TELEMETRY("craftshot_telemetry", true),
        // Notifications
        MESSAGE_TOASTS("message_toasts", true),
        // Members of the current call (heads, who speaks) at the top left while playing
        CALL_OVERLAY("call_overlay", true),
        WORLD_INVITE_TOASTS("world_invite_toasts", true),
        // A friend came online or went offline (on CraftShot at all), and switched servers (FriendPresence)
        FRIEND_STATUS_TOASTS("friend_status_toasts", true),
        FRIEND_SERVER_TOASTS("friend_server_toasts", true),
        // In-game CraftShot: comments, mentions and new followers (never likes)
        CRAFTSHOT_TOASTS("craftshot_toasts", true),
        DESKTOP_NOTIFICATIONS("desktop_notifications", true),
        TASKBAR_BADGE("taskbar_badge", true),
        // Cosmetics
        SHOW_OWN_CAPE("show_own_cape", true),
        // Off like in vanilla, where you never see your own name tag
        SHOW_OWN_NAMETAG("show_own_nametag", false),
        SHOW_OTHER_CAPES("show_other_capes", true),
        SHOW_OTHER_BADGES("show_other_badges", true),
        // Screenshots (on: only adds a link to the chat message, nothing is sent before a click)
        SCREENSHOT_UPLOAD("screenshot_upload", true),
        // Adds an [Open] link to the same message that shows the screenshot in the manager
        SCREENSHOT_MANAGER_LINK("screenshot_manager_link", true),
        // Interface
        MENU_BUTTONS("menu_buttons", true),
        COMPACT_MENU_BUTTONS("compact_menu_buttons", false),
        // Updates: new versions come from Modrinth and are installed when the game closes (AutoUpdater)
        AUTO_UPDATE("auto_update", true);

        public final String key;
        public final boolean defaultValue;

        Toggle(String key, boolean defaultValue) {
            this.key = key;
            this.defaultValue = defaultValue;
        }
    }

    private static final Map<Toggle, Boolean> VALUES = new LinkedHashMap<>();
    /** Choice settings by JSON key, as the lowercase enum constant name. */
    private static final Map<String, String> CHOICES = new LinkedHashMap<>();
    private static final List<Consumer<Toggle>> LISTENERS = new ArrayList<>();
    private static boolean loaded;

    private ClientSettings() {
    }

    public static synchronized boolean get(Toggle toggle) {
        ensureLoaded();
        return VALUES.getOrDefault(toggle, toggle.defaultValue);
    }

    /** Changes a setting, saves the file and notifies listeners (on the calling thread). */
    public static void set(Toggle toggle, boolean value) {
        List<Consumer<Toggle>> listeners;
        synchronized (ClientSettings.class) {
            ensureLoaded();
            if (VALUES.getOrDefault(toggle, toggle.defaultValue) == value) return;
            VALUES.put(toggle, value);
            save();
            listeners = new ArrayList<>(LISTENERS);
        }
        for (Consumer<Toggle> listener : listeners) {
            try {
                listener.accept(toggle);
            } catch (Exception e) {
                System.err.println("[CraftProxy] Settings listener failed for " + toggle.key + ": " + e);
            }
        }
    }

    /** A remembered choice under {@code key}; {@code fallback} when missing or no longer a known value. */
    public static synchronized <E extends Enum<E>> E getChoice(String key, E fallback) {
        ensureLoaded();
        String stored = CHOICES.get(key);
        if (stored == null) return fallback;
        for (E value : fallback.getDeclaringClass().getEnumConstants()) {
            if (value.name().toLowerCase(Locale.ROOT).equals(stored)) return value;
        }
        return fallback;
    }

    /** Remembers a choice under {@code key} and saves the file. */
    public static synchronized void setChoice(String key, Enum<?> value) {
        ensureLoaded();
        String stored = value.name().toLowerCase(Locale.ROOT);
        if (stored.equals(CHOICES.get(key))) return;
        CHOICES.put(key, stored);
        save();
    }

    /** A remembered free-text value under {@code key} (a device name, ...), {@code null} when unset. */
    public static synchronized String getText(String key) {
        ensureLoaded();
        return CHOICES.get(key);
    }

    /** Remembers a free-text value under {@code key}; {@code null} forgets it. Saves the file. */
    public static synchronized void setText(String key, String value) {
        ensureLoaded();
        if (java.util.Objects.equals(value, CHOICES.get(key))) return;
        if (value == null) CHOICES.remove(key);
        else CHOICES.put(key, value);
        save();
    }

    public static synchronized void addListener(Consumer<Toggle> listener) {
        LISTENERS.add(listener);
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        for (Toggle toggle : Toggle.values()) VALUES.put(toggle, toggle.defaultValue);
        if (!Files.exists(FILE)) return;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Toggle toggle : Toggle.values()) {
                if (json.has(toggle.key) && json.get(toggle.key).isJsonPrimitive()) {
                    VALUES.put(toggle, json.get(toggle.key).getAsBoolean());
                }
            }
            Set<String> toggleKeys = new HashSet<>();
            for (Toggle toggle : Toggle.values()) toggleKeys.add(toggle.key);
            for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                JsonElement value = entry.getValue();
                if (!toggleKeys.contains(entry.getKey()) && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    CHOICES.put(entry.getKey(), value.getAsString());
                }
            }
        } catch (Exception e) {
            System.err.println("[CraftProxy] Could not read " + FILE + ", using defaults: " + e.getMessage());
        }
    }

    private static void save() {
        JsonObject json = new JsonObject();
        for (Map.Entry<Toggle, Boolean> entry : VALUES.entrySet()) {
            json.addProperty(entry.getKey().key, entry.getValue());
        }
        for (Map.Entry<String, String> entry : CHOICES.entrySet()) {
            json.addProperty(entry.getKey(), entry.getValue());
        }
        try {
            Files.createDirectories(FILE.getParent());
            Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(json), StandardCharsets.UTF_8);
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            System.err.println("[CraftProxy] Could not save " + FILE + ": " + e.getMessage());
        }
    }
}
