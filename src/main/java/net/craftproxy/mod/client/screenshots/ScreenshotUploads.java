package net.craftproxy.mod.client.screenshots;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.images.ImageCodec;
import net.craftproxy.mod.client.utils.HttpUtils;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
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
import java.nio.file.Files;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Screenshot upload to CraftShot, ported from the CraftShot mod: the "Saved screenshot" chat message
 * gets an [Upload] link, a click uploads the file to CraftShot's {@code /v2/upload} with the CraftShot
 * token CraftProxy already holds, then shows the link and opens the post in the browser.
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
        volatile boolean uploading;
        volatile String url;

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

    /**
     * Appends the upload link to vanilla's "Saved screenshot as ..." message; any other message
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
            MutableComponent link = tr("screenshot.upload").withStyle(style -> ClientCompat.runOnClick(
                    style.withColor(ChatFormatting.AQUA), "/craftproxy upload " + id,
                    tr("screenshot.upload.hover").withStyle(ChatFormatting.YELLOW)));
            return message.copy().append(Component.literal(" ")).append(link);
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

    /** {@code /craftproxy upload <id>}: run by the chat link, not meant to be typed. */
    public static void registerCommand(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        //? if >=26.1 {
        dispatcher.register(ClientCommands.literal("craftproxy")
                .then(ClientCommands.literal("upload")
                        .then(ClientCommands.argument("id", IntegerArgumentType.integer(1))
        //?} else {
        /*dispatcher.register(ClientCommandManager.literal("craftproxy")
                .then(ClientCommandManager.literal("upload")
                        .then(ClientCommandManager.argument("id", IntegerArgumentType.integer(1))
        *///?}
                                .executes(ctx -> upload(IntegerArgumentType.getInteger(ctx, "id"))))));
    }

    private static int upload(int id) {
        if (!enabled()) {
            // Switched off after the link was shown: no upload, no request.
            ClientCompat.chat(prefixed(tr("screenshot.disabled").withStyle(ChatFormatting.RED)));
            return 0;
        }
        Entry entry = PENDING.get(id);
        if (entry == null || !entry.file.isFile()) {
            ClientCompat.chat(prefixed(tr("screenshot.missing").withStyle(ChatFormatting.RED)));
            return 0;
        }
        if (entry.url != null) {
            showResult(entry.url);
            return 1;
        }
        if (entry.uploading) {
            ClientCompat.chat(prefixed(tr("screenshot.uploading").withStyle(ChatFormatting.GRAY)));
            return 0;
        }
        String token = MCTunnelClient.craftshotToken;
        if (token == null) {
            ClientCompat.chat(prefixed(tr("screenshot.not_signed_in").withStyle(ChatFormatting.RED)));
            return 0;
        }

        ServerData server = Minecraft.getInstance().getCurrentServer();
        String serverIp = server != null ? server.ip : "Singleplayer";
        entry.uploading = true;
        ClientCompat.chat(prefixed(tr("screenshot.uploading").withStyle(ChatFormatting.GRAY)));
        UPLOADER.execute(() -> {
            try {
                String url = send(entry.file, token, serverIp);
                entry.url = url;
                Minecraft.getInstance().execute(() -> showResult(url));
                // Like the CraftShot mod: opens the post and signs the browser in to the uploader's
                // CraftShot account; the page removes the parameter from the address again.
                ClientCompat.openUri(URI.create(url + "?auth=" + token));
            } catch (Exception e) {
                System.err.println("[CraftProxy] Screenshot upload failed: " + e.getMessage());
                String key = e instanceof ChatSendException failure && failure.reason() == ChatSendException.Reason.TOO_LARGE
                        ? "screenshot.too_large" : "screenshot.failed";
                Minecraft.getInstance().execute(() -> ClientCompat.chat(prefixed(tr(key).withStyle(ChatFormatting.RED))));
            } finally {
                entry.uploading = false;
            }
        });
        return 1;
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
        ClientCompat.chat(prefixed(tr("screenshot.uploaded").withStyle(ChatFormatting.GREEN)
                .append(Component.literal(" ")).append(copy)));
    }

    private static MutableComponent prefixed(Component message) {
        return Component.literal("[CraftShot] ").withStyle(ChatFormatting.GOLD).append(message);
    }

    private static MutableComponent tr(String key) {
        return MCTunnelClient.tr(key);
    }
}
