package net.craftproxy.mod.client.craftshot;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.gui.CraftShotToast;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.Set;

/**
 * The CraftShot bell in game: the unread count and the newest notification id arrive with the presence
 * heartbeat ({@code /api/v2/mod-status/heartbeat}), so nothing polls for them. When a new one arrived,
 * the first page is fetched once and comments, mentions and follows become toasts (likes stay quiet).
 */
public final class CraftShotNotifications {
    private static final Set<String> TOAST_TYPES = Set.of("comment", "mention", "follow");

    private static volatile int unread;
    /** Newest notification id the player was told about; -1 until the first heartbeat answered. */
    private static volatile long seenId = -1;

    private CraftShotNotifications() {
    }

    public static int unread() {
        return unread;
    }

    /** The inbox was opened and marked read. */
    public static void markAllRead() {
        unread = 0;
    }

    public static void setUnread(int count) {
        unread = Math.max(0, count);
    }

    /** Forgets the account's state, e.g. after an account switch. */
    public static void reset() {
        unread = 0;
        seenId = -1;
    }

    /** Reads the {@code notifications} block of a heartbeat answer (missing on older CraftShot versions). */
    public static void onHeartbeat(String body) {
        if (body == null || body.isBlank()) return;
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return;
            JsonObject block = root.getAsJsonObject().getAsJsonObject("notifications");
            if (block == null) return;
            int count = block.has("unread") ? block.get("unread").getAsInt() : 0;
            long latest = block.has("latest_id") ? block.get("latest_id").getAsLong() : 0;
            update(count, latest);
        } catch (RuntimeException ignored) {
            // A broken answer only costs the badge one heartbeat.
        }
    }

    private static void update(int count, long latest) {
        unread = Math.max(0, count);
        long before = seenId;
        if (before < 0 || latest <= before) {
            // First heartbeat after login: whatever is unread already was not "just now".
            if (before < 0 || latest > before) seenId = latest;
            return;
        }
        seenId = latest;
        if (!ClientSettings.get(ClientSettings.Toggle.CRAFTSHOT_TOASTS)) return;
        CraftShotApi.notifications(1).thenAccept(page -> {
            List<CraftShotApi.Notification> fresh = page.notifications() == null ? List.of() : page.notifications().stream()
                    .filter(n -> n.id() > before && !n.read() && TOAST_TYPES.contains(n.type()))
                    .limit(3)
                    .toList();
            Minecraft.getInstance().execute(() -> fresh.forEach(CraftShotNotifications::toast));
        });
    }

    private static void toast(CraftShotApi.Notification notification) {
        if (notification.actors() == null || notification.actors().isEmpty()) return;
        CraftShotApi.User actor = notification.actors().get(0);
        String text = I18n.get("screen.craftproxy.craftshot.notification." + notification.type());
        CraftShotToast.show(actor.username(), text, notification.post_guid(), "follow".equals(notification.type()) ? actor.username() : null);
    }
}
