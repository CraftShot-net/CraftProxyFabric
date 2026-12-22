package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatMessage;
import net.craftproxy.mod.client.chat.ChatService;
import net.craftproxy.mod.client.chat.Emojis;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.EmojiPicker;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static net.craftproxy.mod.client.screens.SocialScreen.*;
import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/** What can be done with a message: edit, delete, react, report. */
final class SocialMessageActions extends SocialPart {
    /** Row of reaction chips under a bubble. */
    static final int REACTION_H = 14;

    /** Own message whose text is in the composer for editing; the draft it replaced waits in {@link #editDraft}. */
    ChatMessage editingMessage;
    String editDraft;
    boolean savingEdit;
    /** Emoji for the composer, or for reacting to {@link #reactingTo}. */
    final EmojiPicker emojiPicker = new EmojiPicker();

    SocialMessageActions(SocialScreen screen) {
        super(screen);
    }

    boolean canEdit(ChatMessage message) {
        return message != null && chat().supportsEditing() && message.outgoing() && !message.deleted()
                && !message.isCall() && message.state() == ChatMessage.State.SENT;
    }

    static ChatMessage findMessage(List<ChatMessage> history, String id) {
        if (id == null) return null;
        for (int i = history.size() - 1; i >= 0; i--) {
            if (history.get(i).id().equals(id)) return history.get(i);
        }
        return null;
    }

    /** Puts the text of an own message into the composer; Enter saves, Escape restores the draft. */
    void startEditing(ChatMessage message) {
        if (!canEdit(message) || message.hasVoice()) return;
        if (editingMessage == null) editDraft = screen.chatField.getValue();
        editingMessage = message;
        screen.chatField.setValue(message.text());
        screen.setFocused(screen.chatField.box);
    }

    void stopEditing() {
        if (editingMessage == null) return;
        editingMessage = null;
        screen.chatField.setValue(editDraft == null ? "" : editDraft);
        editDraft = null;
    }

    void saveEdit() {
        ChatMessage message = editingMessage;
        if (message == null || savingEdit) return;
        String text = screen.chatField.getValue().strip();
        if (text.isEmpty() && !message.hasImages()) {
            // Emptying a message means deleting it, but only after asking.
            confirmDelete(message);
            return;
        }
        if (text.equals(message.text().strip())) {
            stopEditing();
            return;
        }
        savingEdit = true;
        chat().edit(message, text).whenComplete((stored, error) -> minecraft.execute(() -> {
            savingEdit = false;
            if (error != null) {
                screen.showNotice(tr("notice.edit_failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            if (editingMessage != null && editingMessage.id().equals(message.id())) stopEditing();
        }));
    }

    void confirmDelete(ChatMessage message) {
        if (!canEdit(message)) return;
        screen.openDialog(new UiDialog(tr("chat.delete.title"), tr("chat.delete.message"), tr("chat.delete.confirm"), true,
                () -> chat().delete(message).whenComplete((ignored, error) -> minecraft.execute(() -> {
                    if (error != null) {
                        screen.showNotice(tr("notice.delete_failed"), Icon.CLOSE, Theme.DANGER);
                        return;
                    }
                    if (editingMessage != null && editingMessage.id().equals(message.id())) stopEditing();
                    if (message.id().equals(screen.selection.selMessageId)) screen.selection.clearTextSelection();
                }))));
    }

    /** Right-click menu of a message: copy (the selection, the whole text), and edit / delete for own messages. */
    void addMessageActions(ContextMenu menu, ChatMessage message, boolean withCopy) {
        String selection = screen.selection.selectedText(message);
        if (selection != null) {
            menu.add(trs("chat.copy_selection"), Icon.COPY, () -> screen.copyToClipboard(selection));
        }
        if (withCopy && !message.text().isBlank()) {
            menu.add(trs("chat.copy"), Icon.COPY, () -> screen.copyToClipboard(message.text()));
        }
        if (canReact(message)) {
            menu.add(trs("chat.react"), Icon.SMILE, () -> openReactionPicker(message, (int) screen.lastMouseX, (int) screen.lastMouseY));
        }
        if (canEdit(message)) {
            if (!message.hasVoice()) menu.add(trs("chat.edit"), Icon.PENCIL, () -> startEditing(message));
            menu.danger(trs("chat.delete"), Icon.TRASH, () -> confirmDelete(message));
        }
        if (!message.outgoing() && !message.deleted() && chat().supportsReports()) {
            menu.separator().danger(trs("report.message"), Icon.FLAG,
                    () -> openReportReasons(trs("report.message"), (int) screen.lastMouseX, (int) screen.lastMouseY,
                            reason -> chat().reportMessage(message, reason)));
        }
    }

    boolean canReact(ChatMessage message) {
        return message != null && chat().supportsReactions() && !message.deleted()
                && !message.isCall() && message.state() == ChatMessage.State.SENT;
    }

    int reactionRowH(ChatMessage message) {
        return message.reactions().isEmpty() ? 0 : REACTION_H;
    }

    void toggleComposerEmoji() {
        if (emojiPicker.isOpen() && !emojiPicker.isReactionMode()) {
            emojiPicker.close();
            return;
        }
        emojiPicker.open(screen.emojiButton.x + screen.emojiButton.w - EmojiPicker.WIDTH, screen.emojiButton.y - 3, screen.width, screen.height, false, emoji -> {
            screen.chatField.box.insertText(emoji);
            screen.setFocused(screen.chatField.box);
        });
    }

    void openReactionPicker(ChatMessage message, int x, int y) {
        emojiPicker.open(x, y - 2, screen.width, screen.height, true, emoji -> toggleReaction(message, emoji));
    }

    /** Adds the player's reaction, or takes it back when it is already there. */
    void toggleReaction(ChatMessage message, String emoji) {
        chat().react(message, emoji).exceptionally(error -> {
            minecraft.execute(() -> screen.showNotice(tr("notice.react_failed"), Icon.CLOSE, Theme.DANGER));
            return null;
        });
    }

    /** Chips under a bubble: emoji and count, the player's own highlighted; a click toggles, hover names who. */
    void drawReactions(Gfx g, ChatMessage message, int anchor, boolean out, int y, boolean inChat, int mx, int my) {
        int me = chat().myUserId();
        List<ChatMessage.Reaction> reactions = message.reactions();
        int[] widths = new int[reactions.size()];
        int total = 0;
        for (int i = 0; i < reactions.size(); i++) {
            ChatMessage.Reaction reaction = reactions.get(i);
            widths[i] = 5 + font.width(Emojis.component(reaction.emoji())) + 3
                    + font.width(String.valueOf(reaction.userIds().size())) + 5;
            total += widths[i] + (i > 0 ? 3 : 0);
        }
        int x = out ? anchor - total : anchor;
        for (int i = 0; i < reactions.size(); i++) {
            ChatMessage.Reaction reaction = reactions.get(i);
            boolean mine = reaction.by(me);
            int w = widths[i];
            boolean hovered = inChat && UiRender.inside(mx, my, x, y, w, REACTION_H - 2);
            float t = hover.update("react:" + message.id() + ":" + reaction.emoji(), hovered);
            int bg = mine ? Theme.mix(Theme.ACCENT_DIM, Theme.ACCENT, t * 0.4F) : Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t);
            UiRender.card(g, x, y, w, REACTION_H - 2, 4, bg, mine ? Theme.ACCENT : Theme.BORDER);
            UiRender.text(g, font, Emojis.component(reaction.emoji()), x + 5, y + 2, Theme.TEXT);
            int countX = x + 5 + font.width(Emojis.component(reaction.emoji())) + 3;
            UiRender.text(g, font, String.valueOf(reaction.userIds().size()), countX, y + 2,
                    mine ? Theme.TEXT : Theme.TEXT_SECONDARY);
            if (hovered && !reaction.usernames().isEmpty()) screen.showTooltip(String.join(", ", reaction.usernames()));
            if (canReact(message)) {
                String emoji = reaction.emoji();
                hits.add(x, y, w, REACTION_H - 2, () -> {
                    UiButton.playClick();
                    toggleReaction(message, emoji);
                });
            }
            x += w + 3;
        }
    }

    /** Second menu with the reasons; the report goes to CraftShot's moderators (Discord). */
    void openReportReasons(String title, int x, int y,
                                   java.util.function.Function<ChatService.ReportReason, CompletableFuture<Void>> send) {
        ContextMenu menu = new ContextMenu().header(title);
        for (ChatService.ReportReason reason : ChatService.ReportReason.values()) {
            menu.add(trs("report.reason." + reason.key()), Icon.FLAG, () -> send.apply(reason)
                    .whenComplete((ignored, error) -> minecraft.execute(() -> {
                        if (error == null) screen.showNotice(tr("notice.reported"), Icon.CHECK, Theme.SUCCESS);
                        else screen.showNotice(tr("notice.report_failed"), Icon.CLOSE, Theme.DANGER);
                    })));
        }
        screen.openContextMenu(menu, x, y);
    }

    void addReportPlayer(ContextMenu menu, String name) {
        if (!chat().supportsReports()) return;
        menu.danger(trs("report.player"), Icon.FLAG, () -> openReportReasons(trs("report.player_named", name),
                (int) screen.lastMouseX, (int) screen.lastMouseY, reason -> chat().reportPlayer(name, reason)));
    }

    /** Drops selection and edit mode when their message was deleted (here or on another device). */
    void validateMessageState(List<ChatMessage> history) {
        if (editingMessage != null) {
            ChatMessage current = findMessage(history, editingMessage.id());
            if (current != null && current.deleted()) stopEditing();
        }
        if (screen.selection.selMessageId != null) {
            ChatMessage current = findMessage(history, screen.selection.selMessageId);
            int length = current == null ? -1 : current.text().length();
            if (current == null || current.deleted() || Math.max(screen.selection.selAnchor, screen.selection.selFocus) > length) screen.selection.clearTextSelection();
        }
    }

    /** "Editing message · Esc to cancel" above the composer while an own message is edited. */
    Node editBar() {
        return row(icon(Icon.PENCIL, Theme.ACCENT_HOVER), text(trs("chat.editing")).secondary().grow(),
                button("edit:cancel", null, Icon.CLOSE, UiButton.Style.GHOST, false, trs("chat.cancel_edit"), 12, this::stopEditing))
                .gap(Space.S).pad(Space.S + Space.XS, Space.XS, Space.XS, Space.XS).background(Theme.SURFACE, Space.RADIUS_M).border(Theme.ACCENT_DIM);
    }
}
