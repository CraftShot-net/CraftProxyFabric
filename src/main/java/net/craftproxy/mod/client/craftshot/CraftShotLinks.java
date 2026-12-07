package net.craftproxy.mod.client.craftshot;

import net.craftproxy.mod.client.config.Endpoints;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises links to CraftShot posts ({@code craftshot.net/post/<guid>}, {@code craftshot.net/<name>/<guid>}),
 * so they open in game instead of the browser.
 */
public final class CraftShotLinks {
    private static final Pattern POST_PATH = Pattern.compile("^/(?:post|[A-Za-z0-9_~-]{1,40})/([A-Za-z0-9_-]{6,64})/?$");

    private CraftShotLinks() {
    }

    /** The post guid of a CraftShot post link, or {@code null} for any other link. */
    public static String postGuid(String url) {
        if (url == null) return null;
        try {
            URI uri = URI.create(url.strip());
            String host = uri.getHost();
            if (host == null || !isCraftShotHost(host.toLowerCase(Locale.ROOT))) return null;
            String path = uri.getPath() == null ? "" : uri.getPath();
            Matcher matcher = POST_PATH.matcher(path);
            if (!matcher.matches()) return null;
            String guid = matcher.group(1);
            // "/name/followers" and friends are profile pages, not posts
            return guid.contains("-") || guid.startsWith("tp_") || guid.startsWith("tr_") ? guid : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isCraftShotHost(String host) {
        String own = hostOf(Endpoints.craftShot());
        return host.equals("craftshot.net") || host.equals("www.craftshot.net") || (own != null && host.equals(own));
    }

    private static String hostOf(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** JPEG preview for the link card of an image post (text posts have none). */
    public static String previewImage(String guid) {
        return guid.startsWith("tp_") || guid.startsWith("tr_") ? null : Endpoints.craftShot() + "/thumb/640/" + guid + ".jpg";
    }

    public static String postUrl(String guid) {
        return Endpoints.craftShot() + "/post/" + guid;
    }

    public static String profileUrl(String username) {
        return Endpoints.craftShot() + "/" + username;
    }
}
