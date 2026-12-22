package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.Emojis;
import net.craftproxy.mod.client.chat.LinkPreviews;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.craftshot.CraftShotLinks;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.craftproxy.mod.client.ui.layout.Space;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** The messages of the open chat: layout, bubbles, link previews and scrolling. */
final class SocialMessages extends SocialPart {
    /** Sender name above the first bubble of a run in group chats. */
    static final int SENDER_H = 11;
    /** Link preview card under a message text. */
    static final int CARD_MAX_W = 220;
    static final int CARD_THUMB = 36;
    /** A call log entry in the chat. */
    static final int CALL_LINE_H = 14;
    static final long GROUP_WINDOW_MS = 3 * 60 * 1000L;
    static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    boolean scrollChatToBottom = true;
    int lastMessageCount = -1;
    int lastContentH = -1;
    /** Oldest message of the last chat layout and its position: older messages loaded above keep the view in place. */
    String anchorId;
    int anchorY;
    final ScrollArea chatScroll = new ScrollArea();

    SocialMessages(SocialScreen screen) {
        super(screen);
    }

    /** The messages of chat {@code key} between {@code messagesTop} and {@code messagesBottom}. */
    void draw(Gfx g, int px, int pw, int messagesTop, int messagesBottom, int key, String title, List<ChatMessage> history, int mx, int my) {
        // Capture the old position before new bounds or taller content change maxScroll().
        boolean wasAtBottom = chatScroll.isAtBottom();
        chatScroll.setBounds(px + 4, messagesTop, pw - 8, messagesBottom - messagesTop);
        List<ChatItem> items = layoutMessages(history, chatScroll.w - 16);
        int contentH = items.isEmpty() ? 0 : items.get(items.size() - 1).y() + items.get(items.size() - 1).h() + 10;
        chatScroll.setContentHeight(contentH);
        // Older messages came in above: stay on the message that was the oldest one so far.
        ChatItem oldest = null;
        for (ChatItem item : items) {
            if (item.day() == null) {
                oldest = item;
                break;
            }
        }
        if (oldest != null && anchorId != null && lastMessageCount >= 0 && !oldest.message().id().equals(anchorId)) {
            for (ChatItem item : items) {
                if (item.day() == null && item.message().id().equals(anchorId)) {
                    chatScroll.shift(item.y() - anchorY);
                    wasAtBottom = false;
                    break;
                }
            }
        }
        anchorId = oldest == null ? null : oldest.message().id();
        anchorY = oldest == null ? 0 : oldest.y();
        if (history.size() != lastMessageCount) {
            if (scrollChatToBottom || wasAtBottom || lastMessageCount < 0) {
                chatScroll.scrollToBottom(lastMessageCount < 0);
            }
            lastMessageCount = history.size();
            // Only consume the request once the new message is actually in the list.
            scrollChatToBottom = false;
        } else if (wasAtBottom && contentH != lastContentH) {
            // A loaded image changed the height of its message: stay glued to the newest message.
            chatScroll.scrollToBottom(true);
        }
        lastContentH = contentH;
        if (screen.search.jumpTo != null) {
            for (ChatItem item : items) {
                if (item.day() == null && item.message().id().equals(screen.search.jumpTo)) {
                    chatScroll.center(6 + item.y(), item.h());
                    screen.search.jumpTo = null;
                    scrollChatToBottom = false;
                    break;
                }
            }
        }
        chatScroll.update();
        // Scrolled up to the oldest loaded message: the page before it comes in.
        if (!history.isEmpty() && screen.search.jumpTo == null && chatScroll.offset() < 30 && chat().hasOlder(key)) chat().loadOlder(key);

        screen.selection.textBoxes.clear();
        if (history.isEmpty()) {
            emptyState(Icon.CHAT, trs("chat.empty.title"), trs("chat.empty.subtitle", title), null)
                    .draw(ui, px + Space.L, messagesTop, pw - Space.L * 2, messagesBottom - messagesTop);
        } else {
            chatScroll.begin(g);
            hits.clip(chatScroll.x, chatScroll.y, chatScroll.w, chatScroll.h);
            int left = chatScroll.x + 6;
            int right = chatScroll.x + chatScroll.w - 8;
            int baseY = chatScroll.y + 6 - chatScroll.offset();
            boolean inChat = chatScroll.contains(mx, my);
            for (ChatItem item : items) {
                int iy = baseY + item.y();
                if (iy + item.h() < chatScroll.y || iy > chatScroll.y + chatScroll.h) continue;
                if (item.day() != null) drawDaySeparator(g, item.day(), left, right, iy);
                else if (item.message().isCall()) drawCallLine(g, item.message(), left, right, iy);
                else drawBubble(g, item, left, right, iy, inChat, mx, my);
            }
            hits.clearClip();
            chatScroll.end(g, mx, my);
        }
    }

    /**
     * Lines of {@code text} as [start, end) offsets, wrapped at spaces to {@code maxW} pixels; words wider
     * than a line are broken anywhere. The space at a wrap and the line break itself belong to no line.
     */
    List<int[]> wrap(String text, int maxW) {
        List<int[]> lines = new ArrayList<>();
        int lineStart = 0;
        while (true) {
            int newline = text.indexOf('\n', lineStart);
            int paragraphEnd = newline < 0 ? text.length() : newline;
            int start = lineStart;
            if (start == paragraphEnd) lines.add(new int[]{start, start});
            while (start < paragraphEnd) {
                int end = start;
                int width = 0;
                while (end < paragraphEnd) {
                    int next = text.offsetByCodePoints(end, 1);
                    int w = textWidth(text.substring(end, next));
                    if (width + w > maxW && end > start) break;
                    width += w;
                    end = next;
                }
                if (end < paragraphEnd) {
                    int space = -1;
                    for (int i = end; i > start; i--) {
                        if (text.charAt(i) == ' ') {
                            space = i;
                            break;
                        }
                    }
                    if (space > start) {
                        lines.add(new int[]{start, space});
                        start = space + 1;
                        continue;
                    }
                }
                lines.add(new int[]{start, end});
                start = end;
            }
            if (newline < 0) break;
            lineStart = newline + 1;
        }
        return lines;
    }

    /** One wrapped line, with links underlined and tinted; same width as the plain substring. */
    static FormattedCharSequence lineText(String text, int start, int end, List<LinkPreviews.Link> links,
                                                  boolean outgoing) {
        int color = (outgoing ? 0xFFE5E5E5 : Theme.ACCENT_HOVER) & 0xFFFFFF;
        MutableComponent line = Component.empty();
        int pos = start;
        for (LinkPreviews.Link link : links) {
            int from = Math.max(link.start(), start), to = Math.min(link.end(), end);
            if (from >= to) continue;
            if (from > pos) line.append(Emojis.component(text.substring(pos, from)));
            line.append(Emojis.component(text.substring(from, to), Style.EMPTY.withUnderlined(true).withColor(color)));
            pos = to;
        }
        if (pos < end) line.append(Emojis.component(text.substring(pos, end)));
        return line.getVisualOrderText();
    }

    /** Width of message text as {@link #lineText} draws it, emoji included. */
    int textWidth(String text) {
        return font.width(Emojis.component(text));
    }

    /**
     * One row of the chat. Bubbles with images show them on top ({@code images} box), text below
     * starting at {@code textTop}; image-only messages have no bubble background.
     */
    record ChatItem(int y, int h, String day, ChatMessage message, List<FormattedCharSequence> lines,
                            int bubbleW, int bubbleH, int textTop, SocialImages.ImageBox images, boolean showMeta,
                            LinkPreviews.Preview preview, int cardTop, int cardW, int cardH,
                            int[] lineStarts, int[] lineEnds, List<LinkPreviews.Link> links, boolean showSender) {
    }

    /** Wrapped title and description of a link preview card. */
    record CardText(List<FormattedCharSequence> title, List<FormattedCharSequence> description) {
    }

    static LocalDate dateOf(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    List<ChatItem> layoutMessages(List<ChatMessage> history, int width) {
        List<ChatItem> items = new ArrayList<>();
        int maxBubble = Math.max(60, width * 72 / 100);
        int y = 0;
        LocalDate previousDay = null;
        ChatMessage previous = null;
        LocalDate today = LocalDate.now();
        for (int i = 0; i < history.size(); i++) {
            ChatMessage message = history.get(i);
            ChatMessage next = i + 1 < history.size() ? history.get(i + 1) : null;
            LocalDate day = dateOf(message.timestamp());
            if (!day.equals(previousDay)) {
                if (previous != null) y += 6;
                String label = day.equals(today) ? trs("chat.today")
                        : day.equals(today.minusDays(1)) ? trs("chat.yesterday")
                        : day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM));
                items.add(new ChatItem(y, 14, label, null, null, 0, 0, 0, null, false, null, 0, 0, 0, null, null, null, false));
                y += 18;
                previous = null;
                previousDay = day;
            }
            if (message.isCall()) {
                // The call log is a line in the middle of the chat, not a bubble.
                if (previous != null) y += 6;
                items.add(new ChatItem(y, CALL_LINE_H, null, message, List.of(), 0, 0, 0, null, false, null, 0, 0, 0,
                        null, null, null, false));
                y += CALL_LINE_H;
                previous = message;
                continue;
            }
            boolean grouped = previous != null && message.sameSender(previous)
                    && message.timestamp() - previous.timestamp() < GROUP_WINDOW_MS;
            if (previous != null) y += grouped ? 2 : 6;

            boolean hasText = !message.text().isBlank() || message.deleted();
            List<LinkPreviews.Link> links = message.deleted() ? List.of() : LinkPreviews.find(message.text());
            List<FormattedCharSequence> lines = new ArrayList<>();
            int[] lineStarts = null, lineEnds = null;
            if (message.deleted()) {
                lines.addAll(font.split(Component.literal(trs("chat.deleted")).withStyle(st -> st.withItalic(true)), maxBubble - 12));
            } else if (hasText) {
                // Own wrapping, so every line knows which part of the text it shows (needed for selecting).
                List<int[]> spans = wrap(message.text(), maxBubble - 12);
                lineStarts = new int[spans.size()];
                lineEnds = new int[spans.size()];
                for (int l = 0; l < spans.size(); l++) {
                    lineStarts[l] = spans.get(l)[0];
                    lineEnds[l] = spans.get(l)[1];
                    lines.add(lineText(message.text(), lineStarts[l], lineEnds[l], links, message.outgoing()));
                }
            }
            int textW = 0;
            for (FormattedCharSequence line : lines) textW = Math.max(textW, font.width(line));
            SocialImages.ImageBox images = screen.images.imageBox(message.images(), maxBubble - 6);
            int bubbleW;
            int bubbleH;
            int textTop = 0;
            if (message.hasVoice()) {
                bubbleW = Math.max(hasText ? textW + 12 : 0, Math.min(maxBubble, SocialVoice.VOICE_W));
                textTop = SocialVoice.VOICE_H - 4;
                bubbleH = hasText ? textTop + lines.size() * 10 + 6 : SocialVoice.VOICE_H;
            } else if (images == null) {
                bubbleW = textW + 12;
                bubbleH = lines.size() * 10 + 6;
            } else if (!hasText) {
                bubbleW = images.w();
                bubbleH = images.h();
            } else {
                textTop = images.h() + 2;
                bubbleW = Math.max(textW + 12, images.w() + 6);
                bubbleH = textTop + lines.size() * 10 + 6;
            }
            boolean lastOfGroup = next == null || !next.sameSender(message)
                    || next.timestamp() - message.timestamp() >= GROUP_WINDOW_MS
                    || !dateOf(next.timestamp()).equals(day);
            // The first link gets a preview card under the text, once CraftShot has loaded it.
            LinkPreviews.Preview preview = links.isEmpty() ? null : LinkPreviews.peek(links.get(0).url());
            int cardTop = 0, cardW = 0, cardH = 0;
            if (preview != null) {
                cardW = Math.min(maxBubble - 6, CARD_MAX_W);
                cardH = cardHeight(preview, cardW);
                cardTop = bubbleH - 3;
                bubbleW = Math.max(bubbleW, cardW + 6);
                bubbleH = cardTop + cardH + 3;
            }
            // "(edited)" sits in the meta line, so edited messages always get one.
            boolean showMeta = lastOfGroup || message.edited();
            // In group chats the first bubble of someone else's run says who wrote it.
            boolean showSender = !grouped && !message.outgoing() && message.inGroup() && message.senderName() != null;
            int h = bubbleH + screen.actions.reactionRowH(message) + (showMeta ? 11 : 0) + (showSender ? SENDER_H : 0);
            items.add(new ChatItem(y, h, null, message, lines, bubbleW, bubbleH, textTop, images, showMeta,
                    preview, cardTop, cardW, cardH, lineStarts, lineEnds, links, showSender));
            y += h;
            previous = message;
        }
        return items;
    }

    /** Small head and name of the sender above a bubble in a group chat. */
    void drawSenderLine(Gfx g, ChatMessage message, int left, int y) {
        String name = message.senderName();
        UiRender.head(g, SkinManager.getSkin(name, message.senderUuid()).get().texture(), left + 1, y, 8, Theme.WINDOW);
        UiRender.text(g, font, name, left + 12, y, senderColor(name));
        hits.add(left, y - 1, 12 + font.width(name), 10, (cx, cy) -> CraftShotScreen.openProfile(name), (cx, cy) -> screen.people.openPlayerMenu(name, cx, cy));
    }

    /** A steady color per name, so the members of a group are easy to tell apart. */
    static int senderColor(String name) {
        int[] palette = {0xFF8AB4FF, 0xFF7CE0A0, 0xFFFFC46B, 0xFFFF8FA3, 0xFFC79BFF, 0xFF6FD6E8, 0xFFFFA26B};
        return palette[Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), palette.length)];
    }

    void drawDaySeparator(Gfx g, String label, int left, int right, int y) {
        int cx = (left + right) / 2;
        int w = font.width(label) + 12;
        UiRender.divider(g, left + 4, cx - w / 2 - 6, y + 7, Theme.DIVIDER);
        UiRender.divider(g, cx + w / 2 + 6, right - 4, y + 7, Theme.DIVIDER);
        UiRender.roundRect(g, cx - w / 2, y + 1, w, 12, 3, Theme.SURFACE);
        UiRender.textCentered(g, font, label, cx, y + 3, Theme.TEXT_MUTED);
    }

    /** A call log entry: phone icon, "Call ended · 3:12" and the time, in a pill in the middle of the chat. */
    void drawCallLine(Gfx g, ChatMessage message, int left, int right, int y) {
        ChatMessage.CallEvent event = message.call().event();
        boolean bad = event == ChatMessage.CallEvent.MISSED || event == ChatMessage.CallEvent.DECLINED;
        int color = bad ? Theme.DANGER_HOVER : Theme.TEXT_SECONDARY;
        String time = Instant.ofEpochMilli(message.timestamp()).atZone(ZoneId.systemDefault()).format(TIME_FORMAT);
        int iconW = Icon.PHONE.width + 4;
        int timeW = font.width(time) + 6;
        String text = UiRender.ellipsize(font, message.callText(), Math.max(20, right - left - 24 - iconW - timeW));
        int w = 12 + iconW + font.width(text) + timeW;
        int x = (left + right - w) / 2;
        boolean found = screen.search.isSearchHit(message);
        UiRender.roundRect(g, x, y, w, CALL_LINE_H, 4, found ? Theme.withAlpha(Theme.WARNING, 0x50) : Theme.SURFACE);
        if (found && message.id().equals(screen.search.currentSearchHit())) UiRender.roundBorder(g, x - 1, y - 1, w + 2, CALL_LINE_H + 2, 5, Theme.WARNING);
        Icon.PHONE.draw(g, x + 6, y + (CALL_LINE_H - Icon.PHONE.height) / 2, 1, color);
        UiRender.text(g, font, text, x + 6 + iconW, y + 3, color);
        UiRender.text(g, font, time, x + w - timeW, y + 3, Theme.TEXT_MUTED);
    }

    void drawBubble(Gfx g, ChatItem item, int left, int right, int top, boolean inChat, int mx, int my) {
        ChatMessage message = item.message();
        if (item.showSender()) drawSenderLine(g, message, left, top);
        int y = item.showSender() ? top + SENDER_H : top;
        boolean out = message.outgoing();
        int bubbleH = item.bubbleH();
        int bx = out ? right - item.bubbleW() : left;
        int bg = message.state() == ChatMessage.State.FAILED ? Theme.withAlpha(Theme.DANGER, 0x80) : (out ? Theme.BUBBLE_OUT : Theme.BUBBLE_IN);
        boolean hasText = !item.lines().isEmpty();
        boolean deleted = message.deleted();
        boolean editing = screen.actions.editingMessage != null && screen.actions.editingMessage.id().equals(message.id());
        boolean hovered = inChat && !deleted && UiRender.inside(mx, my, bx, y, item.bubbleW(), bubbleH);
        if (editing) bg = Theme.mix(bg, 0xFFFFFFFF, 0.10F);
        if (deleted) UiRender.roundBorder(g, bx, y, item.bubbleW(), bubbleH, 5, Theme.BORDER_STRONG);
        else if (hasText || message.hasVoice()) UiRender.roundRect(g, bx, y, item.bubbleW(), bubbleH, 5, bg);
        SocialTextSelection.TextBox textBox = item.lineStarts() != null ? new SocialTextSelection.TextBox(item, bx, y) : null;
        if (textBox != null) screen.selection.textBoxes.put(message.id(), textBox);
        if (!deleted) {
            // Registered before the images, so clicks on an image still open the viewer. A left press on
            // the text never gets here: it starts a text selection first.
            hits.add(bx, y, item.bubbleW(), bubbleH, null, (cx, cy) -> {
                ContextMenu menu = new ContextMenu();
                String link = textBox == null ? null : screen.selection.linkAt(textBox, cx, cy);
                if (link != null) addLinkActions(menu, link, true);
                screen.actions.addMessageActions(menu, message, true);
                screen.openContextMenu(menu, cx, cy);
            });
        }
        // Edit, delete and react appear beside a message while the mouse is over it.
        boolean canReact = screen.actions.canReact(message);
        boolean ownActions = out && screen.actions.canEdit(message);
        boolean editable = ownActions && !message.hasVoice();
        int actionsW = (ownActions ? (editable ? 28 : 14) : 0) + (canReact ? 14 : 0);
        if (actionsW > 0 && screen.actions.editingMessage == null && inChat && !screen.actions.emojiPicker.isOpen()
                && UiRender.inside(mx, my, out ? bx - actionsW - 4 : bx, y, item.bubbleW() + actionsW + 4, bubbleH)) {
            int by = y + Math.min(2, Math.max(0, (bubbleH - 12) / 2));
            if (out) {
                int left2 = bx - 3;
                if (ownActions) {
                    left2 = screen.pane.barButton(g, "msg:delete", null, Icon.TRASH, Theme.DANGER_HOVER, left2, by, mx, my,
                            trs("chat.delete"), () -> screen.actions.confirmDelete(message));
                    if (editable) {
                        left2 = screen.pane.barButton(g, "msg:edit", null, Icon.PENCIL, Theme.TEXT_SECONDARY, left2 - 2, by, mx, my,
                                trs("chat.edit"), () -> screen.actions.startEditing(message));
                    }
                    left2 -= 2;
                }
                if (canReact) {
                    int rx = left2;
                    screen.pane.barButton(g, "msg:react", null, Icon.SMILE, Theme.TEXT_SECONDARY, rx, by, mx, my,
                            trs("chat.react"), () -> screen.actions.openReactionPicker(message, rx - 12, by));
                }
            } else if (canReact) {
                int rx = bx + item.bubbleW() + 3 + 12;
                screen.pane.barButton(g, "msg:react", null, Icon.SMILE, Theme.TEXT_SECONDARY, rx, by, mx, my,
                        trs("chat.react"), () -> screen.actions.openReactionPicker(message, rx - 12, by));
            }
        }
        if (item.images() != null) {
            // Inside a text bubble the images sit on the bubble color, alone on the window background.
            int ix = hasText ? (out ? bx + item.bubbleW() - 3 - item.images().w() : bx + 3) : bx;
            drawMessageImages(g, message, item.images(), ix, hasText ? y + 3 : y, hasText ? bg : Theme.WINDOW, inChat, mx, my);
        }
        if (message.hasVoice()) screen.voice.drawVoice(g, message, bx, y, item.bubbleW(), out, inChat, mx, my);
        screen.search.drawSearchMarks(g, item, bx, y);
        screen.selection.drawSelection(g, item, bx, y, out);
        int ty = y + item.textTop() + 4;
        for (FormattedCharSequence line : item.lines()) {
            UiRender.text(g, font, line, bx + 6, ty, deleted ? Theme.TEXT_MUTED : Theme.TEXT);
            ty += 10;
        }
        int reactH = screen.actions.reactionRowH(message);
        if (reactH > 0) screen.actions.drawReactions(g, message, out ? right : bx, out, y + bubbleH + 2, inChat, mx, my);
        if (item.showMeta()) {
            String meta = Instant.ofEpochMilli(message.timestamp()).atZone(ZoneId.systemDefault()).format(TIME_FORMAT);
            if (message.state() == ChatMessage.State.SENDING) meta = trs("chat.sending");
            else if (message.state() == ChatMessage.State.FAILED) meta = trs("chat.failed");
            else if (message.edited()) meta += " " + trs("chat.edited");
            int color = message.state() == ChatMessage.State.FAILED ? Theme.DANGER_HOVER : Theme.TEXT_MUTED;
            if (out) UiRender.textRight(g, font, meta, right - 2, y + bubbleH + reactH + 2, color);
            else UiRender.text(g, font, meta, bx + 2, y + bubbleH + reactH + 2, color);
        }
        if (hovered && textBox != null && !screen.selection.selecting) {
            String link = screen.selection.linkAt(textBox, mx, my);
            if (link != null) screen.showTooltip(link);
        }
        if (item.preview() != null) {
            drawLinkCard(g, item.preview(), bx + 3, y + item.cardTop(), item.cardW(), item.cardH(), out, bg, inChat, mx, my);
        }
        if (editing) UiRender.roundBorder(g, bx - 1, y - 1, item.bubbleW() + 2, bubbleH + 2, 6, Theme.ACCENT);
        else if (message.id().equals(screen.search.currentSearchHit())) UiRender.roundBorder(g, bx - 1, y - 1, item.bubbleW() + 2, bubbleH + 2, 6, Theme.WARNING);
    }

    /** CraftShot post links open the post in game, everything else in the browser after the vanilla confirmation. */
    void openLink(String url) {
        UiButton.playClick();
        String post = CraftShotLinks.postGuid(url);
        if (post != null) {
            CraftShotScreen.openPost(post);
            return;
        }
        ClientCompat.openLink(screen, url);
    }

    void addLinkActions(ContextMenu menu, String url, boolean more) {
        if (CraftShotLinks.postGuid(url) != null) {
            menu.add(trs("chat.link.open_post"), Icon.IMAGE, () -> openLink(url));
        }
        menu.add(trs("chat.link.open"), Icon.WORLD, () -> ClientCompat.openLink(screen, url))
                .add(trs("chat.link.copy"), Icon.COPY, () -> screen.copyToClipboard(url));
        if (more) menu.separator();
    }

    CardText cardText(LinkPreviews.Preview preview, int textW) {
        List<FormattedCharSequence> title = font.split(
                Component.literal(preview.title()).withStyle(st -> UiFont.bold(st)), textW);
        List<FormattedCharSequence> description = preview.description() == null ? List.of()
                : font.split(Component.literal(preview.description()), textW);
        return new CardText(title.subList(0, Math.min(2, title.size())),
                description.subList(0, Math.min(2, description.size())));
    }

    int cardTextWidth(LinkPreviews.Preview preview, int cardW) {
        return cardW - 10 - (preview.image() != null ? CARD_THUMB + 5 : 0);
    }

    int cardHeight(LinkPreviews.Preview preview, int cardW) {
        CardText text = cardText(preview, cardTextWidth(preview, cardW));
        int h = 5 + 10 + text.title().size() * 10 + text.description().size() * 10 + 4;
        return preview.image() != null ? Math.max(h, CARD_THUMB + 10) : h;
    }

    /** Site name, bold title, short description and the preview image; a click opens the link. */
    void drawLinkCard(Gfx g, LinkPreviews.Preview preview, int x, int y, int w, int h, boolean out, int bubbleBg,
                              boolean inChat, int mx, int my) {
        boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, h);
        int bg = Theme.mix(bubbleBg, out ? 0xFF000000 : 0xFFFFFFFF, hovered ? 0.16F : 0.08F);
        UiRender.roundRect(g, x, y, w, h, 3, bg);
        UiRender.fill(g, x, y + 2, x + 2, y + h - 2, out ? 0xFFE5E5E5 : Theme.ACCENT);

        int textW = cardTextWidth(preview, w);
        int tx = x + 6;
        int ty = y + 5;
        int muted = out ? 0xFFB5B5B5 : Theme.TEXT_MUTED;
        String domain = preview.domain() != null ? preview.domain() : preview.url();
        UiRender.text(g, font, UiRender.ellipsize(font, domain, textW), tx, ty, muted);
        ty += 10;
        CardText text = cardText(preview, textW);
        for (FormattedCharSequence line : text.title()) {
            UiRender.text(g, font, line, tx, ty, Theme.TEXT);
            ty += 10;
        }
        for (FormattedCharSequence line : text.description()) {
            UiRender.text(g, font, line, tx, ty, out ? 0xFFD0D0D0 : Theme.TEXT_SECONDARY);
            ty += 10;
        }
        if (preview.image() != null) {
            int ix = x + w - 5 - CARD_THUMB;
            screen.images.drawImageTile(g, ChatImages.remote(preview.image(), CARD_THUMB * screen.images.guiScale()), ix, y + 5, CARD_THUMB, CARD_THUMB, bg, false);
        }
        if (hovered) screen.showTooltip(preview.url());
        hits.add(x, y, w, h, (cx, cy) -> openLink(preview.url()), (cx, cy) -> {
            ContextMenu menu = new ContextMenu();
            addLinkActions(menu, preview.url(), false);
            screen.openContextMenu(menu, cx, cy);
        });
    }

    void drawMessageImages(Gfx g, ChatMessage message, SocialImages.ImageBox box, int x, int y, int bg,
                                   boolean inChat, int mx, int my) {
        List<String> urls = message.images();
        for (int i = 0; i < urls.size(); i++) {
            int tx = x, ty = y, tw = box.w(), th = box.h();
            if (urls.size() > 1) {
                tx = x + (i % box.columns()) * (box.tile() + 2);
                ty = y + (i / box.columns()) * (box.tile() + 2);
                tw = th = box.tile();
            }
            String url = urls.get(i);
            boolean hovered = inChat && UiRender.inside(mx, my, tx, ty, tw, th);
            screen.images.drawImageTile(g, ChatImages.remote(url, screen.images.thumbSide()), tx, ty, tw, th, bg, hovered);
            int index = i;
            hits.add(tx, ty, tw, th, (cx, cy) -> screen.images.openViewer(urls, index), (cx, cy) -> {
                ContextMenu menu = new ContextMenu()
                        .add(trs("image.view"), Icon.IMAGE, () -> screen.images.openViewer(urls, index))
                        .add(trs("image.copy_link"), Icon.COPY, () -> screen.copyToClipboard(url))
                        .add(trs("image.open"), Icon.WORLD, () -> ClientCompat.openLink(screen, url));
                screen.actions.addMessageActions(menu, message, true);
                screen.openContextMenu(menu, cx, cy);
            });
        }
    }
}
