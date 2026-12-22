package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.voice.MicCapture;
import net.craftproxy.mod.client.voice.VoicePlayer;
import net.craftproxy.mod.client.voice.Wav;

import java.io.IOException;
import java.util.Locale;

import static net.craftproxy.mod.client.screens.SocialScreen.*;

/** Voice messages: recording one for the open chat, and the player inside of a bubble. */
final class SocialVoice extends SocialPart {
    /** Voice message player inside a bubble. */
    static final int VOICE_W = 130;
    static final int VOICE_H = 20;
    /** Shorter recordings are a slip of the mouse, not a message. */
    static final int MIN_VOICE_MS = 500;

    /** Voice message being recorded for the conversation {@link #recordingKey}. */
    MicCapture recording;
    int recordingKey = -1;

    SocialVoice(SocialScreen screen) {
        super(screen);
    }

    void startRecording() {
        if (!screen.hasChat() || recording != null || screen.images.uploading || !chat().supportsVoice()) return;
        VoicePlayer.stop();
        try {
            recording = MicCapture.start(chat().maxVoiceMs());
            recordingKey = screen.selectedFriendId;
        } catch (IOException e) {
            screen.showNotice(tr("notice.mic_unavailable"), Icon.MIC, Theme.DANGER);
        }
    }

    void cancelRecording() {
        if (recording == null) return;
        recording.close();
        recording = null;
    }

    /** Stops the recording and sends it to the conversation it was recorded for. */
    void finishRecording() {
        if (recording == null) return;
        short[] samples = recording.finish();
        recording = null;
        int key = recordingKey;
        int durationMs = (int) (samples.length * 1000L / MicCapture.SAMPLE_RATE);
        if (durationMs < MIN_VOICE_MS) {
            screen.showNotice(tr("notice.voice_too_short"), Icon.MIC, Theme.WARNING);
            return;
        }
        byte[] wav = Wav.encode(samples, MicCapture.SAMPLE_RATE);
        screen.images.uploading = true;
        screen.messages.scrollChatToBottom = true;
        chat().sendVoice(key, wav, durationMs).whenComplete((message, error) -> minecraft.execute(() -> {
            screen.images.uploading = false;
            if (error != null) {
                screen.messages.scrollChatToBottom = false;
                screen.images.showSendFailure(ChatSendException.reasonOf(error), true);
            }
        }));
    }

    static String formatDuration(int ms) {
        int seconds = Math.max(0, ms) / 1000;
        return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
    }

    /** Replaces the text field while recording: blinking dot, time, live level and a discard button. */
    void drawRecordingBar(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (!recording.running()) {
            // Reached the length limit: send what is there.
            finishRecording();
            return;
        }
        UiRender.card(g, x, y, w, h, 3, Theme.INPUT, Theme.withAlpha(Theme.DANGER, 0xA0));
        boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
        UiRender.roundRect(g, x + 7, y + h / 2 - 3, 6, 6, 3, blink ? Theme.DANGER : Theme.withAlpha(Theme.DANGER, 0x60));
        String time = formatDuration(recording.recordedMs()) + " / " + formatDuration(chat().maxVoiceMs());
        UiRender.text(g, font, time, x + 18, y + (h - 8) / 2, Theme.TEXT);
        int discardRight = x + w - 4;
        int discardX = screen.pane.barButton(g, "rec:discard", null, Icon.TRASH, Theme.DANGER_HOVER, discardRight, y + (h - 12) / 2, mx, my,
                trs("chat.voice.discard"), this::cancelRecording);
        // Level meter: a row of bars that light up with the input level.
        int meterX = x + 18 + font.width(time) + 8;
        int meterW = discardX - 6 - meterX;
        float level = recording == null ? 0.0F : (float) Math.sqrt(recording.level());
        int bars = Math.max(0, meterW / 4);
        for (int i = 0; i < bars; i++) {
            float t = (i + 0.5F) / bars;
            int bh = 2 + Math.round((h - 10) * (0.35F + 0.65F * (float) Math.abs(Math.sin(i * 1.7))));
            int by = y + (h - bh) / 2;
            int color = t <= level ? (t > 0.85F ? Theme.WARNING : Theme.SUCCESS) : Theme.BORDER_STRONG;
            UiRender.fill(g, meterX + i * 4, by, meterX + i * 4 + 2, by + bh, color);
        }
    }

    /** Play button, progress track and time of a voice message inside its bubble. */
    void drawVoice(Gfx g, ChatMessage message, int x, int y, int w, boolean out, boolean inChat, int mx, int my) {
        String url = message.voiceUrl();
        boolean playing = VoicePlayer.isPlaying(url);
        boolean loading = VoicePlayer.isLoading(url);
        boolean failed = VoicePlayer.failed(url);
        boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, VOICE_H);
        int bx = x + 4, by = y + 3;
        int buttonBg = out ? Theme.withAlpha(0xFFFFFFFF, hovered ? 0x55 : 0x33) : (hovered ? Theme.ACCENT_HOVER : Theme.ACCENT);
        UiRender.roundRect(g, bx, by, 14, 14, 7, buttonBg);
        Icon icon = loading ? Icon.MORE : playing ? Icon.PAUSE : Icon.PLAY;
        icon.drawCentered(g, bx + 7 + (icon == Icon.PLAY ? 1 : 0), by + 7, 1, out ? Theme.TEXT : Theme.TEXT_ON_ACCENT);

        String time = formatDuration(playing ? VoicePlayer.positionMs(url) : message.voiceMs());
        int timeW = font.width(time);
        int tx = bx + 19;
        int tw = x + w - 7 - timeW - 5 - tx;
        float progress = VoicePlayer.progress(url);
        int track = out ? Theme.withAlpha(0xFFFFFFFF, 0x50) : Theme.BORDER_STRONG;
        int fillColor = failed ? Theme.DANGER_HOVER : out ? Theme.TEXT : Theme.ACCENT_HOVER;
        int ty = y + VOICE_H / 2 - 1;
        UiRender.fill(g, tx, ty, tx + tw, ty + 2, track);
        int px = tx + Math.round(tw * progress);
        if (px > tx) UiRender.fill(g, tx, ty, px, ty + 2, fillColor);
        UiRender.roundRect(g, px - 2, ty - 2, 5, 6, 2, fillColor);
        UiRender.text(g, font, time, x + w - 7 - timeW, y + (VOICE_H - 8) / 2, out ? Theme.TEXT : Theme.TEXT_SECONDARY);

        if (hovered && failed) screen.showTooltip(trs("chat.voice.failed"));
        hits.add(x, y, w, VOICE_H, (cx, cy) -> {
            UiButton.playClick();
            VoicePlayer.toggle(url);
        }, (cx, cy) -> {
            ContextMenu menu = new ContextMenu();
            screen.actions.addMessageActions(menu, message, false);
            screen.openContextMenu(menu, cx, cy);
        });
    }
}
