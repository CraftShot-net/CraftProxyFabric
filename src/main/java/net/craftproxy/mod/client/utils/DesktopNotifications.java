package net.craftproxy.mod.client.utils;

import net.craftproxy.mod.client.config.ClientSettings;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Notifications of the operating system for the moments the game window is not focused
 * (tabbed out, minimized), so a message or invite is not missed. In-game toasts stay as they are.
 * <p>
 * Uses what every system ships with: a Windows toast through Windows PowerShell, {@code osascript}
 * on macOS and {@code notify-send} on Linux. Title and text only ever reach the command as
 * arguments or environment variables, never as part of a script, so no message can inject commands.
 */
public final class DesktopNotifications {
    /** Several messages from one sender in a row become one notification. */
    private static final long SAME_KEY_COOLDOWN_MS = 6000;
    private static final int MAX_TITLE = 64;
    private static final int MAX_BODY = 200;

    /** Toast for the "Windows PowerShell" app id, which every Windows 10/11 has registered. */
    private static final String WINDOWS_SCRIPT = String.join("\n",
            "$ErrorActionPreference = 'Stop'",
            "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null",
            "[Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] > $null",
            "$title = [Security.SecurityElement]::Escape($env:CRAFTPROXY_NOTIFY_TITLE)",
            "$body = [Security.SecurityElement]::Escape($env:CRAFTPROXY_NOTIFY_BODY)",
            "$xml = New-Object Windows.Data.Xml.Dom.XmlDocument",
            "$xml.LoadXml(\"<toast><visual><binding template='ToastGeneric'><text>$title</text><text>$body</text></binding></visual></toast>\")",
            "$app = '{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe'",
            "[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($app).Show([Windows.UI.Notifications.ToastNotification]::new($xml))");

    /** Base64 of UTF-16LE: the script's quotes would not survive Windows command line quoting. */
    private static final String ENCODED_WINDOWS_SCRIPT = Base64.getEncoder()
            .encodeToString(WINDOWS_SCRIPT.getBytes(StandardCharsets.UTF_16LE));

    private static final Map<String, Long> LAST_SHOWN = new ConcurrentHashMap<>();
    private static final ExecutorService RUNNER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxyDesktopNotify");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile boolean broken;

    private DesktopNotifications() {
    }

    /**
     * Shows {@code title}/{@code body} as an OS notification if the setting is on and the game
     * window is in the background. {@code key} groups bursts (e.g. one per chat partner).
     */
    public static void notifyIfAway(String key, String title, String body) {
        if (broken || !ClientSettings.get(ClientSettings.Toggle.DESKTOP_NOTIFICATIONS)) return;
        if (Minecraft.getInstance().isWindowActive()) return;

        long now = System.currentTimeMillis();
        Long last = LAST_SHOWN.get(key);
        if (last != null && now - last < SAME_KEY_COOLDOWN_MS) return;
        LAST_SHOWN.put(key, now);

        String safeTitle = clean(title, MAX_TITLE);
        String safeBody = clean(body, MAX_BODY);
        try {
            RUNNER.execute(() -> show(safeTitle, safeBody));
        } catch (RejectedExecutionException ignored) {
            // Shutting down.
        }
    }

    /** One line, no control characters, bounded length. */
    private static String clean(String text, int max) {
        String value = text == null ? "" : text.replaceAll("\\p{Cntrl}+", " ").strip();
        return value.length() > max ? value.substring(0, max - 1) + "…" : value;
    }

    private static void show(String title, String body) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        ProcessBuilder builder;
        if (os.contains("win")) {
            builder = new ProcessBuilder(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-EncodedCommand", ENCODED_WINDOWS_SCRIPT));
            builder.environment().put("CRAFTPROXY_NOTIFY_TITLE", title);
            builder.environment().put("CRAFTPROXY_NOTIFY_BODY", body);
        } else if (os.contains("mac")) {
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
