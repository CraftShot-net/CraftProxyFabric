package net.craftproxy.mod.client.utils;

import com.sun.jna.Platform;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.managers.FriendManager;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The number of the Social button (unread messages, friend requests, world invites) as a red badge on
 * the game's taskbar button (Windows), like Discord does. Gone again as soon as nothing is open.
 * <p>
 * {@link TaskbarIcon} does the Windows part. All its calls stay on one thread.
 */
public final class TaskbarBadge {
    /** Width and height of the icon. */
    static final int SIZE = 32;
    private static final int BADGE_COLOR = 0xFFF23F43;

    private static final ScheduledExecutorService THREAD = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxyTaskbarBadge");
        thread.setDaemon(true);
        return thread;
    });

    private static boolean started;
    // Only touched on THREAD:
    private static Object window;
    private static int shown;
    private static boolean failed;
    private static boolean loggedFailure;

    private TaskbarBadge() {
    }

    /** Starts keeping the badge in sync with the unread count; safe to call more than once. */
    public static synchronized void start() {
        if (started || !Platform.isWindows()) return;
        started = true;
        THREAD.scheduleWithFixedDelay(TaskbarBadge::tick, 2, 2, TimeUnit.SECONDS);
    }

    private static void tick() {
        if (failed) return;
        try {
            int count = ClientSettings.get(ClientSettings.Toggle.TASKBAR_BADGE) ? pendingCount() : 0;
            Object current = TaskbarIcon.gameWindow();
            if (current == null) return;
            // A new window (e.g. after a fullscreen switch) starts without overlay.
            if (!current.equals(window)) {
                window = current;
                shown = 0;
            }
            if (count == shown) return;
            if (show(count)) {
                shown = count;
                System.out.println("[CraftProxy] Taskbar badge: " + count);
            } else if (!loggedFailure) {
                loggedFailure = true;
                System.out.println("[CraftProxy] Taskbar badge could not be set (count " + count + ")");
            }
        } catch (Throwable t) {
            failed = true;
            System.out.println("[CraftProxy] Taskbar badge disabled: " + t);
        }
    }

    /** Same sum as the badge on the Social button: friend requests, world invites and unread messages. */
    private static int pendingCount() {
        int count = ChatServices.get().unreadTotal();
        if (FriendManager.isInitialized()) {
            FriendManager manager = FriendManager.getInstance();
            count += manager.getCachedPendingRequests().size() + manager.getCachedWorldInvites().size();
        }
        return count;
    }

    /** Shows {@code count} on the taskbar button, or nothing for 0. Must run on {@link #THREAD}. */
    private static boolean show(int count) {
        if (count <= 0) return TaskbarIcon.show(null, null);
        return TaskbarIcon.show(pixels(count > 9 ? "9+" : String.valueOf(count)),
                count == 1 ? "1 new notification" : count + " new notifications");
    }

    // --- Icon ---

    private static final String[][] GLYPHS = {
            {"###", "#.#", "#.#", "#.#", "###"},
            {".#.", "##.", ".#.", ".#.", "###"},
            {"###", "..#", "###", "#..", "###"},
            {"###", "..#", ".##", "..#", "###"},
            {"#.#", "#.#", "###", "..#", "..#"},
            {"###", "#..", "###", "..#", "###"},
            {"###", "#..", "###", "#.#", "###"},
            {"###", "..#", "..#", ".#.", ".#."},
            {"###", "#.#", "###", "#.#", "###"},
            {"###", "#.#", "###", "..#", "###"},
    };
    private static final String[] PLUS = {"...", ".#.", "###", ".#.", "..."};

    /** Red, smoothly edged circle with white pixel digits, as 32-bit ARGB rows top to bottom. */
    static int[] pixels(String label) {
        int[] argb = new int[SIZE * SIZE];
        float r = SIZE / 2.0F;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int inside = 0;
                for (int sy = 0; sy < 4; sy++) {
                    for (int sx = 0; sx < 4; sx++) {
                        float dx = x + (sx + 0.5F) / 4 - r;
                        float dy = y + (sy + 0.5F) / 4 - r;
                        if (dx * dx + dy * dy <= r * r) inside++;
                    }
                }
                int alpha = inside * 255 / 16;
                argb[y * SIZE + x] = (alpha << 24) | (BADGE_COLOR & 0xFFFFFF);
            }
        }
        int scale = label.length() == 1 ? 4 : 3;
        int gap = 2;
        int width = label.length() * 3 * scale + (label.length() - 1) * gap;
        int left = (SIZE - width) / 2;
        int top = (SIZE - 5 * scale) / 2;
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            String[] glyph = c == '+' ? PLUS : GLYPHS[c - '0'];
            int gx = left + i * (3 * scale + gap);
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if (glyph[row].charAt(col) != '#') continue;
                    for (int py = 0; py < scale; py++) {
                        for (int px = 0; px < scale; px++) {
                            argb[(top + row * scale + py) * SIZE + gx + col * scale + px] = 0xFFFFFFFF;
                        }
                    }
                }
            }
        }
        return argb;
    }
}
