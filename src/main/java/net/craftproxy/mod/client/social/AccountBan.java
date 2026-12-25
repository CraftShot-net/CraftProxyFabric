package net.craftproxy.mod.client.social;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.screens.BanScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * A ban of the player's own account. CraftShot refuses every request of a banned player with 403 and says why;
 * the first request that works again means that the ban is over.
 */
public final class AccountBan {
    private static final Gson GSON = new Gson();
    private static final String ERROR = "Account banned";

    /** {@code reason}: null when CraftShot did not send one. {@code until}: null for a permanent or unknown end. */
    public record Ban(String reason, Instant until, boolean permanent) {
    }

    private record Answer(String error, Details ban) {
    }

    private record Details(String reason, String expires_at) {
    }

    private static volatile Ban current;
    /** The ban the player confirmed; asked again after every game start and for another ban. */
    private static volatile Ban acknowledged;
    private static Ban toldInChat;

    private AccountBan() {
    }

    /** The running ban, or {@code null}. */
    public static Ban current() {
        return current;
    }

    /** Looks at every answer to a request made with the player's CraftShot token. Any thread. */
    public static void onResponse(int status, String body) {
        if (status >= 200 && status < 300) {
            current = null;
        } else if (status == 403 && body != null && body.contains(ERROR)) {
            current = parse(body);
        }
    }

    private static Ban parse(String body) {
        Details details = null;
        try {
            Answer answer = GSON.fromJson(body, Answer.class);
            if (answer != null) details = answer.ban();
        } catch (JsonSyntaxException ignored) {
            // Still a ban, just without details
        }
        if (details == null) return new Ban(null, null, false);
        String reason = details.reason() == null || details.reason().isBlank() ? null : details.reason().trim();
        if (details.expires_at() == null) return new Ban(reason, null, true);
        try {
            return new Ban(reason, OffsetDateTime.parse(details.expires_at()).toInstant(), false);
        } catch (DateTimeParseException e) {
            return new Ban(reason, null, false);
        }
    }

    public static boolean isAcknowledged(Ban ban) {
        return ban == null || ban.equals(acknowledged);
    }

    public static void acknowledge(Ban ban) {
        acknowledged = ban;
    }

    /** Covers the title screen with the notice until the player confirms it; while playing it is a line in the chat. */
    public static void tick() {
        Ban ban = current;
        if (isAcknowledged(ban)) return;
        Screen screen = ClientCompat.currentScreen();
        if (screen instanceof TitleScreen) {
            ClientCompat.setScreen(new BanScreen(screen));
        } else if (!ban.equals(toldInChat) && Minecraft.getInstance().player != null) {
            toldInChat = ban;
            ClientCompat.chat(BanScreen.summary(ban).withStyle(ChatFormatting.RED));
        }
    }
}
