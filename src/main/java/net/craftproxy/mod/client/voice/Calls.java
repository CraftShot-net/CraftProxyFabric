package net.craftproxy.mod.client.voice;

import net.craftproxy.mod.client.chat.CallEvent;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.chat.ChatServices;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.gui.ChatToast;
import net.craftproxy.mod.client.utils.DesktopNotifications;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The player's call (at most one) and incoming rings. State changes run on the render thread;
 * {@link #tick} (every client tick) plays ring tones and times rings out.
 */
public final class Calls {
    /** Someone calling a chat of the player. */
    public record Ring(int key, boolean group, String chatName, int callerId, String callerName, String callerUuid, long since) {
        public String title() {
            return group && chatName != null ? chatName : callerName;
        }
    }

    private static final long RING_TIMEOUT_MS = 45_000;
    /** A direct call nobody answers ends after this long. */
    private static final long NO_ANSWER_MS = 45_000;

    private static CallSession session;
    private static int sessionKey = -1;
    private static String sessionTitle;
    private static boolean connecting;
    private static long startedAt;
    /** The local player started the call and rang the others; true until someone else is in it. */
    private static boolean outgoing;
    private static boolean everJoined;
    private static final Map<Integer, Ring> rings = new LinkedHashMap<>();
    private static long lastTone;
    private static String notice;
    private static long noticeAt;

    private Calls() {
    }

    // --- Queries for the UI ---

    public static CallSession session() {
        return session;
    }

    /** Conversation key of the current call, -1 when there is none. */
    public static int activeKey() {
        return session != null || connecting ? sessionKey : -1;
    }

    public static boolean inCall(int key) {
        return activeKey() == key && key >= 0;
    }

    public static boolean connecting() {
        return connecting;
    }

    public static String title() {
        return sessionTitle;
    }

    public static long startedAt() {
        return startedAt;
    }

    /** Ringing for the local player's own call: nobody else has joined yet. */
    public static boolean waitingForAnswer() {
        return outgoing && !everJoined;
    }

    public static Ring ring(int key) {
        return rings.get(key);
    }

    /** The newest ring, or {@code null}. */
    public static Ring latestRing() {
        Ring latest = null;
        for (Ring ring : rings.values()) latest = ring;
        return latest;
    }

    public static List<Ring> rings() {
        return new ArrayList<>(rings.values());
    }

    /** A short message about the last call that ended (declined, no answer, failed), for a few seconds. */
    public static String notice() {
        return notice != null && System.currentTimeMillis() - noticeAt < 6000 ? notice : null;
    }

    // --- Actions (render thread) ---

    /** Calls the chat {@code key}: joins its call and rings the other members. */
    public static void start(int key, String title) {
        join(key, title, true);
    }

    public static void accept(int key) {
        Ring ring = rings.remove(key);
        join(key, ring != null ? ring.title() : title(key), false);
    }

    public static void decline(int key) {
        Ring ring = rings.remove(key);
        if (ring != null && !ring.group()) ChatServices.get().callSignal(key, "decline");
    }

    public static void hangUp() {
        if (session == null && !connecting) return;
        if (waitingForAnswer()) {
            ChatServices.get().callSignal(sessionKey, "cancel");
            end(null, false);
        } else {
            end(null);
        }
    }

    public static void toggleMute() {
        if (session == null) return;
        session.setMuted(!session.muted());
        overlay(session.muted() ? "craftproxy.call.muted" : "craftproxy.call.unmuted");
    }

    public static void toggleDeafen() {
        if (session == null) return;
        session.setDeafened(!session.deafened());
        overlay(session.deafened() ? "craftproxy.call.deafened" : "craftproxy.call.undeafened");
    }

    /** Short note above the hotbar, for hotkeys pressed while playing. */
    private static void overlay(String key) {
        if (net.craftproxy.mod.client.compat.ClientCompat.currentScreen() == null) {
            net.craftproxy.mod.client.compat.ClientCompat.overlay(net.minecraft.network.chat.Component.translatable(key));
        }
    }

    private static String title(int key) {
        String name = ChatServices.get().displayName(key);
        return name != null ? name : "?";
    }

    private static void join(int key, String title, boolean ring) {
        if (inCall(key)) return;
        if (session != null || connecting) end(null);
        rings.remove(key);
        sessionKey = key;
        sessionTitle = title;
        connecting = true;
        outgoing = ring;
        everJoined = false;
        startedAt = System.currentTimeMillis();
        lastTone = 0;
        ChatServices.get().joinCall(key, ring)
                .thenApplyAsync(grant -> {
                    try {
                        return CallSession.connect(grant, () -> ChatServices.get().joinCall(key, false));
                    } catch (java.io.IOException e) {
                        throw new java.util.concurrent.CompletionException(e);
                    }
                })
                .whenComplete((created, error) -> Minecraft.getInstance().execute(() -> {
                    if (!connecting || sessionKey != key) {
                        // Hung up while connecting.
                        if (created != null) created.close();
                        return;
                    }
                    connecting = false;
                    if (error != null) {
                        ChatSendException.Reason reason = ChatSendException.reasonOf(error);
                        end(I18n.get(reason == ChatSendException.Reason.FORBIDDEN ? "craftproxy.call.notice.forbidden"
                                : "craftproxy.call.notice.failed"));
                        return;
                    }
                    session = created;
                    created.onMembersChanged(() -> Minecraft.getInstance().execute(Calls::membersChanged));
                }));
    }

    private static Set<Integer> lastMembers = Set.of();

    private static void membersChanged() {
        if (session == null) return;
        Set<Integer> now = session.members();
        int me = session.myUserId();
        boolean joined = false, left = false;
        for (int id : now) if (id != me && !lastMembers.contains(id)) joined = true;
        for (int id : lastMembers) if (id != me && !now.contains(id)) left = true;
        if (joined) {
            everJoined = true;
            tone(1.4F, 0.5F);
        } else if (left) {
            tone(0.8F, 0.5F);
        }
        lastMembers = now;
        // A direct call ends when the other one hangs up.
        if (left && !isGroup(sessionKey) && now.size() <= 1) end(I18n.get("craftproxy.call.notice.ended"));
    }

    private static boolean isGroup(int key) {
        return net.craftproxy.mod.client.chat.ChatGroup.isGroupKey(key);
    }

    private static void end(String message) {
        end(message, true);
    }

    /**
     * Leaves the call. With {@code leave} CraftShot hears about it for the chat's call log ("Call ended · 3:12");
     * a cancelled or declined ring was already logged by its own signal.
     */
    private static void end(String message, boolean leave) {
        if (leave && sessionKey >= 0 && (session != null || connecting)) {
            ChatServices.get().callSignal(sessionKey, "leave");
        }
        if (session != null) session.close();
        session = null;
        connecting = false;
        sessionKey = -1;
        outgoing = false;
        lastMembers = Set.of();
        if (message != null) {
            notice = message;
            noticeAt = System.currentTimeMillis();
        }
    }

    /** Logout or account switch. */
    public static void reset() {
        Minecraft.getInstance().execute(() -> {
            end(null);
            rings.clear();
        });
    }

    // --- Events and ticking ---

    /** Rings, cancels and declines from CraftShot (any thread). */
    public static void onEvent(CallEvent event) {
        Minecraft.getInstance().execute(() -> {
            switch (event.type()) {
                case RING -> {
                    if (inCall(event.key())) return;
                    Ring ring = new Ring(event.key(), event.group(), event.chatName(), event.userId(), event.username(), event.uuid(),
                            System.currentTimeMillis());
                    rings.remove(event.key());
                    rings.put(event.key(), ring);
                    lastTone = 0;
                    String text = I18n.get("craftproxy.call.toast.incoming");
                    ChatToast.show(event.key(), ring.title(), event.username(), text);
                    DesktopNotifications.notifyIfAway("call:" + event.key(), ring.title(), text);
                }
                case CANCEL -> rings.remove(event.key());
                case DECLINE -> {
                    if (inCall(event.key()) && waitingForAnswer() && !isGroup(event.key())) {
                        end(I18n.get("craftproxy.call.notice.declined", event.username()), false);
                    }
                }
            }
        });
    }

    public static void tick() {
        long now = System.currentTimeMillis();
        rings.values().removeIf(ring -> now - ring.since() > RING_TIMEOUT_MS);
        if (session != null) {
            switch (session.state()) {
                case FAILED -> {
                    end(I18n.get("craftproxy.call.notice." + (session.failure() == null ? "failed" : session.failure())));
                    return;
                }
                case ENDED -> {
                    end(null);
                    return;
                }
                default -> {
                }
            }
        }
        if (waitingForAnswer() && session != null && !isGroup(sessionKey) && now - startedAt > NO_ANSWER_MS) {
            ChatServices.get().callSignal(sessionKey, "cancel");
            end(I18n.get("craftproxy.call.notice.no_answer"), false);
            return;
        }
        // Incoming: a bell every two seconds. Outgoing: a soft tone every three, while nobody answered.
        if (!rings.isEmpty() && now - lastTone > 2000) {
            lastTone = now;
            tone(1.0F, 0.8F);
        } else if (rings.isEmpty() && (session != null || connecting) && waitingForAnswer()
                && now - startedAt < NO_ANSWER_MS && now - lastTone > 3000) {
            lastTone = now;
            tone(0.7F, 0.35F);
        }
    }

    private static void tone(float pitch, float volume) {
        try {
            ClientCompat.playUiSound(SoundEvents.NOTE_BLOCK_BELL, pitch, volume);
        } catch (Throwable ignored) {
        }
    }

    /** Hang-up hotkey: answers the newest ring, otherwise leaves the current call. */
    public static void answerOrHangUp() {
        Ring ring = latestRing();
        if (ring != null) accept(ring.key());
        else hangUp();
    }

    /** For callers that only want to know whether anything call-related is going on. */
    public static boolean busy() {
        return session != null || connecting || !rings.isEmpty();
    }
}
