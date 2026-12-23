package net.craftproxy.mod.client.managers;

import net.craftproxy.mod.client.utils.InputActivity;
import net.craftproxy.mod.client.utils.DesktopNotifications;
import net.minecraft.client.resources.language.I18n;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.gui.WorldInviteToast;
import net.craftproxy.mod.client.social.FriendPresence;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class FriendManager {

    private static FriendManager instance;
    /** CraftProxy backend: Minecraft-specific endpoints (world invites). */
    private final HttpUtils proxyApi;
    /** CraftShot social core: friends and presence. */
    private final HttpUtils socialApi;

    // --- DTOs ---
    /** {@code developer}: no friend, only listed for the chat with CraftProxy's developer (the welcome message). */
    public record UserDto(int id, String name, String minecraft_uuid, Boolean developer) {
        public UserDto(int id, String name, String minecraft_uuid) {
            this(id, name, minecraft_uuid, null);
        }

        public boolean isDeveloper() {
            return Boolean.TRUE.equals(developer);
        }
    }
    public record WorldInviteDto(String hostName, String worldName, String tunnel_ip) {}
    // --- API Responses ---
    /** {@code live}: the backend pushes changes, so polling is only a safety net (missing on older backends). */
    public record FriendsListResponse(List<UserDto> friends, Boolean live) {}
    public record PendingListResponse(List<UserDto> pending_requests) {}
    public record WorldInvitesListResponse(List<WorldInviteDto> invites, Boolean live) {}
    /**
     * Status of a friend as CraftShot shows it, from {@code /api/v2/friends/presence} or the live
     * {@code presence.updated} event. {@code is_online} includes the website; {@code in_game}: Minecraft
     * is running (this mod or the LabyMod addon). {@code responding}: it reported in lately, false after a
     * crash. {@code idle_since}: AFK since then. {@code craftshot_only}: plays without this mod. Everything after {@code current_server} may be missing on
     * older backends.
     */
    public record FriendPresenceDto(int user_id, boolean is_online, String current_server, Boolean in_game,
                                    Boolean responding, String idle_since, String last_active_at,
                                    Boolean craftshot_only) {
        /** Whether Minecraft runs; older backends only know online at all. */
        public boolean inGame() {
            return in_game != null ? in_game : is_online;
        }

        /** For menus: like {@link #inGame()}, but no longer for a game that stopped reporting. */
        public boolean playing() {
            return inGame() && !Boolean.FALSE.equals(responding);
        }

        /** Plays with the LabyMod addon only, where world invites never show up. */
        public boolean withoutCraftProxy() {
            return Boolean.TRUE.equals(craftshot_only);
        }
    }
    public record FriendPresencesResponse(List<FriendPresenceDto> presences) {}

    // --- Caches ---
    private final CopyOnWriteArrayList<UserDto> cachedFriends = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<UserDto> cachedPending = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<WorldInviteDto> cachedWorldInvites = new CopyOnWriteArrayList<>();
    private final Set<String> notifiedWorldInviteKeys = ConcurrentHashMap.newKeySet();
    // Invites the player already joined; the backend keeps them until the host clears them.
    private final Set<String> dismissedWorldInviteKeys = ConcurrentHashMap.newKeySet();

    // --- Listeners ---
    private final CopyOnWriteArrayList<Consumer<List<UserDto>>> pendingListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<List<UserDto>>> friendsListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<List<WorldInviteDto>>> worldInvitesListeners = new CopyOnWriteArrayList<>();

    private volatile ScheduledExecutorService pollingExecutor;
    private static final long BACKGROUND_POLL_SECONDS = 20;
    private static final long FOREGROUND_POLL_SECONDS = 4;
    /** While changes are pushed, polling only catches what a push missed. */
    private static final long LIVE_FRIENDS_POLL_SECONDS = 900;
    private static final long LIVE_INVITES_POLL_SECONDS = 900;
    private volatile boolean screenOpen = false;

    /** When to load a list again. Poll thread only, except {@link #force}. */
    private static final class PollState {
        /** The backend pushes changes of this list. */
        volatile boolean live;
        boolean failed;
        long polledAt;
        final AtomicBoolean forced = new AtomicBoolean();

        void force() {
            forced.set(true);
        }

        boolean due(boolean pushConnected, long intervalSeconds, long liveIntervalSeconds) {
            if (forced.getAndSet(false)) return true;
            long seconds = pushConnected && live && !failed ? liveIntervalSeconds : intervalSeconds;
            // Half a second of slack: the schedule itself is not exact
            return System.currentTimeMillis() - polledAt >= seconds * 1000 - 500;
        }

        void polled(boolean success) {
            failed = !success;
            polledAt = System.currentTimeMillis();
        }
    }

    private final PollState friendsPoll = new PollState();
    private final PollState invitesPoll = new PollState();
    private final AtomicBoolean pollQueued = new AtomicBoolean();

    public FriendManager(String proxyBaseUrl, String proxyToken, String socialBaseUrl, String socialToken) {
        this.proxyApi = new HttpUtils(proxyBaseUrl).authToken(proxyToken);
        this.socialApi = new HttpUtils(socialBaseUrl).authToken(socialToken)
                .onUnauthorized(MCTunnelClient::onCraftshotUnauthorized);
    }

    public static void init(String proxyBaseUrl, String proxyToken, String socialBaseUrl, String socialToken) {
        if (instance != null) {
            instance.stopPolling();
        }
        // Statuses belong to the account they were loaded for
        FriendPresence.reset();
        instance = new FriendManager(proxyBaseUrl, proxyToken, socialBaseUrl, socialToken);
        instance.startPolling();
    }

    public static boolean isInitialized() {
        return instance != null;
    }

    public static FriendManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("FriendManager not initialized. Call FriendManager.init(...) first.");
        }
        return instance;
    }

    public static void shutdown() {
        if (instance != null) {
            instance.stopPolling();
            instance = null;
        }
    }

    public static void shutdownAndSetOffline() {
        if (instance != null) {
            try {
                instance.setIngameOffline().get(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.err.println("[CraftProxy] Interrupted while setting ingame offline state.");
            } catch (ExecutionException | TimeoutException e) {
                System.err.println("[CraftProxy] Failed to set ingame offline state: " + e.getMessage());
            } finally {
                instance.stopPolling();
                instance = null;
            }
        }
    }

    public void setScreenOpen(boolean open) {
        this.screenOpen = open;
        // Pushes kept everything current; without them this loads it now
        if (open) pollSoon(0);
    }

    /** Whether the social screen is currently open (used to suppress message toasts). */
    public boolean isScreenOpen() {
        return screenOpen;
    }

    /** Display name for a friend id, or {@code "?"} when the list has not loaded yet. */
    public String nameForId(int id) {
        for (UserDto friend : cachedFriends) {
            if (friend.id() == id) {
                return friend.name();
            }
        }
        return "?";
    }

    private void startPolling() {
        pollingExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "FriendManager-Poll");
            t.setDaemon(true);
            return t;
        });
        // Ticks at the shortest interval; pollOnce decides what is due
        pollingExecutor.scheduleWithFixedDelay(this::pollOnce, 0, FOREGROUND_POLL_SECONDS, TimeUnit.SECONDS);
    }

    /** One extra poll after {@code delayMs}; several at once become one. */
    private void pollSoon(long delayMs) {
        ScheduledExecutorService executor = pollingExecutor;
        if (executor == null || !pollQueued.compareAndSet(false, true)) return;
        try {
            executor.schedule(() -> {
                pollQueued.set(false);
                pollOnce();
            }, delayMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            pollQueued.set(false); // Shut down meanwhile
        }
    }

    // --- Live changes from CraftShot (Reverb thread) ---

    /** Friends or requests changed; a short wait turns several changes into one request. */
    public void onFriendsChanged() {
        friendsPoll.force();
        FriendPresence.refreshSoon();
        pollSoon(250);
    }

    public void onWorldInvitesChanged() {
        invitesPoll.force();
        pollSoon(250);
    }

    /** Whether CraftShot pushes every change right now, so nothing has to be polled. */
    public boolean isLive() {
        return friendsPoll.live && ChatServices.get().isPushConnected();
    }

    /** Pushes arrive (again): load everything once, changes may have been missed. */
    public void onPushConnected() {
        friendsPoll.force();
        invitesPoll.force();
        FriendPresence.refreshSoon();
        pollSoon(0);
    }

    private void stopPolling() {
        if (pollingExecutor != null) {
            pollingExecutor.shutdownNow();
            pollingExecutor = null;
        }
    }

    // --- Cache Getters ---
    public List<UserDto> getCachedFriends() {
        return Collections.unmodifiableList(cachedFriends);
    }

    public List<UserDto> getCachedPendingRequests() {
        return Collections.unmodifiableList(cachedPending);
    }

    public List<WorldInviteDto> getCachedWorldInvites() {
        return Collections.unmodifiableList(cachedWorldInvites);
    }

    // --- Listener Management ---
    public void addFriendsListener(Consumer<List<UserDto>> listener) {
        friendsListeners.add(listener);
    }

    public void removeFriendsListener(Consumer<List<UserDto>> listener) {
        friendsListeners.remove(listener);
    }

    public void addPendingRequestsListener(Consumer<List<UserDto>> listener) {
        pendingListeners.add(listener);
    }

    public void removePendingRequestsListener(Consumer<List<UserDto>> listener) {
        pendingListeners.remove(listener);
    }

    public void addWorldInvitesListener(Consumer<List<WorldInviteDto>> listener) {
        worldInvitesListeners.add(listener);
    }

    public void removeWorldInvitesListener(Consumer<List<WorldInviteDto>> listener) {
        worldInvitesListeners.remove(listener);
    }

    private <T> void notifyListeners(List<Consumer<List<T>>> listeners, List<T> data) {
        List<T> snapshot = List.copyOf(data);
        preloadSkins(snapshot);
        for (Consumer<List<T>> listener : listeners) {
            listener.accept(snapshot);
        }
    }

    // Heads are visible in the social menu and toasts; load them before anything is opened.
    private static void preloadSkins(List<?> entries) {
        for (Object entry : entries) {
            if (entry instanceof UserDto user) {
                SkinManager.preload(user.name(), user.minecraft_uuid());
            } else if (entry instanceof WorldInviteDto invite) {
                SkinManager.preload(invite.hostName(), null);
            }
        }
    }

    public void forceRefresh() {
        friendsPoll.force();
        invitesPoll.force();
        pollSoon(0);
    }

    private void pollOnce() {
        boolean pushConnected = ChatServices.get().isPushConnected();
        long interval = screenOpen ? FOREGROUND_POLL_SECONDS : BACKGROUND_POLL_SECONDS;
        try {
            if (friendsPoll.due(pushConnected, interval, LIVE_FRIENDS_POLL_SECONDS)) {
                boolean friendsLoaded = pollFriends();
                friendsPoll.polled(pollPendingRequests() && friendsLoaded);
            }
            // Toasts compare with the first snapshot, so the friends have to be there already
            if (!cachedFriends.isEmpty()) FriendPresence.poll(this);
            if (invitesPoll.due(pushConnected, interval, LIVE_INVITES_POLL_SECONDS)) {
                invitesPoll.polled(pollWorldInvites());
            }
        } catch (RuntimeException e) {
            logPollError(e); // An exception would end the schedule
        }
    }

    private boolean pollFriends() {
        try {
            HttpUtils.Response friendsRes = socialApi.get("/api/v2/friends");
            if (friendsRes.isSuccessful()) {
                FriendsListResponse body = friendsRes.as(FriendsListResponse.class);
                friendsPoll.live = Boolean.TRUE.equals(body.live());
                replaceAll(cachedFriends, body.friends());
                notifyListeners(friendsListeners, cachedFriends);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static <T> void replaceAll(CopyOnWriteArrayList<T> target, List<T> fresh) {
        target.clear();
        target.addAll(fresh);
    }

    private boolean pollPendingRequests() {
        try {
            HttpUtils.Response pendingRes = socialApi.get("/api/v2/friends/pending");
            if (pendingRes.isSuccessful()) {
                replaceAll(cachedPending, pendingRes.as(PendingListResponse.class).pending_requests());
                notifyListeners(pendingListeners, cachedPending);
                return true;
            }
        } catch (Exception e) {
            logPollError(e);
        }
        return false;
    }

    private boolean pollWorldInvites() {
        try {
            HttpUtils.Response invitesRes = proxyApi.get("/api/world-invites");
            if (invitesRes.isSuccessful()) {
                WorldInvitesListResponse body = invitesRes.as(WorldInvitesListResponse.class);
                invitesPoll.live = Boolean.TRUE.equals(body.live());
                List<WorldInviteDto> fresh = visibleWorldInvites(body.invites());
                replaceAll(cachedWorldInvites, fresh);
                notifyListeners(worldInvitesListeners, cachedWorldInvites);
                notifyNewWorldInvites(fresh);
                return true;
            }
        } catch (Exception e) {
            logPollError(e);
        }
        return false;
    }

    // Polls are cancelled (interrupted) on logout and account switches; that is not an error.
    private static void logPollError(Exception e) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof InterruptedException) return;
            cause = cause.getCause();
        }
        if (Thread.currentThread().isInterrupted()) return;
        e.printStackTrace();
    }

    /** Drops invites the player already joined and forgets dismissals the backend no longer reports. */
    private List<WorldInviteDto> visibleWorldInvites(List<WorldInviteDto> fresh) {
        Set<String> freshKeys = new HashSet<>();
        List<WorldInviteDto> visible = new ArrayList<>();
        for (WorldInviteDto invite : fresh) {
            String key = worldInviteKey(invite);
            freshKeys.add(key);
            if (!dismissedWorldInviteKeys.contains(key)) visible.add(invite);
        }
        dismissedWorldInviteKeys.retainAll(freshKeys);
        return visible;
    }

    /** Hides an invite locally, e.g. after joining it. */
    public void dismissWorldInvite(WorldInviteDto invite) {
        String key = worldInviteKey(invite);
        dismissedWorldInviteKeys.add(key);
        cachedWorldInvites.removeIf(i -> worldInviteKey(i).equals(key));
        notifyListeners(worldInvitesListeners, cachedWorldInvites);
    }

    private void notifyNewWorldInvites(List<WorldInviteDto> fresh) {
        Set<String> freshKeys = new HashSet<>();
        for (WorldInviteDto invite : fresh) {
            String key = worldInviteKey(invite);
            freshKeys.add(key);
            if (notifiedWorldInviteKeys.add(key)) {
                showWorldInviteToast(invite);
            }
        }
        notifiedWorldInviteKeys.retainAll(freshKeys);
    }

    private String worldInviteKey(WorldInviteDto invite) {
        return invite.hostName() + "|" + invite.worldName() + "|" + invite.tunnel_ip();
    }

    private void showWorldInviteToast(WorldInviteDto invite) {
        DesktopNotifications.notifyIfAway("invite:" + worldInviteKey(invite),
                I18n.get("notification.craftproxy.world_invite.title", invite.hostName()), invite.worldName());
        if (!ClientSettings.get(ClientSettings.Toggle.WORLD_INVITE_TOASTS)) return;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> WorldInviteToast.show(
                invite.hostName(),
                invite.worldName(),
                SkinManager.getSkinAsyncPublic(invite.hostName())
        ));
    }

    public CompletableFuture<Boolean> sendWorldInvite(String friendName, String friendUuid, String worldName, String ipAddress) {
        return CompletableFuture.supplyAsync(() -> {
            record InvitePayload(String worldName, String ip, String uuid) {}

            HttpUtils.Response res = proxyApi.post("/api/world-invites/send/" + friendName, new InvitePayload(worldName, ipAddress, friendUuid));
            return res.isSuccessful();
        });
    }

    //clear world invites /world-invites/clear
    public void clearWorldInvites() {
        CompletableFuture.supplyAsync(() -> {

            HttpUtils.Response res = proxyApi.post("/api/world-invites/clear", new Object());
            return res.isSuccessful();
        });
    }

    // --- API Calls (CompletableFutures) ---
    public CompletableFuture<Boolean> sendRequestByName(String username) {
        return CompletableFuture.supplyAsync(() -> {
            HttpUtils.Response res = socialApi.post("/api/v2/friends/request/" + username, new Object());
            return res.isSuccessful();
        });
    }

    public CompletableFuture<Boolean> acceptRequest(int senderId) {
        return CompletableFuture.supplyAsync(() -> socialApi.post("/api/v2/friends/accept/" + senderId, new Object()).isSuccessful())
                .thenApply(success -> {
                    if (success) forceRefresh();
                    return success;
                });
    }

    public CompletableFuture<Boolean> declineRequest(int senderId) {
        return CompletableFuture.supplyAsync(() -> socialApi.post("/api/v2/friends/decline/" + senderId, new Object()).isSuccessful())
                .thenApply(success -> {
                    if (success) forceRefresh();
                    return success;
                });
    }

    public CompletableFuture<Boolean> removeFriend(int friendId) {
        return CompletableFuture.supplyAsync(() -> socialApi.delete("/api/v2/friends/" + friendId).isSuccessful())
                .thenApply(success -> {
                    if (success) forceRefresh();
                    return success;
                });
    }

    // --- Status Calls ---

    /** Online status of all friends (blocking), or {@code null} when it failed or the backend is too old. */
    public List<FriendPresenceDto> fetchFriendPresences() {
        try {
            HttpUtils.Response res = socialApi.get("/api/v2/friends/presence");
            if (res.isSuccessful()) {
                FriendPresencesResponse body = res.as(FriendPresencesResponse.class);
                return body != null ? body.presences() : null;
            }
        } catch (Exception e) {
            logPollError(e);
        }
        return null;
    }

    /** The friend with this id, or {@code null} when it is not (or not yet) in the friends list. */
    public UserDto friendById(int id) {
        for (UserDto friend : cachedFriends) {
            if (friend.id() == id) return friend;
        }
        return null;
    }

    // Presence goes to both backends: CraftShot for new mod versions and the website, CraftProxy
    // so friends on old mod versions still see us online (and our world invites get cleaned up).

    // With "appear offline" enabled the player keeps reporting offline, so friends never see them online.

    public void setIngameOnline() {
        reportPresence(appearOffline() ? "offline" : "online");
    }

    private volatile String reportedServer;
    private long nextServerCheckAt;

    /**
     * Client thread, every tick: friends hear about joining, leaving or switching a server right away
     * instead of with the next heartbeat. Hopping through servers is reported every few seconds at most.
     */
    public void reportServerChange() {
        long now = System.currentTimeMillis();
        if (now < nextServerCheckAt) return;
        nextServerCheckAt = now + 500;
        String server = currentServerAddress();
        if (Objects.equals(server, reportedServer)) return;
        nextServerCheckAt = now + 3_000;
        sendHeartbeat();
    }

    public void sendHeartbeat() {
        if (appearOffline()) return;
        reportPresence("heartbeat");
    }

    public CompletableFuture<Boolean> setIngameOffline() {
        return reportPresence("offline");
    }

    /** Sends the presence matching the current "appear offline" setting, e.g. right after it changed. */
    public void reportCurrentPresence() {
        setIngameOnline();
    }

    private static boolean appearOffline() {
        return ClientSettings.get(ClientSettings.Toggle.APPEAR_OFFLINE);
    }

    /**
     * CraftProxy badge: whether other CraftProxy players may see it next to this player's name.
     * {@code idle_seconds} and {@code toasts}: while the player is active and gets message toasts in
     * game, CraftShot sends no phone pushes for messages.
     */
    private static Object presenceBody(String state, String server) {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("badge", !"offline".equals(state) && ModBadgeManager.showsOwnBadge());
        body.put("idle_seconds", InputActivity.idleSeconds());
        body.put("toasts", ClientSettings.get(ClientSettings.Toggle.MESSAGE_TOASTS));
        // Friends see the server (as far as the CraftShot privacy settings allow). Empty clears it: Gson leaves
        // null out, and friends would keep seeing the last server.
        body.put("server", server != null ? server : "");
        return body;
    }

    /**
     * Address of the multiplayer server the player is on, or {@code null} in singleplayer, in hosted
     * CraftProxy worlds (the address would let anyone in) and on LAN or local addresses.
     */
    public static String currentServerAddress() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null || mc.getConnection() == null) return null;
        net.minecraft.client.multiplayer.ServerData server = mc.getCurrentServer();
        if (server == null || server.ip == null) return null;
        String address = server.ip.trim().toLowerCase(java.util.Locale.ROOT);
        String host = address.startsWith("[") ? address : address.replaceFirst(":\\d+$", "");
        if (host.isEmpty() || host.endsWith(Endpoints.tunnelDomainSuffix()) || isLocalHost(host)) return null;
        return address;
    }

    private static boolean isLocalHost(String host) {
        if (host.equals("localhost") || host.endsWith(".local") || host.startsWith("[")) return true;
        if (!host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) return false;
        String[] parts = host.split("\\.");
        int a = Integer.parseInt(parts[0]);
        int b = Integer.parseInt(parts[1]);
        return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b >= 16 && b <= 31)
                || (a == 169 && b == 254) || a == 0;
    }

    /** Completes with whether CraftShot accepted the update; the CraftProxy call is best effort. */
    private CompletableFuture<Boolean> reportPresence(String state) {
        String server = currentServerAddress();
        reportedServer = server;
        CompletableFuture<Void> legacy = CompletableFuture.runAsync(() -> proxyApi.post("/api/mod-status/" + state, new Object()));
        CompletableFuture<Boolean> social = CompletableFuture.supplyAsync(() -> {
            HttpUtils.Response response = socialApi.post("/api/v2/mod-status/" + state, presenceBody(state, server));
            // The CraftShot bell (unread count, new notifications) rides on the heartbeat answer
            if (response.isSuccessful() && !"offline".equals(state)) {
                net.craftproxy.mod.client.craftshot.CraftShotNotifications.onHeartbeat(response.body());
            }
            return response.isSuccessful();
        });
        return legacy.exceptionally(ex -> null).thenCombine(social, (ignored, success) -> success);
    }
}