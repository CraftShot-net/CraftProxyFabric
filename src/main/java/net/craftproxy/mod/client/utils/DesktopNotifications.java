package net.craftproxy.mod.client.utils;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.config.ClientSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Alerts for the moments the game window is not focused (tabbed out, minimized), so a message or
 * invite is not missed. In-game toasts stay as they are.
 * <p>
 * On Windows a short sound plays; the count on the taskbar icon ({@link TaskbarBadge}) shows what is
 * waiting. Windows toasts would carry the name of whatever app sends them (PowerShell) and cannot open
 * the chat on click. macOS ({@code osascript}) and Linux ({@code notify-send}) get a notification of the
 * system. Title and text only ever reach the command as arguments, so no message can inject commands.
 */
public final class DesktopNotifications {
    /** Several messages from one sender in a row become one notification. */
    private static final long SAME_KEY_COOLDOWN_MS = 6000;
    private static final int MAX_TITLE = 64;
    private static final int MAX_BODY = 200;

    private static final Map<String, Long> LAST_SHOWN = new ConcurrentHashMap<>();
    private static final ExecutorService RUNNER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxyDesktopNotify");
        thread.setDaemon(true);
        return thread;
    });
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static volatile boolean broken;

    private DesktopNotifications() {
    }

    /**
     * Plays a sound (Windows) or shows {@code title}/{@code body} as an OS notification (macOS, Linux)
     * if the setting is on and the game window is in the background. {@code key} groups bursts (e.g. one per chat partner).
     */
    public static void notifyIfAway(String key, String title, String body) {
        if (broken || !ClientSettings.get(ClientSettings.Toggle.DESKTOP_NOTIFICATIONS)) return;
        if (Minecraft.getInstance().isWindowActive()) return;

        long now = System.currentTimeMillis();
        Long last = LAST_SHOWN.get(key);
        if (last != null && now - last < SAME_KEY_COOLDOWN_MS) return;
        LAST_SHOWN.put(key, now);

        if (WINDOWS) {
            playSound();
            return;
        }
        String safeTitle = clean(title, MAX_TITLE);
        String safeBody = clean(body, MAX_BODY);
        try {
            RUNNER.execute(() -> show(safeTitle, safeBody));
        } catch (RejectedExecutionException ignored) {
            // Shutting down.
        }
    }

    private static void playSound() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> ClientCompat.playUiSound(SoundEvents.NOTE_BLOCK_PLING, 1.5F, 0.6F));
    }

    /** One line, no control characters, bounded length. */
    private static String clean(String text, int max) {
        String value = text == null ? "" : text.replaceAll("\\p{Cntrl}+", " ").strip();
        return value.length() > max ? value.substring(0, max - 1) + "…" : value;
    }

    private static void show(String title, String body) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        ProcessBuilder builder;
        if (os.contains("mac")) {
            builder = new ProcessBuilder(List.of("osascript",
                    "-e", "on run argv",
                    "-e", "display notification (item 2 of argv) with title (item 1 of argv)",
                    "-e", "end run",
                    title, body));
        } else {
            builder = new ProcessBuilder(List.of("notify-send", "--app-name=CraftProxy", "--", title, body));
        }
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        try {
            Process process = builder.start();
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            } else if (process.exitValue() != 0) {
                System.out.println("[CraftProxy] Desktop notification failed (exit " + process.exitValue() + ")");
            }
        } catch (IOException e) {
            // Tool not installed (e.g. no notify-send): stop trying for this session.
            broken = true;
            System.out.println("[CraftProxy] Desktop notifications unavailable: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
