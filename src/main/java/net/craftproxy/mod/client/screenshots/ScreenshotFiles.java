package net.craftproxy.mod.client.screenshots;

import net.minecraft.client.Minecraft;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The files behind the screenshot manager: listing {@code <gameDir>/screenshots}, moving files to
 * the system trash, writing edited copies and opening the folder. Everything except
 * {@link #list()}, {@link #directory()} and {@link #openFolder()} blocks and belongs on a worker thread.
 */
public final class ScreenshotFiles {
    private static final String[] EXTENSIONS = {".png", ".jpg", ".jpeg"};

    private ScreenshotFiles() {
    }

    /** One image in the screenshots folder. */
    public record Shot(Path path, String name, long modified, long size) {
        /** Changes when the file is replaced, so cached thumbnails of the old content are not reused. */
        public String key() {
            return path + "@" + modified + "@" + size;
        }
    }

    public static Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String extension : EXTENSIONS) {
            if (lower.endsWith(extension)) return true;
        }
        return false;
    }

    /** Every image in the folder, newest first. Fast enough for the render thread (no file content is read). */
    public static List<Shot> list() {
        Path dir = directory();
        if (!Files.isDirectory(dir)) return List.of();
        List<Shot> shots = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.forEach(path -> {
                String name = path.getFileName().toString();
                if (!isImage(name)) return;
                try {
                    BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                    if (!attributes.isRegularFile()) return;
                    shots.add(new Shot(path, name, attributes.lastModifiedTime().toMillis(), attributes.size()));
                } catch (IOException ignored) {
                    // Deleted while listing.
                }
            });
        } catch (IOException e) {
            System.err.println("[CraftProxy] Could not list screenshots: " + e.getMessage());
        }
        shots.sort(Comparator.comparingLong(Shot::modified).reversed().thenComparing(Shot::name, Comparator.reverseOrder()));
        return shots;
    }

    /** Opens the screenshots folder in the system file browser, creating it first if needed. */
    public static void openFolder() {
        Path dir = directory();
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        //? if >=26.3 {
        com.mojang.blaze3d.Blaze3D.openPath(dir);
        //?} else if >=1.21.11 {
        /*net.minecraft.util.Util.getPlatform().openFile(dir.toFile());
        *///?} else {
        /*net.minecraft.Util.getPlatform().openFile(dir.toFile());
        *///?}
    }

    // --- Formatting ---

    /** File date in the game language, e.g. "06.12.2026, 14:03". */
    public static String formatDate(long millis) {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        Locale locale = Locale.forLanguageTag(code.replace('_', '-'));
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(locale)
                .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    // --- Trash and delete ---

    private enum Os {WINDOWS, MAC, LINUX, OTHER}

    private static Os os() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) return Os.WINDOWS;
        if (name.contains("mac")) return Os.MAC;
        if (name.contains("linux") || name.contains("bsd")) return Os.LINUX;
        return Os.OTHER;
    }

    /**
     * {@link Desktop#moveToTrash} only works outside AWT headless mode, which Minecraft normally
     * runs in; then the platform's own trash command is used.
     */
    private static boolean desktopTrash() {
        try {
            return !GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean onPath(String program) {
        String path = System.getenv("PATH");
        if (path == null) return false;
        for (String dir : path.split(File.pathSeparator)) {
            if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, program))) return true;
        }
        return false;
    }

    /** Whether deleting will most likely move the file to the trash (and not delete it for good). */
    public static boolean trashSupported() {
        if (desktopTrash()) return true;
        return switch (os()) {
            case WINDOWS, MAC -> true;
            case LINUX -> onPath("gio") || onPath("trash-put");
            case OTHER -> false;
        };
    }

    /** Moves the file to the system trash; returns true when it is gone from the folder afterwards. Blocks. */
    public static boolean moveToTrash(Path file) {
        if (desktopTrash()) {
            try {
                if (Desktop.getDesktop().moveToTrash(file.toFile()) && !Files.exists(file)) return true;
            } catch (Throwable ignored) {
            }
        }
        String path = file.toAbsolutePath().toString();
        List<List<String>> commands = new ArrayList<>();
        switch (os()) {
            // The path goes in through an environment variable, so no quoting can break the command.
            case WINDOWS -> commands.add(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                    "Add-Type -AssemblyName Microsoft.VisualBasic; [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteFile("
                            + "$env:CRAFTPROXY_TRASH_PATH, 'OnlyErrorDialogs', 'SendToRecycleBin')"));
            case MAC -> commands.add(List.of("osascript",
                    "-e", "on run argv",
                    "-e", "set target to POSIX file (item 1 of argv)",
                    "-e", "tell application \"Finder\" to delete target",
                    "-e", "end run", path));
            case LINUX -> {
                if (onPath("gio")) commands.add(List.of("gio", "trash", "--", path));
                if (onPath("trash-put")) commands.add(List.of("trash-put", "--", path));
            }
            default -> {
            }
        }
        for (List<String> command : commands) {
            try {
                ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
                builder.environment().put("CRAFTPROXY_TRASH_PATH", path);
                Process process = builder.start();
                process.getInputStream().readAllBytes();
                if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly();
            } catch (IOException e) {
                System.err.println("[CraftProxy] Trash command failed: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            if (!Files.exists(file)) return true;
        }
        return false;
    }

    /** Deletes the file for good. Blocks. */
    public static boolean deletePermanently(Path file) {
        try {
            Files.deleteIfExists(file);
            return true;
        } catch (IOException e) {
            System.err.println("[CraftProxy] Could not delete screenshot: " + e.getMessage());
            return false;
        }
    }

    // --- Edited copies ---

    /** {@code <name>_edited.png} next to the original, or {@code _edited_2}, {@code _edited_3}, ... if taken. */
    public static Path editedCopyPath(Path original) {
        String name = original.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        Path dir = original.getParent();
        Path candidate = dir.resolve(base + "_edited.png");
        for (int i = 2; Files.exists(candidate); i++) {
            candidate = dir.resolve(base + "_edited_" + i + ".png");
        }
        return candidate;
    }

    /**
     * Reads {@code source}, applies the edits and writes the result to {@code target} in the format
     * its extension names. The file is written next to the target first and then moved over it,
     * so a failed save never leaves half an image behind. Blocks.
     */
    public static void writeEdited(Path source, Path target, List<ScreenshotEdits.Op> ops) throws IOException {
        BufferedImage image = ImageIO.read(source.toFile());
        if (image == null) throw new IOException("Unsupported image");
        BufferedImage result = ScreenshotEdits.apply(image, ops);

        String lower = target.getFileName().toString().toLowerCase(Locale.ROOT);
        boolean jpeg = lower.endsWith(".jpg") || lower.endsWith(".jpeg");
        BufferedImage encoded = result;
        if (jpeg) {
            // JPEG has no alpha channel.
            encoded = new BufferedImage(result.getWidth(), result.getHeight(), BufferedImage.TYPE_INT_RGB);
            encoded.getGraphics().drawImage(result, 0, 0, null);
        }
        Path temp = Files.createTempFile(target.getParent(), ".craftproxy-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                if (!ImageIO.write(encoded, jpeg ? "jpeg" : "png", out)) throw new IOException("No image writer");
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
