package net.craftproxy.mod.client.craftshot;

import net.craftproxy.mod.client.config.ClientSettings;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Watch time and views of in-game CraftShot, the same signals the website's tracker
 * ({@code resources/js/analyticsTracker.js}) sends for the feed ranking and the personal feed:
 * <ul>
 *     <li>{@code dwell} / {@code quick_scroll}: how long a post was at least half on screen (under 500 ms is a quick
 *     scroll), capped at 60 s per view; paused while the player is idle for 30 s or the game window is in the
 *     background, ended when the post leaves the screen or CraftShot closes;</li>
 *     <li>{@code detail_view}, {@code profile_view_from_post}, {@code share}: one each time.</li>
 * </ul>
 * Events are batched and sent every 5 seconds (or at 20), and when CraftShot closes. The privacy setting
 * "CraftShot usage data" turns it off: then nothing is measured or sent. Render thread only.
 */
public final class CraftShotTelemetry {
    private static final long IDLE_MS = 30_000L;
    private static final long MAX_DWELL_MS = 60_000L;
    private static final long QUICK_SCROLL_MS = 500L;
    private static final long FLUSH_MS = 5_000L;
    private static final int FLUSH_AT = 20;

    /** Watch time of one view: {@code since} is 0 while paused. */
    private static final class Timer {
        long total;
        long since;
    }

    private static final Map<String, Timer> timers = new HashMap<>();
    private static final Set<String> seenThisFrame = new HashSet<>();
    private static final List<CraftShotApi.Event> queue = new ArrayList<>();
    private static long lastActivity = System.currentTimeMillis();
    private static long lastFlush = System.currentTimeMillis();
    private static boolean paused;

    private CraftShotTelemetry() {
    }

    /** The player moved the mouse, scrolled, clicked or typed. */
    public static void activity() {
        lastActivity = System.currentTimeMillis();
    }

    /** The post is at least half on screen in this frame. */
    public static void seen(String guid) {
        if (guid != null && enabled()) seenThisFrame.add(guid);
    }

    /** After a frame was drawn: starts the posts that came on screen, ends the ones that left it. */
    public static void endFrame() {
        long now = System.currentTimeMillis();
        boolean pause = now - lastActivity > IDLE_MS || !Minecraft.getInstance().isWindowActive();
        if (pause != paused) {
            paused = pause;
            for (Timer timer : timers.values()) {
                if (pause && timer.since > 0) {
                    timer.total += now - timer.since;
                    timer.since = 0;
                } else if (!pause) {
                    timer.since = now;
                }
            }
        }
        if (!paused) {
            for (Iterator<Map.Entry<String, Timer>> it = timers.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<String, Timer> entry = it.next();
                if (!seenThisFrame.contains(entry.getKey())) {
                    finish(entry.getKey(), entry.getValue(), now);
                    it.remove();
                }
            }
            for (String guid : seenThisFrame) {
                timers.computeIfAbsent(guid, g -> {
                    Timer timer = new Timer();
                    timer.since = now;
                    return timer;
                });
            }
        }
        seenThisFrame.clear();
    }

    /** One-time event: {@code detail_view}, {@code profile_view_from_post} or {@code share}. */
    public static void event(String guid, String type) {
        if (guid == null) return;
        add(new CraftShotApi.Event(guid, type, 1));
    }

    /** Every tick while CraftShot is open: sends the queue every few seconds. */
    public static void tick() {
        if (!queue.isEmpty() && System.currentTimeMillis() - lastFlush >= FLUSH_MS) flush();
    }

    /** CraftShot closed: ends every view and sends what is left. */
    public static void stopAll() {
        long now = System.currentTimeMillis();
        timers.forEach((guid, timer) -> finish(guid, timer, now));
        timers.clear();
        seenThisFrame.clear();
        flush();
    }

    private static void finish(String guid, Timer timer, long now) {
        long total = timer.total + (timer.since > 0 ? now - timer.since : 0);
        if (total <= 0) return;
        long capped = Math.min(total, MAX_DWELL_MS);
        add(new CraftShotApi.Event(guid, capped < QUICK_SCROLL_MS ? "quick_scroll" : "dwell", capped));
    }

    private static boolean enabled() {
        return ClientSettings.get(ClientSettings.Toggle.CRAFTSHOT_TELEMETRY);
    }

    private static void add(CraftShotApi.Event event) {
        if (!enabled()) return;
        queue.add(event);
        if (queue.size() >= FLUSH_AT) flush();
    }

    private static void flush() {
        lastFlush = System.currentTimeMillis();
        if (queue.isEmpty()) return;
        List<CraftShotApi.Event> batch = new ArrayList<>(queue);
        queue.clear();
        // Turned off while events were waiting: they are dropped, not sent
        if (!enabled()) return;
        // Signed out (or the token is gone): nothing to attribute the events to
        if (!CraftShotApi.available()) return;
        // Like the website: a lost batch is not worth an error
        CraftShotApi.analytics(batch).exceptionally(error -> null);
    }
}
