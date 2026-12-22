package net.craftproxy.mod.client.voice;

import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.managers.FriendManager;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * In-game overlay while in a call, top left like Discord's: the members with their skin heads,
 * a green frame around whoever speaks, and a muted/deafened mark. Also shows an incoming ring.
 */
public final class CallOverlay {
    private static final int HEAD = 12;
    private static final int ROW = 16;

    private CallOverlay() {
    }

    /** Name and UUID of a CraftShot user: the player, a friend or a member of one of the player's groups. */
    public static String[] member(int userId) {
        CallSession call = Calls.session();
        Minecraft mc = Minecraft.getInstance();
        if (call != null && userId == call.myUserId()) return new String[]{mc.getUser().getName(), null};
        if (FriendManager.isInitialized()) {
            for (FriendManager.UserDto friend : FriendManager.getInstance().getCachedFriends()) {
                if (friend.id() == userId) return new String[]{friend.name(), friend.minecraft_uuid()};
            }
        }
        for (ChatGroup group : ChatServices.get().groups()) {
            for (ChatGroup.Member member : group.members()) {
                if (member.id() == userId) return new String[]{member.name(), member.uuid()};
            }
        }
        return new String[]{"?", null};
    }

    public static void draw(Gfx g) {
        if (!ClientSettings.get(ClientSettings.Toggle.CALL_OVERLAY)) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = UiFont.get();
        int x = 4;
        int y = 4;

        Calls.Ring ring = Calls.latestRing();
        if (ring != null) {
            String text = ring.group() && ring.chatName() != null
                    ? I18n.get("screen.craftproxy.social.call.incoming_group", ring.callerName(), ring.chatName())
                    : I18n.get("screen.craftproxy.social.call.incoming", ring.callerName());
            int w = HEAD + 6 + font.width(text) + 6;
            UiRender.roundRect(g, x, y, w, ROW + 2, 3, 0xB0000000);
            boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
            if (blink) UiRender.roundRect(g, x + 1, y + 1, HEAD + 4, HEAD + 4, 2, Theme.ACCENT);
            UiRender.head(g, SkinManager.getSkin(ring.callerName(), ring.callerUuid()).get().texture(), x + 3, y + 3, HEAD, 0xFF000000);
            g.text(font, text, x + HEAD + 8, y + 5, Theme.TEXT, false);
            y += ROW + 6;
        }

        CallSession call = Calls.session();
        if (call == null && !Calls.connecting()) return;

        // Title line: phone icon and chat name (or the connection state)
        String title = Calls.title() == null ? "" : Calls.title();
        String state = call == null || call.state() == CallSession.State.CONNECTING ? I18n.get("screen.craftproxy.social.call.connecting")
                : call.state() == CallSession.State.RECONNECTING ? I18n.get("screen.craftproxy.social.call.reconnecting")
                : Calls.waitingForAnswer() && call.members().size() <= 1 ? I18n.get("screen.craftproxy.social.call.ringing")
                : null;
        Icon.PHONE.draw(g, x + 2, y + 1, 1, state == null ? Theme.SUCCESS : Theme.WARNING);
        g.text(font, state == null ? title : title + " · " + state, x + 12, y, state == null ? Theme.TEXT_SECONDARY : Theme.WARNING, false);
        y += 11;
        if (call == null) return;

        List<Integer> ids = new ArrayList<>(call.members());
        if (ids.isEmpty()) ids.add(call.myUserId());
        ids.sort((a, b) -> a == call.myUserId() ? -1 : b == call.myUserId() ? 1 : Integer.compare(a, b));
        for (int id : ids) {
            String[] who = member(id);
            boolean me = id == call.myUserId();
            boolean speaking = call.speaking(id);
            String name = who[0];
            int w = HEAD + 6 + font.width(name) + 6 + (me && (call.muted() || call.deafened()) ? 12 : 0);
            UiRender.roundRect(g, x, y, w, ROW, 3, speaking ? 0xC0103020 : 0x90000000);
            if (speaking) UiRender.roundRect(g, x + 1, y + 1, HEAD + 2, HEAD + 2, 2, Theme.SUCCESS);
            UiRender.head(g, SkinManager.getSkin(name, who[1]).get().texture(), x + 2, y + 2, HEAD, 0xFF000000);
            g.text(font, name, x + HEAD + 6, y + 4, speaking ? 0xFFFFFFFF : Theme.TEXT_SECONDARY, false);
            if (me && (call.muted() || call.deafened())) {
                int ix = x + w - 11;
                Icon icon = call.deafened() ? Icon.HEADPHONES : Icon.MIC;
                icon.draw(g, ix, y + 4, 1, Theme.TEXT_MUTED);
                Icon.SLASH.draw(g, ix - 1, y + 4, 1, Theme.DANGER_HOVER);
            }
            y += ROW + 2;
        }
        if (call.micError() != null) {
            g.text(font, I18n.get("screen.craftproxy.social.call.no_mic"), x, y + 1, Theme.DANGER_HOVER, false);
        }
    }
}
