package net.craftproxy.mod.client.chat;

import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.utils.HttpUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Links in chat messages and their Open Graph previews.
 * <p>
 * Previews come from CraftShot's {@code /api/link-preview}, which fetches the page server-side
 * (so the player's IP never reaches the linked site) and proxies the preview image. Results are
 * cached for the session; {@link #peek} never blocks and starts the fetch on first use.
 */
public final class LinkPreviews {
    /** http(s) links and bare {@code www.} links, up to the next whitespace. */
    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+");
    /** Punctuation that usually ends the sentence around a link, not the link itself. */
    private static final String TRAILING = ".,;:!?'\")]}";
    private static final int MAX_CACHED = 300;

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService FETCHER = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "CraftProxyLinkPreview");
        thread.setDaemon(true);
        return thread;
    });

    /** Title is never empty; description, image and domain may be {@code null}. */
    public record Preview(String url, String domain, String title, String description, String image) {
    }

    /** A link inside a text: {@code [start, end)} in the text, {@code url} ready to open. */
    public record Link(int start, int end, String url) {
    }

    private record Entry(Preview preview, boolean done) {
    }

    private LinkPreviews() {
    }

    /** Every link in {@code text}, in order. */
    public static List<Link> find(String text) {
        List<Link> links = new ArrayList<>();
        if (text == null || text.isEmpty()) return links;
        Matcher matcher = URL.matcher(text);
        while (matcher.find()) {
            int start = matcher.start();
            int end = matcher.end();
            while (end > start && TRAILING.indexOf(text.charAt(end - 1)) >= 0) {
                // Keep a closing bracket that belongs to the link, e.g. a Wikipedia "(disambiguation)".
                char last = text.charAt(end - 1);
                if (last == ')' && count(text, start, end, '(') >= count(text, start, end, ')')) break;
                end--;
            }
            String raw = text.substring(start, end);
            if (raw.length() < 8) continue;
            String url = raw.regionMatches(true, 0, "www.", 0, 4) ? "https://" + raw : raw;
            links.add(new Link(start, end, url));
        }
        return links;
    }

    private static int count(String text, int from, int to, char c) {
        int n = 0;
        for (int i = from; i < to; i++) if (text.charAt(i) == c) n++;
        return n;
    }

    /** The preview of {@code url} once loaded, {@code null} while loading or when the page has none. */
    public static Preview peek(String url) {
        Entry entry = CACHE.get(url);
        if (entry != null) return entry.preview();
        if (CACHE.size() >= MAX_CACHED) CACHE.clear();
        if (CACHE.putIfAbsent(url, new Entry(null, false)) == null) {
            FETCHER.execute(() -> CACHE.put(url, new Entry(fetch(url), true)));
        }
        return null;
    }

    private static Preview fetch(String url) {
        try {
            HttpUtils.Response response = new HttpUtils(Endpoints.craftShot())
                    .get("/api/link-preview?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8));
            if (!response.isSuccessful()) return null;
            PreviewDto dto = response.as(PreviewDto.class);
            if (dto == null || dto.title() == null || dto.title().isBlank()) return null;
            String image = blankToNull(dto.image());
            // CraftShot's own preview images are WebP, which the mod cannot decode: use the JPEG variant
            String post = net.craftproxy.mod.client.craftshot.CraftShotLinks.postGuid(url);
            if (post != null) {
                String jpeg = net.craftproxy.mod.client.craftshot.CraftShotLinks.previewImage(post);
                if (jpeg != null) image = jpeg;
            }
            return new Preview(url, blankToNull(dto.domain()), dto.title().strip(),
                    blankToNull(dto.description()), image);
        } catch (Exception e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private record PreviewDto(String url, String domain, String title, String description, String image) {
    }
}
