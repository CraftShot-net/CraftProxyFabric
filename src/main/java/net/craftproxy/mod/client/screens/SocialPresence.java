package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.managers.FriendManager.FriendPresenceDto;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.social.FriendPresence;
import net.craftproxy.mod.client.social.WorldInvites;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiDialog;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.HashMap;
import java.util.Map;

import static net.craftproxy.mod.client.screens.SocialScreen.*;

/** Online status of the friends: who is online or away, on which server, and since when not. */
final class SocialPresence extends SocialPart {
    final Map<String, Boolean> onlineStatusByName = new HashMap<>();
    final Map<String, String> lastSeenByName = new HashMap<>();
    /** Since when an online friend gave no input (CraftProxy only); absent while active. */
    final Map<String, Instant> afkSinceByName = new HashMap<>();
    /** Server an online friend plays on, as far as they share it. */
    final Map<String, String> serverByName = new HashMap<>();
    private int seenVersion = -1;

    SocialPresence(SocialScreen screen) {
        super(screen);
    }

    /** Every frame: takes over live changes ({@link FriendPresence} knows the newest status of every friend). */
    void update() {
        if (seenVersion != FriendPresence.version()) refreshStatusesForCurrentFriends();
    }

    void refreshStatusesForCurrentFriends() {
        seenVersion = FriendPresence.version();
        onlineStatusByName.clear();
        lastSeenByName.clear();
        afkSinceByName.clear();
        serverByName.clear();
        for (UserDto friend : screen.friends) {
            FriendPresenceDto status = FriendPresence.current(friend.id());
            if (status == null) continue;
            String name = friend.name();
            boolean online = status.playing();
            onlineStatusByName.put(name, online);
            if (status.last_active_at() != null) lastSeenByName.put(name, status.last_active_at());
            if (!online) continue;
            Instant afkSince = status.idle_since() != null ? parseLastSeen(status.idle_since()) : null;
            if (afkSince != null) afkSinceByName.put(name, afkSince);
            String server = FriendPresence.displayServer(status.current_server());
            if (server != null) serverByName.put(name, server);
        }
    }

    boolean isOnline(String name) {
        return onlineStatusByName.getOrDefault(name, false);
    }

    boolean isAfk(String name) {
        return isOnline(name) && afkSinceByName.containsKey(name);
    }

    /** Color of the status dot: online, AFK or offline. */
    int statusColor(String name) {
        if (!isOnline(name)) return Theme.OFFLINE;
        return isAfk(name) ? Theme.WARNING : Theme.ONLINE;
    }

    /** "AFK", "AFK for 12 min", "AFK for 2 h". */
    String afkText(String name) {
        Instant since = afkSinceByName.get(name);
        long minutes = since == null ? 0 : Math.max(0, Duration.between(since, Instant.now()).toMinutes());
        if (minutes < 1) return trs("status.afk");
        if (minutes < 60) return trs("status.afk_minutes", minutes);
        return trs("status.afk_hours", minutes / 60);
    }

    /**
     * Status of an online friend: "Online", "AFK for 12 min", with the server when they share it
     * ("Online · on play.example.net"); {@code null} when offline.
     */
    String onlineText(String name) {
        if (!isOnline(name)) return null;
        String text = isAfk(name) ? afkText(name) : trs("status.online");
        String server = serverByName.get(name);
        return server != null ? text + " · " + trs("status.on_server", server) : text;
    }

    /** Localized "last online" text for an offline friend, or {@code null} when unknown. */
    String lastSeenText(String name) {
        String raw = lastSeenByName.get(name);
        if (raw == null || raw.isBlank()) return null;
        Instant seen = parseLastSeen(raw);
        if (seen == null) return raw; // Backend already sent a display string; show it verbatim.

        long minutes = Duration.between(seen, Instant.now()).toMinutes();
        if (minutes < 1) return trs("status.last_online.just_now");
        if (minutes < 60) return trs(minutes == 1 ? "status.last_online.minutes.one" : "status.last_online.minutes", minutes);
        long hours = minutes / 60;
        if (hours < 24) return trs(hours == 1 ? "status.last_online.hours.one" : "status.last_online.hours", hours);
        long days = hours / 24;
        if (days == 1) return trs("status.last_online.yesterday");
        if (days < 7) return trs("status.last_online.days", days);
        return trs("status.last_online.date",
                LocalDate.ofInstant(seen, ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)));
    }

    /** Parses the backend's {@code last_seen} value; tolerant of ISO-8601 and epoch (s/ms) formats. */
    static Instant parseLastSeen(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(s).toInstant(); // Instant.parse takes offsets only since Java 12
        } catch (DateTimeParseException ignored) {
        }
        try {
            long value = Long.parseLong(s);
            return value > 10_000_000_000L ? Instant.ofEpochMilli(value) : Instant.ofEpochSecond(value);
        } catch (NumberFormatException ignored) {
        }
        try {
            return LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    /** Server address the friend plays on, {@code null} when they are offline, in singleplayer or hide it. */
    String joinableServer(UserDto friend) {
        if (!isOnline(friend.name())) return null;
        String server = serverByName.get(friend.name());
        return server == null || server.isBlank() ? null : server;
    }

    String joinServerBlockReason(String server) {
        String current = FriendManager.currentServerAddress();
        if (current != null && server.equalsIgnoreCase(current)) return trs("join_server.already_there");
        return null;
    }

    void joinFriendServer(UserDto friend, String server) {
        if (joinServerBlockReason(server) != null) return;
        if (minecraft.level != null) {
            screen.openDialog(new UiDialog(tr("join_server.title"), tr("join_server.message", server, friend.name()),
                    tr("join.confirm"), false, () -> WorldInvites.joinServer(server, server)));
        } else {
            WorldInvites.joinServer(server, server);
        }
    }
}
