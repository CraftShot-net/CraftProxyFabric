package net.craftproxy.mod.client.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.gui.UpdateToast;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the mod up to date by itself, from Modrinth only.
 * <ol>
 *     <li>On start, asks Modrinth's update endpoint for the newest release of the running jar (found by its
 *     SHA-1) for Fabric and the running Minecraft version. Nothing else is sent. Jars Modrinth does not know,
 *     such as dev builds, are left alone.</li>
 *     <li>Downloads the new jar from {@code cdn.modrinth.com} into {@code config/craftproxy/update/} and checks
 *     it against the SHA-512 Modrinth lists.</li>
 *     <li>When Minecraft exits, {@link UpdateSwapper} replaces the old jar in the mods folder. Nothing changes
 *     while the game runs.</li>
 * </ol>
 * Off with the "Automatic updates" setting; turning it off before closing the game cancels a pending install.
 * If the install fails, the next start finds the downloaded file again and simply tries once more.
 */
public final class AutoUpdater {
    private static final String API = "https://api.modrinth.com/v2";
    private static final String CDN_PREFIX = "https://cdn.modrinth.com/";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(2);
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static final AtomicBoolean HOOK_ADDED = new AtomicBoolean();

    /** Set once an update is downloaded and verified; installed on exit. */
    private static volatile Pending pending;

    private record Pending(Path currentJar, Path downloaded, Path target, String version) {
    }

    private AutoUpdater() {
    }

    /** Version that gets installed on exit, or {@code null}. */
    public static String pendingVersion() {
        Pending p = pending;
        return p == null ? null : p.version();
    }

    /** Checks for an update once per game start, in the background. */
    public static void start() {
        if (!ClientSettings.get(Toggle.AUTO_UPDATE)) return;
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        if (!STARTED.compareAndSet(false, true)) return;

        Thread thread = new Thread(AutoUpdater::run, "CraftProxy-Updater");
        thread.setDaemon(true);
        thread.start();
    }

    private static void run() {
        try {
            check();
        } catch (Exception e) {
            System.err.println("[CraftProxy] Update check failed: " + e);
        }
    }

    private static void check() throws Exception {
        ModContainer mod = FabricLoader.getInstance().getModContainer(CraftProxy.MOD_ID).orElse(null);
        Path currentJar = ownJar(mod);
        if (currentJar == null) return;

        String currentSha1 = hash("SHA-1", currentJar);
        String mcVersion = FabricLoader.getInstance().getModContainer("minecraft")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse(null);
        if (mcVersion == null) return;

        JsonObject body = new JsonObject();
        JsonArray loaders = new JsonArray();
        loaders.add("fabric");
        JsonArray gameVersions = new JsonArray();
        gameVersions.add(mcVersion);
        body.add("loaders", loaders);
        body.add("game_versions", gameVersions);

        HttpResponse<String> response = CLIENT.send(
                HttpRequest.newBuilder(URI.create(API + "/version_file/" + currentSha1 + "/update?algorithm=sha1"))
                        .timeout(REQUEST_TIMEOUT)
                        .header("User-Agent", userAgent(mod))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        // 404: Modrinth does not know this jar (dev or self-built), or there is no build for this version.
        if (response.statusCode() == 404) return;
        if (response.statusCode() != 200) {
            System.err.println("[CraftProxy] Update check: Modrinth answered " + response.statusCode());
            return;
        }

        JsonObject version = JsonParser.parseString(response.body()).getAsJsonObject();
        if (!"release".equals(string(version, "version_type"))) return;
        JsonObject file = primaryFile(version);
        if (file == null) return;

        JsonObject hashes = file.getAsJsonObject("hashes");
        String newSha1 = string(hashes, "sha1");
        String newSha512 = string(hashes, "sha512");
        String url = string(file, "url");
        String filename = string(file, "filename");
        String versionNumber = string(version, "version_number");
        if (newSha1 == null || newSha512 == null || url == null || filename == null) return;
        if (newSha1.equalsIgnoreCase(currentSha1)) {
            cleanUpdateDir(null);
            return;
        }
        // Only ever install files from Modrinth's own CDN, and only plain jar names.
        if (!url.startsWith(CDN_PREFIX) || !filename.matches("[A-Za-z0-9._+\\-]+\\.jar")) return;

        Path updateDir = updateDir();
        Files.createDirectories(updateDir);
        Path downloaded = updateDir.resolve(filename);
        cleanUpdateDir(downloaded);

        boolean fresh = false;
        if (!Files.isRegularFile(downloaded) || !newSha512.equalsIgnoreCase(hash("SHA-512", downloaded))) {
            download(mod, url, downloaded, newSha512);
            fresh = true;
        }

        if (!ClientSettings.get(Toggle.AUTO_UPDATE)) return;
        Path target = currentJar.resolveSibling(filename);
        pending = new Pending(currentJar, downloaded, target, versionNumber);
        if (HOOK_ADDED.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(AutoUpdater::installOnExit, "CraftProxy-UpdateInstall"));
        }
        System.out.println("[CraftProxy] Update " + versionNumber + " is ready and gets installed when Minecraft closes.");
        if (fresh) {
            String shown = versionNumber;
            Minecraft.getInstance().execute(() -> UpdateToast.show(shown));
        }
    }

    /** The jar this mod was loaded from, or {@code null} when it is not a plain jar in a folder we can write to. */
    private static Path ownJar(ModContainer mod) {
        if (mod == null) return null;
        ModOrigin origin = mod.getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH) return null; // nested in another jar, e.g. a modpack bundle
        List<Path> paths = origin.getPaths();
        if (paths.size() != 1) return null;
        Path jar = paths.get(0).toAbsolutePath();
        if (!Files.isRegularFile(jar) || !jar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return null;
        }
        if (!Files.isWritable(jar.getParent())) return null;
        return jar;
    }

    private static void download(ModContainer mod, String url, Path destination, String expectedSha512) throws Exception {
        Path part = destination.resolveSibling(destination.getFileName() + ".part");
        HttpResponse<Path> response = CLIENT.send(
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(DOWNLOAD_TIMEOUT)
                        .header("User-Agent", userAgent(mod))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofFile(part));
        try {
            if (response.statusCode() != 200) {
                throw new IOException("download answered " + response.statusCode());
            }
            String actual = hash("SHA-512", part);
            if (!expectedSha512.equalsIgnoreCase(actual)) {
                throw new IOException("downloaded file does not match Modrinth's SHA-512");
            }
            Files.move(part, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** Shutdown hook: hands the swap to a helper process that waits until this JVM is gone. */
    private static void installOnExit() {
        Pending p = pending;
        if (p == null || !ClientSettings.get(Toggle.AUTO_UPDATE)) return;
        if (!Files.isRegularFile(p.downloaded()) || !Files.isRegularFile(p.currentJar())) return;
        try {
            startHelper(p);
        } catch (Exception e) {
            // No helper (e.g. no java binary found): try in place. Works where open files can be moved
            // (Linux, macOS); on Windows it fails harmlessly and the next start tries again.
            String error = UpdateSwapper.swap(p.currentJar(), p.downloaded(), p.target());
            System.err.println("[CraftProxy] Update helper failed to start (" + e + "), in place: "
                    + (error == null ? "installed" : error));
        }
    }

    private static void startHelper(Pending p) throws IOException {
        Path helperRoot = updateDir().resolve("helper");
        String classPath = UpdateSwapper.class.getName().replace('.', '/') + ".class";
        Path classFile = helperRoot.resolve(classPath);
        Files.createDirectories(classFile.getParent());
        try (InputStream in = UpdateSwapper.class.getClassLoader().getResourceAsStream(classPath)) {
            if (in == null) throw new IOException("helper class not found in the jar");
            Files.copy(in, classFile, StandardCopyOption.REPLACE_EXISTING);
        }

        Path java = javaBinary();
        Path log = updateDir().resolve("update.log");
        new ProcessBuilder(
                java.toString(), "-Xmx32m", "-cp", helperRoot.toString(), UpdateSwapper.class.getName(),
                Long.toString(ProcessHandle.current().pid()),
                p.currentJar().toString(), p.downloaded().toString(), p.target().toString())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(log.toFile()))
                .redirectInput(ProcessBuilder.Redirect.from(nullDevice()))
                .start();
    }

    private static Path javaBinary() throws IOException {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        // javaw on Windows: no console window flashing up after the game closes.
        for (String name : windows ? new String[]{"javaw.exe", "java.exe"} : new String[]{"java"}) {
            Path candidate = bin.resolve(name);
            if (Files.isExecutable(candidate)) return candidate;
        }
        throw new IOException("no java binary in " + bin);
    }

    private static java.io.File nullDevice() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return new java.io.File(windows ? "NUL" : "/dev/null");
    }

    /** Removes downloads of other versions; keeps {@code keep}, the helper and the log. */
    private static void cleanUpdateDir(Path keep) {
        Path dir = updateDir();
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.{jar,part}")) {
            for (Path file : files) {
                if (keep == null || !file.equals(keep)) Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            System.err.println("[CraftProxy] Could not clean " + dir + ": " + e.getMessage());
        }
    }

    private static Path updateDir() {
        return FabricLoader.getInstance().getConfigDir().resolve(CraftProxy.MOD_ID).resolve("update");
    }

    private static JsonObject primaryFile(JsonObject version) {
        JsonArray files = version.getAsJsonArray("files");
        if (files == null || files.isEmpty()) return null;
        for (JsonElement element : files) {
            JsonObject file = element.getAsJsonObject();
            if (file.has("primary") && file.get("primary").getAsBoolean()) return file;
        }
        return files.get(0).getAsJsonObject();
    }

    private static String string(JsonObject object, String key) {
        if (object == null) return null;
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String hash(String algorithm, Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Modrinth asks API clients for a User-Agent that identifies them. */
    private static String userAgent(ModContainer mod) {
        String version = mod == null ? "unknown" : mod.getMetadata().getVersion().getFriendlyString();
        return "craftproxy-mod/" + version + " (+https://craftproxy.net)";
    }
}
