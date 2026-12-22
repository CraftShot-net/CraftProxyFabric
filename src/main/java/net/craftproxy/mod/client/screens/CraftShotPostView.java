package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Comment;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Post;
import net.craftproxy.mod.client.craftshot.CraftShotApi.User;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One post with its comments and a composer at the bottom. */
class CraftShotPostView extends CraftShotView {
    private static final int COMPOSER_H = 34;
    private static final int REPLY_BAR_H = 14;
    private static final int MENTION_ROW_H = 18;
    private static final Pattern MENTION_TAIL = Pattern.compile("(?:^|\\s)@([A-Za-z0-9_]{1,16})$");

    final String guid;
    private Post post;
    private boolean failed;
    private List<Comment> comments;
    private boolean commentsFailed;
    private Comment replyTo;

    // Mention suggestions for the word being typed
    private String mentionQuery;
    private List<User> mentions = List.of();
    private String mentionRequested;
    private long mentionChangedAt;
    private int mentionIndex;

    CraftShotPostView(CraftShotScreen s, String guid, Post known) {
        super(s);
        this.guid = guid;
        this.post = known;
    }

    @Override
    String title() {
        return CraftShotScreen.trs(post != null && post.isText() ? "post.title_text" : "post.title");
    }

    @Override
    void shown() {
        if (comments == null) refresh();
    }

    @Override
    void refresh() {
        failed = false;
        commentsFailed = false;
        CraftShotApi.post(guid).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) {
                if (post == null) failed = true;
                return;
            }
            post = s.canonical(result);
        }));
        loadComments();
    }

    private void loadComments() {
        CraftShotApi.comments(guid).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) {
                commentsFailed = true;
                return;
            }
            comments = result;
        }));
    }

    @Override
    void draw(Gfx g, int x, int y, int w, int h, int mx, int my) {
        if (post == null) {
            if (failed) s.drawEmpty(g, CraftShotScreen.trs("error.gone"), x, y + h / 2 - 5, w);
            else UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
            return;
        }
        int composerH = COMPOSER_H + (replyTo != null ? REPLY_BAR_H : 0);
        int listH = h - composerH;
        scroll.setBounds(x, y, w, listH);
        int pad = 10;
        int innerW = Math.min(w - pad * 2, 560);
        int ix = x + (w - innerW) / 2;

        int content = measure(innerW);
        scroll.setContentHeight(content);
        scroll.update();
        scroll.begin(g);
        s.hits.clip(x, y, w, listH);
        int cy = y - scroll.offset();
        drawPost(g, ix, cy, innerW, listH, mx, my);
        s.hits.clip(x, y, w, h);
        scroll.end(g, mx, my);

        drawComposer(g, x, y + listH, w, composerH, mx, my);
    }

    private int imageBoxHeight(int w) {
        if (post.images().isEmpty()) return 0;
        CraftShotApi.Image image = post.images().get(s.galleryIndex(post));
        int iw = image.pixelWidth(), ih = image.pixelHeight();
        if (iw <= 0 || ih <= 0) {
            // Older uploads come without a size: take it from the image once it has loaded
            int[] known = s.loadedSize(image);
            if (known != null) {
                iw = known[0];
                ih = known[1];
            }
        }
        int natural = iw > 0 && ih > 0 ? Math.round(w * ih / (float) iw) : w * 9 / 16;
        return Math.max(80, Math.min(natural, Math.max(160, s.bodyH - 60)));
    }

    private int measure(int w) {
        int h = 4 + 30;
        List<CraftShotText.Line> lines = CraftShotText.layout(s.font(), post.text, w);
        if (!lines.isEmpty()) h += lines.size() * CraftShotText.LINE_H + 6;
        if (post.voice) h += 22;
        h += imageBoxHeight(w);
        h += 22 + 8 + 14;
        if (comments != null) {
            for (Comment comment : comments) h += commentHeight(comment, w);
            if (comments.isEmpty()) h += 30;
        } else {
            h += 30;
        }
        return h + 10;
    }

    private int commentIndent(Comment comment) {
        return comment.parent_id() != null ? 22 : 0;
    }

    private int commentHeight(Comment comment, int w) {
        int textW = w - commentIndent(comment) - 26;
        return 14 + CraftShotText.layout(s.font(), comment.text(), textW).size() * CraftShotText.LINE_H + 16;
    }

    private void drawPost(Gfx g, int x, int y, int w, int viewH, int mx, int my) {
        int cy = y + 4;
        s.drawPostHeader(g, post, x - CraftShotScreen.CARD_PAD, cy, w + CraftShotScreen.CARD_PAD * 2, mx, my);
        cy += 30;
        List<CraftShotText.Line> lines = CraftShotText.layout(s.font(), post.text, w);
        if (!lines.isEmpty()) {
            cy += CraftShotText.draw(s, g, lines, x, cy, Theme.TEXT, 0, mx, my) + 6;
        }
        if (post.voice) cy += s.drawVoice(g, post, x, cy, mx, my);
        int ih = imageBoxHeight(w);
        if (ih > 0) {
            s.drawGallery(g, post, x, cy, w, ih, mx, my, true);
            UiRender.roundCorners(g, x, cy, w, ih, 4, Theme.WINDOW);
            cy += ih;
        }
        s.drawActions(g, post, x - CraftShotScreen.CARD_PAD, cy, w + CraftShotScreen.CARD_PAD * 2, mx, my);
        cy += 22;
        // The post itself (not its comments) counts for watch time, like a card in the feed
        s.trackVisible(post, y, cy - y, scroll.y, scroll.h);
        UiRender.divider(g, x, x + w, cy + 3, Theme.DIVIDER);
        cy += 8;
        String header = CraftShotScreen.trs("comments.title", post.comments);
        UiRender.text(g, s.font(), Component.literal(header).withStyle(st -> UiFont.bold(st)), x, cy, Theme.TEXT_SECONDARY);
        cy += 14;
        if (comments == null) {
            if (commentsFailed) s.drawEmpty(g, CraftShotScreen.trs("error.load"), x, cy + 8, w);
            else UiRender.spinner(g, x + w / 2, cy + 14, Theme.TEXT_MUTED);
            return;
        }
        if (comments.isEmpty()) {
            s.drawEmpty(g, CraftShotScreen.trs("comments.empty"), x, cy + 8, w);
            return;
        }
        int top = scroll.y, bottom = scroll.y + scroll.h;
        for (Comment comment : comments) {
            int ch = commentHeight(comment, w);
            if (cy + ch >= top && cy <= bottom) drawComment(g, comment, x, cy, w, mx, my);
            cy += ch;
        }
    }

    private void drawComment(Gfx g, Comment comment, int x, int y, int w, int mx, int my) {
        int indent = commentIndent(comment);
        int cx = x + indent;
        User author = comment.author();
        String name = author != null ? author.username() : "?";
        Identifier skin = author != null ? SkinManager.getSkin(name, author.uuid()).get().texture() : null;
        UiRender.head(g, skin, cx, y + 2, 18, Theme.WINDOW);
        s.hits.add(cx, y + 2, 18, 18, () -> s.openProfile(name));
        int tx = cx + 24;
        Component nameText = Component.literal(name).withStyle(st -> UiFont.bold(st));
        boolean nameHovered = UiRender.inside(mx, my, tx, y + 1, s.font().width(nameText), 10);
        UiRender.text(g, s.font(), nameText, tx, y + 2, nameHovered ? Theme.ACCENT_HOVER : Theme.TEXT);
        s.hits.add(tx, y + 1, s.font().width(nameText), 10, () -> s.openProfile(name));
        int metaX = tx + s.font().width(nameText) + 5;
        UiRender.text(g, s.font(), CraftShotScreen.ago(comment.created_at()), metaX, y + 2, Theme.TEXT_MUTED);

        List<CraftShotText.Line> lines = CraftShotText.layout(s.font(), comment.text(), w - indent - 26);
        int ty = y + 14;
        ty += CraftShotText.draw(s, g, lines, tx, ty, Theme.TEXT_SECONDARY, 0, mx, my);

        // Reply · more
        String reply = CraftShotScreen.trs("comments.reply");
        boolean replyHovered = UiRender.inside(mx, my, tx, ty + 2, s.font().width(reply), 10);
        UiRender.text(g, s.font(), reply, tx, ty + 3, replyHovered ? Theme.TEXT : Theme.TEXT_MUTED);
        s.hits.add(tx, ty + 2, s.font().width(reply), 10, () -> startReply(comment));
        int dots = tx + s.font().width(reply) + 8;
        boolean moreHovered = UiRender.inside(mx, my, dots, ty + 1, 14, 12);
        Icon.MORE.draw(g, dots + 2, ty + 4, 1, moreHovered ? Theme.TEXT : Theme.TEXT_MUTED);
        s.hits.add(dots, ty + 1, 14, 12, (px, py) -> commentMenu(comment, px, py), (px, py) -> commentMenu(comment, px, py));
    }

    private void commentMenu(Comment comment, int x, int y) {
        ContextMenu menu = new ContextMenu();
        String name = comment.author() != null ? comment.author().username() : null;
        menu.add(CraftShotScreen.trs("comments.reply"), Icon.REPLY, () -> startReply(comment));
        menu.add(net.minecraft.network.chat.Component.translatable("screen.craftproxy.social.menu.copy_text").getString(), Icon.COPY, () -> s.copy(comment.text()));
        if (name != null) menu.add(CraftShotScreen.trs("menu.profile", name), Icon.USER, () -> s.openProfile(name));
        if (comment.own() || post.own) {
            menu.separator();
            menu.danger(CraftShotScreen.trs("comments.delete"), Icon.TRASH, () -> s.dialog(new UiDialog(CraftShotScreen.tr("comments.delete_title"),
                    CraftShotScreen.tr("comments.delete_message"), CraftShotScreen.tr("comments.delete"), true,
                    () -> s.run("delcomment:" + comment.id(), () -> CraftShotApi.deleteComment(guid, comment.id()), ignored -> {
                        post.comments = Math.max(0, post.comments - 1);
                        loadComments();
                    }))));
        }
        if (!comment.own()) {
            if (!comment.own() && !post.own) menu.separator();
            menu.danger(CraftShotScreen.trs("menu.report"), Icon.FLAG, () -> s.report("comment", Integer.toString(comment.id()), CraftShotScreen.trs("report.comment")));
        }
        s.menu(menu, x, y);
    }

    private void startReply(Comment comment) {
        UiButton.playClick();
        replyTo = comment;
        String name = comment.author() != null ? comment.author().username() : null;
        String value = s.commentField.getValue();
        if (name != null && !value.startsWith("@" + name)) s.commentField.setValue("@" + name + " " + value);
        // setValue puts the cursor at the end
        s.commentField.setValue(s.commentField.getValue());
        s.setFocused(s.commentField.box);
    }

    // --- Composer ---

    private void drawComposer(Gfx g, int x, int y, int w, int h, int mx, int my) {
        UiRender.divider(g, x, x + w, y, Theme.DIVIDER);
        int cy = y + 1;
        if (replyTo != null) {
            String name = replyTo.author() != null ? replyTo.author().username() : "?";
            UiRender.text(g, s.font(), UiRender.ellipsize(s.font(), CraftShotScreen.trs("comments.replying", name), w - 40), x + 10, cy + 4, Theme.TEXT_MUTED);
            int cx = x + w - 18;
            boolean hovered = UiRender.inside(mx, my, cx, cy + 1, 12, 12);
            Icon.CLOSE.drawCentered(g, cx + 6, cy + 7, 1, hovered ? Theme.TEXT : Theme.TEXT_MUTED);
            s.hits.add(cx, cy + 1, 12, 12, () -> replyTo = null);
            cy += REPLY_BAR_H;
        }
        int fieldX = x + 8;
        int fieldW = w - 16 - 22 - 24;
        int fy = cy + 7;
        s.place(g, s.commentField, fieldX, fy, fieldW, 20, mx, my);

        int ex = fieldX + fieldW + 3;
        boolean emojiHovered = UiRender.inside(mx, my, ex, fy + 1, 18, 18);
        if (emojiHovered) UiRender.roundRect(g, ex, fy + 1, 18, 18, 3, Theme.SURFACE_HOVER);
        Icon.SMILE.drawCentered(g, ex + 9, fy + 10, 1, emojiHovered || s.emojiPicker.isOpen() ? Theme.TEXT : Theme.TEXT_MUTED);
        s.hits.add(ex, fy + 1, 18, 18, () -> {
            if (s.emojiPicker.isOpen()) {
                s.emojiPicker.close();
                return;
            }
            s.emojiPicker.open(ex + 9, fy, s.width, s.height, false, emoji -> {
                s.commentField.box.insertText(emoji);
                s.setFocused(s.commentField.box);
            });
        });

        boolean can = canSend();
        int sx = ex + 22;
        boolean sendHovered = can && UiRender.inside(mx, my, sx, fy, 22, 20);
        UiRender.roundRect(g, sx, fy, 22, 20, 4, can ? (sendHovered ? Theme.ACCENT_HOVER : Theme.ACCENT) : Theme.SURFACE);
        Icon.SEND.drawCentered(g, sx + 11, fy + 10, 1, can ? Theme.TEXT_ON_ACCENT : Theme.TEXT_MUTED);
        s.hits.add(sx, fy, 22, 20, this::send);

        updateMentions();
        drawMentions(g, fieldX, fy, fieldW, mx, my);
    }

    private boolean canSend() {
        return !s.commentField.getValue().isBlank() && !s.isBusy("comment:" + guid);
    }

    private void send() {
        if (!canSend()) return;
        String text = s.commentField.getValue().strip();
        Integer parent = replyTo != null ? (replyTo.parent_id() != null ? replyTo.parent_id() : replyTo.id()) : null;
        UiButton.playClick();
        s.run("comment:" + guid, () -> CraftShotApi.comment(guid, text, parent), comment -> {
            s.commentField.setValue("");
            replyTo = null;
            post.comments++;
            loadComments();
        });
    }

    private void updateMentions() {
        String value = s.commentField.isFocused() ? s.commentField.getValue() : "";
        Matcher matcher = MENTION_TAIL.matcher(value);
        String query = matcher.find() ? matcher.group(1) : null;
        if (query == null) {
            mentionQuery = null;
            mentions = List.of();
            return;
        }
        if (!query.equals(mentionQuery)) {
            mentionQuery = query;
            mentionChangedAt = System.currentTimeMillis();
            mentionIndex = 0;
        }
        if (!query.equals(mentionRequested) && System.currentTimeMillis() - mentionChangedAt > 200) {
            mentionRequested = query;
            CraftShotApi.mentions(query).whenComplete((result, error) -> Minecraft.getInstance().execute(() -> {
                if (error == null && query.equals(mentionQuery)) mentions = result;
            }));
        }
    }

    private void drawMentions(Gfx g, int x, int fieldY, int w, int mx, int my) {
        if (mentionQuery == null || mentions.isEmpty()) return;
        int count = Math.min(5, mentions.size());
        int pw = Math.min(180, w);
        int ph = count * MENTION_ROW_H + 4;
        int py = fieldY - ph - 3;
        UiRender.shadow(g, x, py, pw, ph, 4, 3);
        UiRender.card(g, x, py, pw, ph, 4, Theme.WINDOW, Theme.BORDER_STRONG);
        for (int i = 0; i < count; i++) {
            User user = mentions.get(i);
            int ry = py + 2 + i * MENTION_ROW_H;
            boolean hovered = UiRender.inside(mx, my, x + 2, ry, pw - 4, MENTION_ROW_H);
            if (hovered) mentionIndex = i;
            if (i == mentionIndex) UiRender.roundRect(g, x + 2, ry, pw - 4, MENTION_ROW_H, 3, Theme.SURFACE_HOVER);
            Identifier skin = SkinManager.getSkin(user.username(), user.uuid()).get().texture();
            UiRender.head(g, skin, x + 5, ry + 3, 12, Theme.WINDOW);
            UiRender.text(g, s.font(), user.username(), x + 22, ry + 5, Theme.TEXT);
            int index = i;
            s.hits.add(x + 2, ry, pw - 4, MENTION_ROW_H, () -> pickMention(index));
        }
    }

    private void pickMention(int index) {
        if (index < 0 || index >= mentions.size()) return;
        String value = s.commentField.getValue();
        Matcher matcher = MENTION_TAIL.matcher(value);
        if (!matcher.find()) return;
        s.commentField.setValue(value.substring(0, matcher.start(1)) + mentions.get(index).username() + " ");
        mentionQuery = null;
        mentions = List.of();
        s.setFocused(s.commentField.box);
    }

    @Override
    boolean key(int key) {
        boolean typing = s.commentField.isFocused();
        if (typing && mentionQuery != null && !mentions.isEmpty()) {
            int count = Math.min(5, mentions.size());
            if (key == InputConstants.KEY_DOWN) {
                mentionIndex = (mentionIndex + 1) % count;
                return true;
            }
            if (key == InputConstants.KEY_UP) {
                mentionIndex = (mentionIndex + count - 1) % count;
                return true;
            }
            if (key == InputConstants.KEY_TAB || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                pickMention(mentionIndex);
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE) {
                mentionQuery = null;
                mentions = List.of();
                return true;
            }
        }
        if (typing) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                send();
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE) {
                if (replyTo != null) {
                    replyTo = null;
                    return true;
                }
                s.setFocused(null);
                s.commentField.box.setFocused(false);
                return true;
            }
            return false;
        }
        if (post == null || key == InputConstants.KEY_ESCAPE || s.typing()) return false;
        if (key == InputConstants.KEY_LEFT) {
            s.stepGallery(post, -1);
            return true;
        }
        if (key == InputConstants.KEY_RIGHT) {
            s.stepGallery(post, 1);
            return true;
        }
        if (key == InputConstants.KEY_L) {
            s.toggleLike(post, false);
            return true;
        }
        return false;
    }

    List<Comment> comments() {
        return comments == null ? List.of() : new ArrayList<>(comments);
    }
}
