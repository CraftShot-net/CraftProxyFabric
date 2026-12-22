package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.LinkPreviews;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;

import java.util.HashMap;
import java.util.Map;

import static net.craftproxy.mod.client.screens.SocialScreen.*;

/** Selecting message text with the mouse. */
final class SocialTextSelection extends SocialPart {
    /** Text selected with the mouse inside one message: [min(anchor, focus), max(anchor, focus)) of its text. */
    String selMessageId;
    int selAnchor;
    int selFocus;
    boolean selecting;
    /** Link under the mouse when the press started; opened on release unless the mouse dragged a selection. */
    String pressLink;
    String lastClickMessage;
    int lastClickOffset;
    long lastClickAt;
    int clickCount;
    /** Where the selectable text of each visible message was drawn this frame. */
    final Map<String, TextBox> textBoxes = new HashMap<>();

    SocialTextSelection(SocialScreen screen) {
        super(screen);
    }

    record TextBox(SocialMessages.ChatItem item, int bx, int y) {
        int top() {
            return y + item.textTop() + 4;
        }
    }

    void clearTextSelection() {
        selMessageId = null;
        selAnchor = selFocus = 0;
        selecting = false;
        pressLink = null;
    }

    /** The selected part of {@code message}, or {@code null} when nothing of it is selected. */
    String selectedText(ChatMessage message) {
        if (selMessageId == null || !selMessageId.equals(message.id()) || selAnchor == selFocus) return null;
        String text = message.text();
        int a = Math.min(selAnchor, selFocus), b = Math.max(selAnchor, selFocus);
        if (b > text.length()) return null;
        return text.substring(a, b);
    }

    /** Cursor position (offset between two characters) nearest to the mouse; above/below the text clamps to its ends. */
    int offsetAt(TextBox box, double mx, double my) {
        SocialMessages.ChatItem item = box.item();
        int[] starts = item.lineStarts(), ends = item.lineEnds();
        if (my < box.top()) return starts[0];
        int line = (int) ((my - box.top()) / 10);
        if (line >= starts.length) return ends[ends.length - 1];
        String text = item.message().text();
        double dx = mx - (box.bx() + 6);
        int s = starts[line], e = ends[line];
        if (dx <= 0) return s;
        int x = 0;
        for (int k = s; k < e; ) {
            int next = text.offsetByCodePoints(k, 1);
            int w = screen.messages.textWidth(text.substring(k, next));
            if (dx < x + w / 2.0) return k;
            x += w;
            k = next;
        }
        return e;
    }

    /** Index of the character under the mouse, or -1 when the mouse is not over text. */
    int charAt(TextBox box, double mx, double my) {
        SocialMessages.ChatItem item = box.item();
        if (my < box.top()) return -1;
        int line = (int) ((my - box.top()) / 10);
        if (line >= item.lineStarts().length) return -1;
        String text = item.message().text();
        double dx = mx - (box.bx() + 6);
        if (dx < 0) return -1;
        int x = 0;
        for (int k = item.lineStarts()[line]; k < item.lineEnds()[line]; ) {
            int next = text.offsetByCodePoints(k, 1);
            x += screen.messages.textWidth(text.substring(k, next));
            if (dx < x) return k;
            k = next;
        }
        return -1;
    }

    static String linkContaining(SocialMessages.ChatItem item, int index) {
        if (index < 0 || item.links() == null) return null;
        for (LinkPreviews.Link link : item.links()) {
            if (index >= link.start() && index < link.end()) return link.url();
        }
        return null;
    }

    String linkAt(TextBox box, double mx, double my) {
        return linkContaining(box.item(), charAt(box, mx, my));
    }

    TextBox textBoxAt(double mx, double my) {
        if (!screen.messages.chatScroll.contains(mx, my)) return null;
        for (TextBox box : textBoxes.values()) {
            SocialMessages.ChatItem item = box.item();
            int top = box.y() + item.textTop();
            if (UiRender.inside((int) mx, (int) my, box.bx(), top, item.bubbleW(), item.lineStarts().length * 10 + 8)) {
                return box;
            }
        }
        return null;
    }

    /** Mouse press on message text: starts a selection; a second click selects the word, a third the message. */
    boolean beginTextSelection(double mx, double my) {
        TextBox box = textBoxAt(mx, my);
        if (box == null) return false;
        ChatMessage message = box.item().message();
        String text = message.text();
        int offset = offsetAt(box, mx, my);
        long now = System.currentTimeMillis();
        boolean repeat = message.id().equals(lastClickMessage) && now - lastClickAt < 400
                && Math.abs(offset - lastClickOffset) <= 1;
        clickCount = repeat ? clickCount + 1 : 1;
        lastClickAt = now;
        lastClickMessage = message.id();
        lastClickOffset = offset;

        selMessageId = message.id();
        pressLink = null;
        if (clickCount == 2) {
            int start = offset, end = offset;
            int at = Math.min(offset, text.length() - 1);
            boolean word = at >= 0 && isWordChar(text.charAt(at));
            if (!word && offset > 0 && isWordChar(text.charAt(offset - 1))) {
                word = true;
            }
            if (word) {
                while (start > 0 && isWordChar(text.charAt(start - 1))) start--;
                while (end < text.length() && isWordChar(text.charAt(end))) end++;
            }
            selAnchor = start;
            selFocus = end;
            selecting = false;
        } else if (clickCount >= 3) {
            selAnchor = 0;
            selFocus = text.length();
            selecting = false;
        } else {
            selAnchor = selFocus = offset;
            selecting = true;
            pressLink = linkAt(box, mx, my);
        }
        return true;
    }

    static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '\'';
    }

    /** Highlight behind the selected part of each line. */
    void drawSelection(Gfx g, SocialMessages.ChatItem item, int bx, int y, boolean out) {
        if (selMessageId == null || !selMessageId.equals(item.message().id()) || selAnchor == selFocus) return;
        String text = item.message().text();
        int a = Math.min(selAnchor, selFocus), b = Math.max(selAnchor, selFocus);
        int color = out ? 0x66FFFFFF : Theme.withAlpha(Theme.ACCENT, 0x99);
        int ty = y + item.textTop() + 4;
        int[] starts = item.lineStarts(), ends = item.lineEnds();
        for (int i = 0; i < starts.length; i++, ty += 10) {
            int s = starts[i], e = ends[i];
            int from = Math.max(a, s), to = Math.min(b, e);
            // The hidden space or line break after a line counts as selected when the selection goes on.
            boolean continues = b > e && a <= e && i + 1 < starts.length;
            if (from >= to && !continues) continue;
            if (from > to) continue;
            int x0 = bx + 6 + screen.messages.textWidth(text.substring(s, from));
            int x1 = bx + 6 + screen.messages.textWidth(text.substring(s, to)) + (continues ? 3 : 0);
            UiRender.fill(g, x0, ty - 1, x1, ty + 9, color);
        }
    }
}
