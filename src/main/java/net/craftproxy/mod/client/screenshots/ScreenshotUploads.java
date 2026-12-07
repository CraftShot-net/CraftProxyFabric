package net.craftproxy.mod.client.screenshots;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotLinks;
import net.craftproxy.mod.client.images.ImageCodec;
import net.craftproxy.mod.client.screens.CraftShotScreen;
import net.craftproxy.mod.client.screens.ScreenshotsScreen;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
//? if >=26.1 {
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
//?} else {
/*import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
*///?}

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Screenshot upload to CraftShot, ported from the CraftShot mod: the "Saved screenshot" chat message
 * gets an [Upload] link, a click uploads the file to CraftShot's {@code /v2/upload} with the CraftShot
 * token CraftProxy already holds, then shows the link and opens the post in the browser.
 * <p>
 * The screenshot manager ({@link ScreenshotsScreen}) uploads through {@link #upload(File, Consumer, Consumer)}.
 * <p>
 * Unlike the CraftShot mod the link carries no file path: only screenshots this client just saved are
 * registered under a short id, so a crafted chat message from a server cannot upload other files.
 * Nothing touches the network before the player clicks; with {@link Toggle#SCREENSHOT_UPLOAD} off,
 * screenshots behave exactly like vanilla.
 */
public final class ScreenshotUploads {
    private static final String UPLOAD_PATH = "/v2/upload";
    /** CraftShot accepts up to 10 MB; bigger screenshots are re-encoded (JPEG, then smaller) to fit. */
    private static final int MAX_UPLOAD_BYTES = 10_000_000;
    /** Links of older screenshots stop working once this many newer ones were taken. */
    private static final int MAX_PENDING = 50;
    private static final String CRAFTSHOT_MOD_ID = "craftshot";

    private static final Map<Integer, Entry> PENDING = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final ExecutorService UPLOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CraftProxy-Screenshot-Upload");
        t.setDaemon(true);
        return t;
    });

    private static final class Entry {
        final File file;

        Entry(File file) {
            this.file = file;
        }
    }

    private ScreenshotUploads() {
    }

    /** The CraftShot mod offers its own upload link; with both installed, only that one shows. */
    public static boolean craftShotModInstalled() {
        return FabricLoader.getInstance().isModLoaded(CRAFTSHOT_MOD_ID);
    }

    public static boolean enabled() {
        return ClientSettings.get(Toggle.SCREENSHOT_UPLOAD) && !craftShotModInstalled();
    }

    /** Whether the "Saved screenshot" message gets any link; with none, the vanilla message is kept as is. */
    public static boolean decorates() {
        return enabled() || ClientSettings.get(Toggle.SCREENSHOT_MANAGER_LINK);
    }

    /**
     * Appends the manager and upload links to vanilla's "Saved screenshot as ..." message; any other message
     * (e.g. "Couldn't save screenshot") is returned unchanged. Runs on the screenshot IO thread.
     */
    public static Component decorate(Component message) {
        try {
            if (!(message.getContents() instanceof TranslatableContents contents)
                    || !"screenshot.success".equals(contents.getKey()) || contents.getArgs().length == 0) {
                return message;
            }
            Object arg = contents.getArgs()[0];
            String name = arg instanceof Component component ? component.getString() : String.valueOf(arg);
            File dir = new File(Minecraft.getInstance().gameDirectory, "screenshots");
            File file = new File(dir, name);
            if (!file.isFile() || !file.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())) {
                return message;
            }

            int id = register(file);
            MutableComponent result = message.copy();
            if (ClientSettings.get(Toggle.SCREENSHOT_MANAGER_LINK)) {
                result.append(Component.literal(" ")).append(tr("screenshot.view").withStyle(style -> ClientCompat.runOnClick(
                        style.withColor(ChatFormatting.GREEN), "/craftproxy view " + id,
                        tr("screenshot.view.hover").withStyle(ChatFormatting.YELLOW))));
            }
            if (enabled()) {
                result.append(Component.literal(" ")).append(tr("screenshot.upload").withStyle(style -> ClientCompat.runOnClick(
                        style.withColor(ChatFormatting.AQUA), "/craftproxy upload " + id,
                        tr("screenshot.upload.hover").withStyle(ChatFormatting.YELLOW))));
            }
            return result;
        } catch (Exception e) {
            System.err.println("[CraftProxy] Could not offer the screenshot upload: " + e.getMessage());
            return message;
        }
    }

    private static int register(File file) {
        int id = NEXT_ID.getAndIncrement();
        PENDING.put(id, new Entry(file));
        // Forget the oldest links; ids only grow, so the smallest ids are the oldest.
        if (PENDING.size() > MAX_PENDING) {
            Iterator<Integer> ids = PENDING.keySet().stream().sorted().iterator();
            while (PENDING.size() > MAX_PENDING && ids.hasNext()) PENDING.remove(ids.next());
        }
        return id;
    }

    /**
     * {@code /craftproxy upload <id>} and {@code /craftproxy view <id>}: run by the chat links, not
     * meant to be typed. {@code /craftproxy screenshots} opens the screenshot manager.
     */
    public static void registerCommand(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        //? if >=26.1 {
        dispatcher.register(ClientCommands.literal("craftproxy")
                .then(ClientCommands.literal("upload")
                        .then(ClientCommands.argument("id", IntegerArgumentType.integer(1))
                                .executes(ctx -> upload(IntegerArgumentType.getInteger(ctx, "id")))))
                .then(ClientCommands.literal("view")
                        .then(ClientCommands.argument("id", IntegerArgumentType.integer(1))
                                .executes(ctx -> view(IntegerArgumentType.getInteger(ctx, "id")))))
                .then(ClientCommands.literal("post")
                        .then(ClientCommands.argument("guid", StringArgumentType.word())
                                .executes(ctx -> showPost(StringArgumentType.getString(ctx, "guid")))))
                .then(ClientCommands.literal("screenshots").executes(ctx -> view(0))));
        //?} else {
        /*dispatcher.register(ClientCommandManager.literal("craftproxy")
                .then(ClientCommandManager.literal("upload")
                        .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1))
                                .executes(ctx -> upload(IntegerArgumentType.getInteger(ctx, "id")))))
                .then(ClientCommandManager.literal("view")
                        .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1))
                                .executes(ctx -> view(IntegerArgumentType.getInteger(ctx, "id")))))
                .then(ClientCommandManager.literal("post")
                        .then(ClientCommandManager.argument("guid", StringArgumentType.word())
                                .executes(ctx -> showPost(StringArgumentType.getString(ctx, "guid")))))
                .then(ClientCommandManager.literal("screenshots").executes(ctx -> view(0))));
        *///?}
    }

    /** Opens the manager, on the screenshot of link {@code id} if it still exists (0: the gallery). */
    private static int view(int id) {
        Entry entry = id > 0 ? PENDING.get(id) : null;
        File file = entry != null ? entry.file : null;
        if (id > 0 && (file == null || !file.isFile())) {
            ClientCompat.chat(tr("screenshot.missing_view").withStyle(ChatFormatting.RED));
            return 0;
        }
        // The chat screen closes after running the command; open the manager on the next tick.
        MCTunnelClient.runNextTick(() -> ScreenshotsScreen.open(null, file));
        return 1;
    }

    /** {@code /craftproxy post <guid>} from the chat link after an upload: the post in CraftShot in game. */
    private static int showPost(String guid) {
        // The chat screen closes after running the command; open CraftShot on the next tick.
        MCTunnelClient.runNextTick(() -> CraftShotScreen.openPost(guid));
        return 1;
    }

    private static int upload(int id) {
        Entry entry = PENDING.get(id);
        if (entry == null || !entry.file.isFile()) {
            if (!enabled()) {
                // Switched off after the link was shown: no upload, no request.
                ClientCompat.chat(prefixed(tr("screenshot.disabled").withStyle(ChatFormatting.RED)));
            } else {
                ClientCompat.chat(prefixed(tr("screenshot.missing").withStyle(ChatFormatting.RED)));
            }
            return 0;
        }
        String existing = uploadedUrl(entry.file);
        if (existing != null) {
            showResult(existing);
            return 1;
        }
        if (isUploading(entry.file)) {
            ClientCompat.chat(prefixed(tr("screenshot.uploading").withStyle(ChatFormatting.GRAY)));
            return 0;
        }
        boolean started = upload(entry.file, url -> {
            showResult(url);
            // Straight into the post (to add a caption) while the player is still in the chat; never
            // pull them out of the game or another screen when the upload finishes later.
            Screen current = ClientCompat.currentScreen();
            if (current == null || current instanceof ChatScreen) openPostInGame(url);
        }, error -> ClientCompat.chat(prefixed(error.copy().withStyle(ChatFormatting.RED))));
        if (started) ClientCompat.chat(prefixed(tr("screenshot.uploading").withStyle(ChatFormatting.GRAY)));
        return started ? 1 : 0;
    }

    /**
     * Links of uploaded screenshots, by file name and content (date and size), so a second click only
     * shows the link. Kept in {@code config/craftproxy-screenshot-uploads.json} so the manager still
     * knows them after a restart; an edited or replaced file counts as not uploaded.
     */
    private static final Map<String, String> UPLOADED = new ConcurrentHashMap<>();
    private static final Set<String> UPLOADING = ConcurrentHashMap.newKeySet();
    private static final Path UPLOADS_FILE = FabricLoader.getInstance().getConfigDir().resolve("craftproxy-screenshot-uploads.json");
    private static volatile boolean uploadsLoaded;

    private static String fileKey(File file) {
        // No folder in the key: moving the game folder keeps the links.
        return file.getName() + "@" + file.lastModified() + "@" + file.length();
    }

    private static void loadUploads() {
        if (uploadsLoaded) return;
        synchronized (UPLOADED) {
            if (uploadsLoaded) return;
            try {
                if (Files.isRegularFile(UPLOADS_FILE)) {
                    JsonObject json = JsonParser.parseString(Files.readString(UPLOADS_FILE, StandardCharsets.UTF_8)).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                        if (entry.getValue().isJsonPrimitive()) UPLOADED.put(entry.getKey(), entry.getValue().getAsString());
                    }
                }
            } catch (Exception e) {
                System.err.println("[CraftProxy] Could not read the screenshot upload list: " + e.getMessage());
            }
            uploadsLoaded = true;
        }
    }

    /** Writes the list next to the other settings; runs on the upload thread. */
    private static void saveUploads() {
        synchronized (UPLOADED) {
            JsonObject json = new JsonObject();
            new TreeMap<>(UPLOADED).forEach(json::addProperty);
            try {
                Files.createDirectories(UPLOADS_FILE.getParent());
                Path temp = UPLOADS_FILE.resolveSibling(UPLOADS_FILE.getFileName() + ".tmp");
                Files.writeString(temp, new GsonBuilder().setPrettyPrinting().create().toJson(json), StandardCharsets.UTF_8);
                Files.move(temp, UPLOADS_FILE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                System.err.println("[CraftProxy] Could not save the screenshot upload list: " + e.getMessage());
            }
        }
    }

    /** The CraftShot link of this exact file if it was uploaded from this client, else {@code null}. */
    public static String uploadedUrl(File file) {
        loadUploads();
        return UPLOADED.get(fileKey(file));
    }

    public static boolean isUploading(File file) {
        return UPLOADING.contains(fileKey(file));
    }

    /**
     * Uploads {@code file} to CraftShot. Exactly one callback runs later on the render thread: with
     * the post URL, or with a message saying what went wrong (setting off, not signed in, too large,
     * network). A file already uploaded reports its link right away without a new request.
     * Returns false when nothing was started (the error callback has run already).
     */
    public static boolean upload(File file, Consumer<String> onSuccess, Consumer<Component> onError) {
        if (!enabled()) {
            onError.accept(tr(craftShotModInstalled() ? "screenshot.craftshot_mod" : "screenshot.disabled"));
            return false;
        }
        if (!file.isFile()) {
            onError.accept(tr("screenshot.missing"));
            return false;
        }
        loadUploads();
        String key = fileKey(file);
        String done = UPLOADED.get(key);
        if (done != null) {
            onSuccess.accept(done);
            return true;
        }
        String token = MCTunnelClient.craftshotToken;
        if (token == null) {
            onError.accept(tr("screenshot.not_signed_in"));
            return false;
        }
        if (!UPLOADING.add(key)) {
            onError.accept(tr("screenshot.uploading"));
            return false;
        }

        ServerData server = Minecraft.getInstance().getCurrentServer();
        String serverIp = server != null ? server.ip : "Singleplayer";
        UPLOADER.execute(() -> {
            try {
                String url = send(file, token, serverIp);
                UPLOADED.put(key, url);
                saveUploads();
                Minecraft.getInstance().execute(() -> onSuccess.accept(url));
            } catch (Exception e) {
                System.err.println("[CraftProxy] Screenshot upload failed: " + e.getMessage());
                String errorKey = e instanceof ChatSendException failure && failure.reason() == ChatSendException.Reason.TOO_LARGE
                        ? "screenshot.too_large" : "screenshot.failed";
                Minecraft.getInstance().execute(() -> onError.accept(tr(errorKey)));
            } finally {
                UPLOADING.remove(key);
            }
        });
        return true;
    }

    /**
     * Like the CraftShot mod: opens the post and signs the browser in to the uploader's CraftShot
     * account; the page removes the parameter from the address again.
     */
    public static void openPost(String url) {
        String token = MCTunnelClient.craftshotToken;
        ClientCompat.openUri(URI.create(token != null ? url + "?auth=" + token : url));
    }

    /** The post in CraftShot in game; the website only when the in-game CraftShot is not available. */
    public static void openPostInGame(String url) {
        String guid = CraftShotLinks.postGuid(url);
        if (guid != null && CraftShotApi.available()) CraftShotScreen.openPost(guid);
        else openPost(url);
    }

    /** Uploads the file and returns the URL of the new post. Runs off the render thread. */
    private static String send(File file, String token, String serverIp) throws IOException {
        ChatAttachment prepared = ImageCodec.prepareUpload(Files.readAllBytes(file.toPath()), MAX_UPLOAD_BYTES);
        String baseName = file.getName().replaceFirst("\\.[^.]+$", "");
        String extension = prepared.fileName().substring(prepared.fileName().lastIndexOf('.'));
        HttpUtils.FilePart part = new HttpUtils.FilePart("screenshot", baseName + extension, prepared.mimeType(), prepared.data());

        HttpUtils.Response response = new HttpUtils(Endpoints.craftShot())
                .onUnauthorized(MCTunnelClient::onCraftshotUnauthorized)
                .postMultipart(UPLOAD_PATH, Map.of("access_token", token, "server_ip", serverIp), List.of(part));
        if (!response.isSuccessful()) {
            throw new IOException("HTTP " + response.status());
        }
        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        return json.getAsJsonObject("data").get("url").getAsString();
    }

    private static void showResult(String url) {
        MutableComponent copy = tr("screenshot.copy_link").withStyle(style -> ClientCompat.copyOnClick(
                style.withColor(ChatFormatting.GOLD), url, tr("screenshot.copy_link.hover").withStyle(ChatFormatting.GRAY)));
        MutableComponent message = tr("screenshot.uploaded").withStyle(ChatFormatting.GREEN);
        String guid = CraftShotLinks.postGuid(url);
        if (guid != null && CraftShotApi.available()) {
            message.append(Component.literal(" ")).append(tr("screenshot.show_post").withStyle(style -> ClientCompat.runOnClick(
                    style.withColor(ChatFormatting.GREEN), "/craftproxy post " + guid,
                    tr("screenshot.show_post.hover").withStyle(ChatFormatting.YELLOW))));
        }
        ClientCompat.chat(prefixed(message.append(Component.literal(" ")).append(copy)));
    }

    private static MutableComponent prefixed(Component message) {
        return Component.literal("[CraftShot] ").withStyle(ChatFormatting.GOLD).append(message);
    }

    private static MutableComponent tr(String key) {
        return MCTunnelClient.tr(key);
    }
}
