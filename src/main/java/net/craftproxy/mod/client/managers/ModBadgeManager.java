package net.craftproxy.mod.client.managers;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.craftproxy.mod.platform.Platform;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * CraftProxy badge: a small icon next to the names of players who also run CraftProxy, in the tab
 * list and above their heads.
 * <p>
 * Works like the cape lookup: render code asks {@link #hasBadge(UUID)} every frame, unknown players
 * are queued and looked up together every 2 seconds (100 players on join are one request, later only
 * the newcomers). Unlike capes the answer changes (players go offline or hide the badge), so every
 * answer expires and is refreshed in the background while the old one keeps showing.
 * <p>
 * CraftShot lists everyone in game with a client that can receive DMs (CraftProxy in any version, the
 * CraftShot mod, the LabyMod addon), unless they switched the badge off here (sent with every heartbeat).
 */
public final class ModBadgeManager {

    /** Private-use characters drawn by {@code assets/craftproxy/font/badge.json}: the two logos. */
    private static final String CRAFTPROXY_GLYPH = "\uE000";
    private static final String CRAFTSHOT_GLYPH = "\uE001";

    /** Mod id of the CraftShot mod, which can run next to CraftProxy. */
    private static final String CRAFTSHOT_MOD_ID = "craftshot";

    private static final long FOUND_TTL_MS = 60_000;
    private static final long NOT_FOUND_TTL_MS = 120_000;
    private static final int MAX_BATCH = 200;

    /** A CraftProxy player on the current server, as CraftShot reports them. */
    public record BadgeUser(UUID uuid, int id, String name, String friend, boolean can_dm, List<String> clients) {
        /** The logos to draw: CraftProxy, CraftShot (mod or LabyMod addon), or both. */
        String glyphs() {
            // Missing on CraftShot versions from before the CraftShot icon: then everyone listed ran CraftProxy
            if (clients == null || clients.isEmpty()) return CRAFTPROXY_GLYPH;
            String glyphs = (clients.contains("craftproxy") ? CRAFTPROXY_GLYPH : "")
                    + (clients.contains("craftshot") ? CRAFTSHOT_GLYPH : "");
            return glyphs.isEmpty() ? CRAFTPROXY_GLYPH : glyphs;
        }

        public boolean isFriend() {
            return "friends".equals(friend);
        }

        public boolean isRequested() {
            return "outgoing".equals(friend);
        }

        public boolean hasRequestedMe() {
            return "incoming".equals(friend);
        }
    }

    private record Response(List<BadgeUser> players) {
    }

    /** {@code user} is null when the player has no visible badge. */
    private record Cached(BadgeUser user, long expiresAt) {
    }

    private static final Map<UUID, Cached> CACHE = new ConcurrentHashMap<>();
    private static final Set<UUID> PENDING = ConcurrentHashMap.newKeySet();

    static {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "craftproxy-badge-batch");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(ModBadgeManager::flush, 2, 2, TimeUnit.SECONDS);
    }

    private ModBadgeManager() {
    }

    // =====================================================================================
    // Render side (must never block)
    // =====================================================================================

    /** Whether to draw the badge next to {@code uuid}; queues a lookup for players not known yet. */
    public static boolean hasBadge(UUID uuid) {
        return glyphs(uuid) != null;
    }

    /** The logos to draw next to {@code uuid}, or {@code null} for none; queues unknown players. */
    public static String glyphs(UUID uuid) {
        if (uuid == null || MCTunnelClient.craftshotToken == null) return null;

        Minecraft mc = Minecraft.getInstance();
        if (mc.getUser() != null && uuid.equals(mc.getUser().getProfileId())) {
            // What the others see: the CraftShot logo too when the CraftShot mod runs alongside
            if (!showsOwnBadge()) return null;
            return Platform.isModLoaded(CRAFTSHOT_MOD_ID) ? CRAFTPROXY_GLYPH + CRAFTSHOT_GLYPH : CRAFTPROXY_GLYPH;
        }
        // NPCs and fake tab entries use other UUID versions; real Minecraft accounts are version 4.
        if (uuid.version() != 4 || !ClientSettings.get(Toggle.SHOW_OTHER_BADGES)) return null;

        Cached cached = CACHE.get(uuid);
        if (cached == null || cached.expiresAt() < System.currentTimeMillis()) {
            PENDING.add(uuid);
        }
        return cached != null && cached.user() != null ? cached.user().glyphs() : null;
    }

    /** Image of one of the {@link #glyphs}, for Minecraft versions whose fonts cannot hold them. */
    public static String texture(char glyph) {
        return glyph == CRAFTSHOT_GLYPH.charAt(0) ? "textures/font/badge_craftshot.png" : "textures/font/badge.png";
    }

    /** Whether this player's own badge is visible to others right now. */
    public static boolean showsOwnBadge() {
        return ClientSettings.get(Toggle.SHOW_MY_BADGE) && !ClientSettings.get(Toggle.APPEAR_OFFLINE);
    }

    /** {@code name} with the badge in front, or {@code name} itself without one. */
    public static Component decorate(UUID uuid, Component name) {
        String glyphs = name == null ? null : glyphs(uuid);
        if (glyphs == null) return name;
        MutableComponent badge = Component.literal(glyphs)
                .withStyle(style -> ClientCompat.withFont(style, CraftProxy.id("badge")).withColor(ChatFormatting.WHITE));
        // No space: the glyph's advance already leaves one pixel, like the gap between two letters.
        return Component.empty().append(badge).append(name);
    }

    // =====================================================================================
    // Social screen
    // =====================================================================================

    /** CraftProxy players currently in this server's tab list, by name. */
    public static List<BadgeUser> playersHere() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (connection == null || !ClientSettings.get(Toggle.SHOW_OTHER_BADGES)) return List.of();

        List<BadgeUser> result = new ArrayList<>();
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID uuid = ClientCompat.profileId(info.getProfile());
            if (!hasBadge(uuid) || uuid.equals(mc.getUser().getProfileId())) continue;
            Cached cached = CACHE.get(uuid);
            if (cached != null && cached.user() != null) result.add(cached.user());
        }
        result.sort(Comparator.comparing(user -> user.name().toLowerCase(Locale.ROOT)));
        return result;
    }

    /** Remembers a friend request sent from the social screen until the next lookup confirms it. */
    public static void markRequested(UUID uuid) {
        CACHE.computeIfPresent(uuid, (key, cached) -> cached.user() == null ? cached : new Cached(
                new BadgeUser(cached.user().uuid(), cached.user().id(), cached.user().name(),
                        cached.user().hasRequestedMe() ? "friends" : "outgoing", cached.user().can_dm(),
                        cached.user().clients()),
                cached.expiresAt()));
    }

    // =====================================================================================
    // Lookup
    // =====================================================================================

    /** Forgets everything, e.g. when joining a server; its players are looked up fresh. */
    public static void clear() {
        CACHE.clear();
        PENDING.clear();
    }

    private static void flush() {
        String token = MCTunnelClient.craftshotToken;
        if (token == null || PENDING.isEmpty()) return;

        List<UUID> batch = new ArrayList<>(PENDING);
        batch.forEach(PENDING::remove);

        HttpUtils api = new HttpUtils(Endpoints.craftShot()).authToken(token);
        for (int i = 0; i < batch.size(); i += MAX_BATCH) {
            List<UUID> chunk = batch.subList(i, Math.min(batch.size(), i + MAX_BATCH));
            try {
                String uuids = chunk.stream().map(UUID::toString).collect(Collectors.joining(","));
                HttpUtils.Response res = api.get("/api/v2/mod-users?uuids=" + uuids);
                if (!res.isSuccessful()) {
                    // Rate limited or down: try again later without hammering the API.
                    long retry = System.currentTimeMillis() + 30_000;
                    for (UUID uuid : chunk) CACHE.merge(uuid, new Cached(null, retry), (old, fresh) -> new Cached(old.user(), retry));
                    continue;
                }

                long now = System.currentTimeMillis();
                Response data = res.as(Response.class);
                Set<UUID> found = ConcurrentHashMap.newKeySet();
                if (data != null && data.players() != null) {
                    for (BadgeUser user : data.players()) {
                        if (user == null || user.uuid() == null) continue;
                        CACHE.put(user.uuid(), new Cached(user, now + FOUND_TTL_MS));
                        found.add(user.uuid());
                    }
                }
                for (UUID uuid : chunk) {
                    if (!found.contains(uuid)) CACHE.put(uuid, new Cached(null, now + NOT_FOUND_TTL_MS));
                }
            } catch (Exception e) {
                System.err.println("[CraftProxy] Badge lookup failed: " + e.getMessage());
                PENDING.addAll(chunk);
            }
        }
    }
}
