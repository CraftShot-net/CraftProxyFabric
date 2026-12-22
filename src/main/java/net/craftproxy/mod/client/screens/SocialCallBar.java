package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatGroup;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.voice.CallSession;
import net.craftproxy.mod.client.voice.Calls;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.craftproxy.mod.client.ui.layout.Text;


import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** Bar under the chat header while a call or ring is going on. */
final class SocialCallBar extends SocialPart {
    private static final int CALL_H = 30;
    private static final int BUTTON = 18;
    /** Head of a member with the ring around it. */
    private static final int HEAD = 20;

    /** Member under the mouse in the call bar: the mouse wheel changes their volume. */
    int hoverCallMember = -1;

    SocialCallBar(SocialScreen screen) {
        super(screen);
    }

    /** Name and UUID of a CraftShot user in the call: the player, a friend or a group member. */
    String[] callMember(int userId) {
        CallSession call = Calls.session();
        if (call != null && userId == call.myUserId()) return new String[]{minecraft.getUser().getName(), null};
        for (UserDto friend : screen.friends) {
            if (friend.id() == userId) return new String[]{friend.name(), friend.minecraft_uuid()};
        }
        for (ChatGroup group : chat().groups()) {
            for (ChatGroup.Member member : group.members()) {
                if (member.id() == userId) return new String[]{member.name(), member.uuid()};
            }
        }
        return new String[]{"?", null};
    }

    /** Round button of the call bar; {@code slash} strikes the icon through (muted, deafened). */
    private static Node roundButton(String key, Icon icon, int color, boolean slash, String tooltip, Runnable action) {
        Node face = custom(BUTTON, BUTTON, (u, x, y, w, h) -> {
            icon.drawCentered(u.g, x + w / 2, y + h / 2, 1, color == Theme.ACCENT ? Theme.TEXT_ON_ACCENT : Theme.TEXT_ON_COLOR);
            if (slash) Icon.SLASH.drawCentered(u.g, x + w / 2, y + h / 2, 1, Theme.DANGER_HOVER);
        });
        return row(face).background(color, BUTTON / 2).hover(key, Theme.mix(color, 0xFFFFFFFF, 0.15F)).tooltip(tooltip).onPress(action);
    }

    /**
     * The call bar above the messages: the call of this chat (members, time, mute, deafen, hang up),
     * a ring (accept, decline) or a call in another chat (open, hang up). {@code null} while there is none.
     */
    Node bar(int key, int width) {
        Calls.Ring ring = Calls.ring(key) != null ? Calls.ring(key) : Calls.latestRing();
        boolean elsewhere = Calls.activeKey() >= 0;
        String notice = Calls.notice();
        Node hangUp = roundButton("call:hangup", Icon.PHONE, Theme.DANGER, false, trs("call.hang_up"), Calls::hangUp);
        Box bar;
        int border = Theme.BORDER;
        if (Calls.inCall(key)) {
            bar = ongoingCall(width).add(hangUp);
            border = Theme.withAlpha(Theme.SUCCESS, 0x90);
        } else if (ring != null) {
            boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
            bar = row(member(ring.callerName(), ring.callerUuid(), blink ? Theme.ACCENT : 0, null),
                    text(ring.group() && ring.chatName() != null ? trs("call.incoming_group", ring.callerName(), ring.chatName())
                            : trs("call.incoming", ring.callerName())).grow(),
                    roundButton("call:accept", Icon.PHONE, Theme.SUCCESS, false, trs("call.accept"), () -> {
                        if (ring.key() != screen.selectedFriendId) screen.selectChat(ring.key(), ring.title());
                        Calls.accept(ring.key());
                    }),
                    roundButton("call:decline", Icon.CLOSE, Theme.DANGER, false, trs("call.decline"), () -> Calls.decline(ring.key())));
            border = Theme.withAlpha(Theme.ACCENT, 0xB0);
        } else if (elsewhere) {
            int activeKey = Calls.activeKey();
            bar = row(icon(Icon.PHONE, Theme.SUCCESS), text(trs("call.elsewhere", Calls.title())).secondary().grow(),
                    roundButton("call:open", Icon.CHAT, Theme.ACCENT, false, trs("call.open"), () -> screen.selectChat(activeKey, Calls.title())),
                    hangUp);
        } else if (notice != null) {
            bar = row(icon(Icon.PHONE, Theme.TEXT_MUTED), text(notice).muted().grow());
        } else {
            return null;
        }
        return bar.gap(Space.S).pad(Space.M, 0, Space.S + Space.XS, 0).minHeight(CALL_H).background(Theme.SURFACE, Space.RADIUS_M).border(border);
    }

    /** Heads of the members with a green ring while they speak, the state of the call, mute and deafen. */
    private Box ongoingCall(int width) {
        CallSession call = Calls.session();
        Box bar = row();
        if (call != null) {
            int room = (width - 170) / (HEAD + Space.S);
            call.members().stream().sorted().limit(Math.max(1, room)).forEach(id -> {
                String[] who = callMember(id);
                bar.add(member(who[0], who[1], call.speaking(id) ? Theme.SUCCESS : 0, () -> {
                    if (id == call.myUserId()) {
                        ui.tooltip(who[0]);
                        return;
                    }
                    hoverCallMember = id;
                    ui.tooltip(trs("call.member_volume", who[0], Math.round(call.volume(id) * 100)));
                }));
            });
        }
        Text status;
        if (Calls.connecting() || call == null || call.state() == CallSession.State.CONNECTING) {
            status = text(trs("call.connecting")).secondary();
        } else if (call.state() == CallSession.State.RECONNECTING) {
            status = text(trs("call.reconnecting")).color(Theme.WARNING);
        } else if (call.micError() != null) {
            status = text(trs("call.no_mic")).color(Theme.DANGER_HOVER);
        } else if (Calls.waitingForAnswer() && call.members().size() <= 1) {
            status = text(trs("call.ringing")).secondary();
        } else {
            String time = SocialVoice.formatDuration((int) (System.currentTimeMillis() - Calls.startedAt()));
            status = text(time + (call.pingMs() >= 0 ? "  ·  " + call.pingMs() + " ms" : "")).color(Theme.SUCCESS_HOVER);
        }
        bar.add(status.grow());
        if (call == null) return bar;
        return bar.add(roundButton("call:mute", Icon.MIC, call.muted() ? Theme.SURFACE_ACTIVE : Theme.BORDER_STRONG,
                        call.muted() || call.deafened(), trs(call.muted() ? "call.unmute" : "call.mute"), Calls::toggleMute))
                .add(roundButton("call:deafen", Icon.HEADPHONES, call.deafened() ? Theme.SURFACE_ACTIVE : Theme.BORDER_STRONG,
                        call.deafened(), trs(call.deafened() ? "call.undeafen" : "call.deafen"), Calls::toggleDeafen));
    }

    /** Head with a ring in {@code ringColor} (0: none); {@code onHover} runs while the mouse is over it. */
    private static Node member(String name, String uuid, int ringColor, Runnable onHover) {
        return custom(HEAD, HEAD, (u, x, y, w, h) -> {
            if (ringColor != 0) UiRender.roundRect(u.g, x, y, w, h, Space.RADIUS_M, ringColor);
            UiRender.head(u.g, skin(name, uuid), x + Space.XS, y + Space.XS, HEAD - Space.S, u.surface);
            if (onHover != null && u.hovered(x, y, w, h)) onHover.run();
        });
    }
}
