package net.craftproxy.mod.client.social;

import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.gui.FriendStatusToast;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.FriendManager.FriendPresenceDto;
import net.craftproxy.mod.client.ui.Icon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Friend status toasts: a friend came online, went offline or switched servers.
 *
 * <p>Online and offline mean Minecraft started and closed ({@code in_game}: a game client such as this
 * mod or the LabyMod addon reports it). Members who are only on the website toast nobody, and joining
 * or leaving a server is no online/offline. CraftShot pushes changes live ({@code presence.updated} over Reverb);
 * the first snapshot ({@code /api/v2/friends/presence}) only sets the starting point, so logging in
 * shows no toasts. While Reverb is down the snapshot is polled instead and compared the same way.
 * The newest status of everyone is kept ({@link #current}), so menus show it without asking.
 * The server is only known when the friend shares it with us (CraftShot already leaves it out).
 */
public final class FriendPresence {

    private static final long FALLBACK_POLL_MS = 30_000L;
    /** While pushes arrive, only as a safety net. */
    private static final long LIVE_POLL_MS = 900_000L;

    /** The newest status by user id, and when a push last changed it. */
    private static final Map<Integer, FriendPresenceDto> LATEST = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> PUSHED_AT = new ConcurrentHashMap<>();
    private static final AtomicInteger VERSION = new AtomicInteger();

    /** {@code lastServer}: the last server seen while online, so leaving to the menu and coming back is no switch. */
    private record State(boolean online, String lastServer) {}

    private static final Map<Integer, State> STATES = new HashMap<>();
    private static boolean seeded;
    private static long lastPollAt;
    private static volatile boolean failed;

    private FriendPresence() {
    }

    /** Forgets every status, e.g. on an account switch; the next snapshot starts over without toasts. */
    public static synchronized void reset() {
        STATES.clear();
        LATEST.clear();
        PUSHED_AT.clear();
        VERSION.incrementAndGet();
        seeded = false;
        lastPollAt = 0L;
    }

    /** The newest known status of this player, or {@code null}. */
    public static FriendPresenceDto current(int userId) {
        return LATEST.get(userId);
    }

    /** Goes up with every change, so a menu knows when to read {@link #current} again. */
    public static int version() {
        return VERSION.get();
    }

    /** Loads the snapshot with the next poll: pushes were missed or the friends changed. */
    public static synchronized void refreshSoon() {
        lastPollAt = 0L;
    }

    /** Live change from CraftShot (Reverb thread). */
    public static void onPush(FriendPresenceDto presence) {
        if (!FriendManager.isInitialized()) return;
        PUSHED_AT.put(presence.user_id(), System.currentTimeMillis());
        apply(FriendManager.getInstance(), presence, true);
    }

    /**
     * Regularly on the friends poll thread: the first snapshot, the fallback while pushes are down, and a
     * fresh one now and then.
     */
    public static void poll(FriendManager manager) {
        long now = System.currentTimeMillis();
        synchronized (FriendPresence.class) {
            boolean live = !failed && manager.isLive();
            if (now - lastPollAt < (live ? LIVE_POLL_MS : FALLBACK_POLL_MS)) return;
            lastPollAt = now;
        }
        List<FriendPresenceDto> snapshot = manager.fetchFriendPresences();
        failed = snapshot == null;
        if (failed) return;
        boolean toast;
        synchronized (FriendPresence.class) {
            toast = seeded;
            seeded = true;
        }
        for (FriendPresenceDto presence : snapshot) {
            // A push that came in meanwhile is newer than this answer
            if (PUSHED_AT.getOrDefault(presence.user_id(), 0L) >= now) continue;
            apply(manager, presence, toast);
        }
    }

    private static void apply(FriendManager manager, FriendPresenceDto presence, boolean toast) {
        // Pushes also come for chat partners who are no friends, and never toast the player themselves
        if (presence.user_id() == ChatServices.get().myUserId()) return;
        if (!presence.equals(LATEST.put(presence.user_id(), presence))) VERSION.incrementAndGet();
        FriendManager.UserDto friend = manager.friendById(presence.user_id());
        if (friend == null || friend.isDeveloper()) return;

        boolean online = presence.inGame();
        String server = online ? displayServer(presence.current_server()) : null;

        State previous;
        synchronized (FriendPresence.class) {
            previous = STATES.get(friend.id());
            String lastServer = !online ? null : server != null ? server : previous != null ? previous.lastServer() : null;
            STATES.put(friend.id(), new State(online, lastServer));
        }
        // A friend seen for the first time (just added, or before the snapshot) only sets the starting point
        if (!toast || previous == null) return;

        if (online && !previous.online()) {
            if (!ClientSettings.get(ClientSettings.Toggle.FRIEND_STATUS_TOASTS)) return;
            boolean withServer = server != null && ClientSettings.get(ClientSettings.Toggle.FRIEND_SERVER_TOASTS);
            show(friend, Icon.USER, withServer
                    ? I18n.get("craftproxy.friend_status.toast.online_on", server)
                    : I18n.get("craftproxy.friend_status.toast.online"));
        } else if (!online && previous.online()) {
            if (!ClientSettings.get(ClientSettings.Toggle.FRIEND_STATUS_TOASTS)) return;
            show(friend, Icon.USER_REMOVE, I18n.get("craftproxy.friend_status.toast.offline"));
        } else if (online && server != null && !server.equals(previous.lastServer())) {
            if (!ClientSettings.get(ClientSettings.Toggle.FRIEND_SERVER_TOASTS)) return;
            show(friend, Icon.SERVER, I18n.get("craftproxy.friend_status.toast.server", server));
        }
    }

    private static void show(FriendManager.UserDto friend, Icon icon, String body) {
        Minecraft.getInstance().execute(() -> FriendStatusToast.show(friend.id(), friend.name(), icon, body));
    }

    /** Like the sidebar: lowercase, without the default port ("play.x.net:25565" -> "play.x.net"). */
    public static String displayServer(String server) {
        if (server == null || server.isBlank()) return null;
        String shown = server.trim().toLowerCase(Locale.ROOT);
        return shown.endsWith(":25565") ? shown.substring(0, shown.length() - 6) : shown;
    }
}
