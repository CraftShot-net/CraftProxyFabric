package net.craftproxy.mod.client.craftshot;

import com.google.gson.Gson;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.minecraft.client.Minecraft;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * In-game CraftShot: the mod's client for CraftShot's {@code /api/v2/craftshot} endpoints (feeds, posts,
 * comments, profiles, notifications), signed in with the same CraftShot token as the direct messages.
 * <p>
 * Every call runs on a small background pool and completes off the render thread; screens hop back with
 * {@code Minecraft.execute}. A failed call completes exceptionally with {@link ApiException}.
 */
public final class CraftShotApi {
    private static final Gson GSON = new Gson();
    private static final String BASE = "/api/v2/craftshot";
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> {
        Thread thread = new Thread(r, "CraftShotApi");
        thread.setDaemon(true);
        return thread;
    });

    private CraftShotApi() {
    }

    // =====================================================================================
    // DTOs (field names follow the JSON)
    // =====================================================================================

    /** A player; {@code following} only in lists (whether the viewer follows them). */
    public record User(int id, String username, String uuid, Boolean following) {
        public boolean isFollowed() {
            return Boolean.TRUE.equals(following);
        }
    }

    /** One image of a post: JPEG copies made for the mod. */
    /** {@code width} and {@code height} are missing for older uploads: use {@link #pixelWidth}/{@link #pixelHeight}. */
    public record Image(String guid, String thumb, String full, Integer width, Integer height) {
        /** Width in pixels, 0 when unknown. */
        public int pixelWidth() {
            return width == null ? 0 : width;
        }

        /** Height in pixels, 0 when unknown. */
        public int pixelHeight() {
            return height == null ? 0 : height;
        }
    }

    /** A post; counters and flags change in place when the player likes, reposts or saves it. */
    public static final class Post {
        public String guid;
        public String type;
        public String url;
        public User author;
        public String created_at;
        public String text;
        public boolean voice;
        public List<Image> images;
        public String server;
        public boolean server_hidden;
        public int likes;
        public boolean liked;
        public int comments;
        public int reposts;
        public boolean reposted;
        public boolean saved;
        public User reposted_by;
        public boolean own;

        public boolean isText() {
            return "text".equals(type);
        }

        public List<Image> images() {
            return images == null ? List.of() : images;
        }

        /** Copies the counters of a fresher copy of the same post. */
        public void update(Post fresh) {
            if (fresh == null) return;
            text = fresh.text;
            images = fresh.images;
            server = fresh.server;
            server_hidden = fresh.server_hidden;
            likes = fresh.likes;
            liked = fresh.liked;
            comments = fresh.comments;
            reposts = fresh.reposts;
            reposted = fresh.reposted;
            saved = fresh.saved;
        }
    }

    public record Page(List<Post> posts, boolean has_more, Boolean hidden) {
        public List<Post> list() {
            return posts == null ? List.of() : posts;
        }
    }

    public record Comment(int id, Integer parent_id, String reply_to, User author, String text, String created_at, boolean own) {
    }

    public record Mutuals(int count, List<User> users) {
    }

    public record Counts(int followers, int following, int posts) {
    }

    public record Skin(String url, boolean slim) {
    }

    public record Link(String type, String label, String url, String value) {
    }

    public static final class Profile {
        public User user;
        public boolean self;
        public String bio;
        public String joined_at;
        public boolean verified;
        public boolean online;
        public boolean in_game;
        public String server;
        public String last_active_at;
        public boolean following;
        public boolean follows_you;
        public Mutuals mutuals;
        public Counts counts;
        public List<String> earlier_names;
        public List<Skin> skins;
        public String cape;
        public List<Link> links;
        public boolean likes_visible;
        public String profile_url;
    }

    public record Notification(int id, String type, List<User> actors, int others, boolean read, String created_at,
                               String post_guid, String thumb, String text) {
    }

    public record Notifications(List<Notification> notifications, boolean has_more, int unread) {
    }

    public record LikeResult(boolean liked, int likes) {
    }

    public record RepostResult(boolean reposted, int count) {
    }

    public record SaveResult(boolean bookmarked) {
    }

    public record FollowResult(boolean following, int followers) {
    }

    /** A request that failed: {@code status} 0 for network errors. */
    public static final class ApiException extends RuntimeException {
        public final int status;

        public ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private record PostWrap(Post post) {
    }

    private record UsersWrap(List<User> users) {
    }

    private record CommentsWrap(List<Comment> comments) {
    }

    private record CommentWrap(Comment comment) {
    }

    private record CaptionResult(String caption) {
    }

    private record VisibilityResult(boolean hidden) {
    }

    private record BioResult(String bio) {
    }

    // =====================================================================================
    // Calls
    // =====================================================================================

    public static boolean available() {
        return MCTunnelClient.craftshotToken != null && MCTunnelClient.craftshotUserId != null;
    }

    public static int myUserId() {
        Integer id = MCTunnelClient.craftshotUserId;
        return id == null ? -1 : id;
    }

    public static CompletableFuture<Page> feed(String filter, int page, String server) {
        String path = BASE + "/feed?filter=" + enc(filter) + "&page=" + page + (server != null ? "&server=" + enc(server) : "");
        return get(path, r -> r.as(Page.class));
    }

    public static CompletableFuture<Post> post(String guid) {
        return get(BASE + "/posts/" + enc(guid), r -> r.as(PostWrap.class).post());
    }

    public static CompletableFuture<LikeResult> like(String guid, boolean liked) {
        return post(BASE + "/posts/" + enc(guid) + "/like", Map.of("liked", liked), r -> r.as(LikeResult.class));
    }

    public static CompletableFuture<List<User>> likes(String guid) {
        return get(BASE + "/posts/" + enc(guid) + "/likes", r -> r.as(UsersWrap.class).users());
    }

    public static CompletableFuture<RepostResult> repost(String guid) {
        return post(BASE + "/posts/" + enc(guid) + "/repost", Map.of(), r -> r.as(RepostResult.class));
    }

    public static CompletableFuture<SaveResult> save(String guid) {
        return post(BASE + "/posts/" + enc(guid) + "/bookmark", Map.of(), r -> r.as(SaveResult.class));
    }

    public static CompletableFuture<Void> deletePost(String guid) {
        return call(api -> api.delete(BASE + "/posts/" + enc(guid)), r -> null);
    }

    public static CompletableFuture<String> editCaption(String guid, String caption) {
        Map<String, Object> body = new HashMap<>();
        body.put("caption", caption);
        return call(api -> api.patch(BASE + "/posts/" + enc(guid), body), r -> r.as(CaptionResult.class).caption());
    }

    public static CompletableFuture<Boolean> serverVisibility(String guid, boolean hidden) {
        return post(BASE + "/posts/" + enc(guid) + "/server-visibility", Map.of("hidden", hidden), r -> r.as(VisibilityResult.class).hidden());
    }

    public static CompletableFuture<Post> textPost(String text) {
        return post(BASE + "/posts/text", Map.of("text", text), r -> r.as(PostWrap.class).post());
    }

    public static CompletableFuture<Post> gallery(List<String> guids, String caption) {
        Map<String, Object> body = new HashMap<>();
        body.put("guids", guids);
        body.put("caption", caption);
        return post(BASE + "/posts/gallery", body, r -> r.as(PostWrap.class).post());
    }

    public static CompletableFuture<List<Comment>> comments(String guid) {
        return get(BASE + "/posts/" + enc(guid) + "/comments", r -> r.as(CommentsWrap.class).comments());
    }

    public static CompletableFuture<Comment> comment(String guid, String text, Integer parentId) {
        Map<String, Object> body = new HashMap<>();
        body.put("text", text);
        if (parentId != null) body.put("parent_id", parentId);
        return post(BASE + "/posts/" + enc(guid) + "/comments", body, r -> r.as(CommentWrap.class).comment());
    }

    public static CompletableFuture<Void> deleteComment(String guid, int id) {
        return call(api -> api.delete(BASE + "/posts/" + enc(guid) + "/comments/" + id), r -> null);
    }

    public static CompletableFuture<List<User>> mentions(String query) {
        return get(BASE + "/mentions?q=" + enc(query), r -> List.of(r.as(User[].class)));
    }

    public static CompletableFuture<Profile> profile(String username) {
        return get(BASE + "/users/" + enc(username), r -> r.as(Profile.class));
    }

    public static CompletableFuture<Page> profilePosts(String username, String tab, int page) {
        return get(BASE + "/users/" + enc(username) + "/posts?tab=" + enc(tab) + "&page=" + page, r -> r.as(Page.class));
    }

    /** {@code list}: followers, following or mutuals. */
    public static CompletableFuture<List<User>> people(String username, String list) {
        return get(BASE + "/users/" + enc(username) + "/" + list, r -> r.as(UsersWrap.class).users());
    }

    public static CompletableFuture<FollowResult> follow(String username, boolean following) {
        return post(BASE + "/users/" + enc(username) + "/follow", Map.of("following", following), r -> r.as(FollowResult.class));
    }

    public static CompletableFuture<String> setBio(String bio) {
        Map<String, Object> body = new HashMap<>();
        body.put("bio", bio);
        return call(api -> api.put(BASE + "/me/bio", body), r -> r.as(BioResult.class).bio());
    }

    public static CompletableFuture<List<User>> search(String query) {
        return get(BASE + "/users/search?q=" + enc(query), r -> r.as(UsersWrap.class).users());
    }

    public static CompletableFuture<Notifications> notifications(int page) {
        return get(BASE + "/notifications?page=" + page + "&lang=" + language(), r -> r.as(Notifications.class));
    }

    public static CompletableFuture<Void> markNotificationsRead() {
        return post(BASE + "/notifications/read", Map.of(), r -> null);
    }

    /** One watch-time or view event, as the website's tracker sends it ({@link CraftShotTelemetry}). */
    public record Event(String post_guid, String type, long value) {
    }

    public static CompletableFuture<Void> analytics(List<Event> events) {
        return post(BASE + "/analytics", Map.of("events", events), r -> null);
    }

    /** Reports a post ({@code type} "post", key = guid), a comment ("comment", key = id) or a player ("user", key = name). */
    public static CompletableFuture<Void> report(String type, String key, ChatService.ReportReason reason) {
        return post("/api/v2/report", Map.of("type", type, "key", key, "reason", reason.key()), r -> null);
    }

    /** "de" or "en" for texts CraftShot translates (system notices). */
    public static String language() {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        return code != null && code.toLowerCase(Locale.ROOT).startsWith("de") ? "de" : "en";
    }

    // =====================================================================================
    // Plumbing
    // =====================================================================================

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static HttpUtils api() {
        String token = MCTunnelClient.craftshotToken;
        if (token == null) throw new ApiException(401, "Not signed in to CraftShot");
        return new HttpUtils(Endpoints.craftShot()).authToken(token).onUnauthorized(MCTunnelClient::onCraftshotUnauthorized);
    }

    private static <T> CompletableFuture<T> get(String path, Function<HttpUtils.Response, T> parse) {
        return call(api -> api.get(path), parse);
    }

    private static <T> CompletableFuture<T> post(String path, Object body, Function<HttpUtils.Response, T> parse) {
        return call(api -> api.post(path, body), parse);
    }

    private static <T> CompletableFuture<T> call(Function<HttpUtils, HttpUtils.Response> request, Function<HttpUtils.Response, T> parse) {
        return CompletableFuture.supplyAsync(() -> {
            HttpUtils.Response response;
            try {
                response = request.apply(api());
            } catch (HttpUtils.HttpUtilsException e) {
                System.err.println("[CraftProxy] CraftShot request failed: " + e.getMessage());
                throw new ApiException(0, e.getMessage());
            }
            if (!response.isSuccessful()) {
                System.err.println("[CraftProxy] CraftShot answered " + response.status() + ": " + snippet(response.body()));
                throw new ApiException(response.status(), "CraftShot answered " + response.status());
            }
            try {
                return parse.apply(response);
            } catch (RuntimeException e) {
                System.err.println("[CraftProxy] Unexpected CraftShot answer (" + e + "): " + snippet(response.body()));
                throw new ApiException(response.status(), "Unexpected answer: " + e.getMessage());
            }
        }, POOL);
    }

    private static String snippet(String body) {
        if (body == null) return "";
        String flat = body.replaceAll("\\s+", " ");
        return flat.length() > 300 ? flat.substring(0, 300) + "..." : flat;
    }

    /** The {@link ApiException} behind a failed future, or {@code null}. */
    public static ApiException failure(Throwable error) {
        Throwable cause = error;
        while (cause != null && !(cause instanceof ApiException)) cause = cause.getCause();
        return (ApiException) cause;
    }

    static Gson gson() {
        return GSON;
    }
}
