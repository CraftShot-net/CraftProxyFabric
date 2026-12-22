package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.chat.ChatAttachment;
import net.craftproxy.mod.client.chat.ChatSendException;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.FileDialogs;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.images.ChatImages;
import net.craftproxy.mod.client.images.ImageCodec;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ImageViewer;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static net.craftproxy.mod.client.screens.SocialScreen.*;

/** Images in chats: attaching them to the next message, and their previews and tiles. */
final class SocialImages extends SocialPart {
    static final int ATTACH_STRIP_H = 38;
    static final int ATTACH_TILE = 32;
    /** Largest single image preview in a message; several images become square tiles. */
    static final int THUMB_MAX_W = 150;
    static final int THUMB_MAX_H = 110;
    static final int TILE = 54;
    /** Files larger than this are not even read (the upload limit is far lower). */
    static final long MAX_IMAGE_FILE_BYTES = 64L * 1024 * 1024;

    // Images waiting for the next message, per conversation like the drafts.
    final Map<Integer, List<ChatAttachment>> pendingImages = new HashMap<>();
    int preparingImages;
    boolean uploading;
    ImageViewer viewer;

    SocialImages(SocialScreen screen) {
        super(screen);
    }

    void showSendFailure(ChatSendException.Reason reason, boolean upload) {
        Component text = switch (reason) {
            case TOO_LARGE -> tr("notice.image_too_large", maxImageMegabytes());
            case UNSUPPORTED -> tr("notice.image_unsupported");
            case RATE_LIMITED -> tr("notice.rate_limited");
            case FORBIDDEN -> tr("notice.message_forbidden");
            case FAILED -> tr(upload ? "notice.upload_failed" : "notice.message_failed");
        };
        screen.showNotice(text, Icon.CLOSE, Theme.DANGER);
    }

    int maxImageMegabytes() {
        return Math.max(1, chat().maxImageBytes() / (1024 * 1024));
    }

    /** Pending images of the open conversation (an empty, detached list when none is open). */
    List<ChatAttachment> pending() {
        if (screen.selectedFriendId < 0) return new ArrayList<>();
        return pendingImages.computeIfAbsent(screen.selectedFriendId, id -> new ArrayList<>());
    }

    boolean canAttachImages() {
        return chat().supportsImages() && screen.hasChat() && screen.groups.groupView == null && !uploading && screen.actions.editingMessage == null;
    }

    void pickImages() {
        if (!canAttachImages()) return;
        int friendId = screen.selectedFriendId;
        FileDialogs.openImages(trs("chat.attach.title"), trs("chat.attach.filter"), paths -> {
            if (!paths.isEmpty()) minecraft.execute(() -> addImageFiles(friendId, paths));
        });
    }

    void addImageFiles(int friendId, List<Path> paths) {
        addImages(friendId, CompletableFuture.supplyAsync(() -> {
            List<byte[]> files = new ArrayList<>();
            for (Path path : paths) {
                try {
                    if (!Files.isRegularFile(path)) continue;
                    if (Files.size(path) > MAX_IMAGE_FILE_BYTES) {
                        throw new ChatSendException(ChatSendException.Reason.TOO_LARGE, "File too large");
                    }
                    files.add(Files.readAllBytes(path));
                } catch (IOException e) {
                    System.out.println("[CraftProxy] Could not read " + path + ": " + e.getMessage());
                }
            }
            return files;
        }), null);
    }

    /** Result of turning raw image bytes into attachments off the render thread. */
    record Prepared(List<ChatAttachment> images, ChatSendException.Reason error) {
    }

    /**
     * Converts the raw images into upload-ready attachments in the background and adds them to the
     * conversation. When nothing came out and {@code fallbackText} is set, it is pasted instead.
     */
    void addImages(int friendId, CompletableFuture<List<byte[]>> source, String fallbackText) {
        int maxBytes = chat().maxImageBytes();
        preparingImages++;
        source.thenApply(raw -> {
            List<ChatAttachment> images = new ArrayList<>();
            ChatSendException.Reason error = null;
            for (byte[] data : raw) {
                try {
                    images.add(ImageCodec.prepareUpload(data, maxBytes));
                } catch (ChatSendException e) {
                    if (error == null) error = e.reason();
                }
            }
            return new Prepared(images, error);
        }).whenComplete((prepared, failure) -> minecraft.execute(() -> {
            preparingImages--;
            if (failure != null) {
                showSendFailure(ChatSendException.reasonOf(failure), true);
                return;
            }
            if (prepared.images().isEmpty() && prepared.error() == null) {
                if (fallbackText != null && !fallbackText.isEmpty() && friendId == screen.selectedFriendId) {
                    screen.chatField.box.insertText(fallbackText);
                }
                return;
            }
            List<ChatAttachment> list = pendingImages.computeIfAbsent(friendId, id -> new ArrayList<>());
            int room = Math.max(0, chat().maxImages() - list.size());
            list.addAll(prepared.images().subList(0, Math.min(room, prepared.images().size())));
            if (prepared.images().size() > room) {
                screen.showNotice(tr("notice.image_limit", chat().maxImages()), Icon.IMAGE, Theme.WARNING);
            } else if (prepared.error() != null) {
                showSendFailure(prepared.error(), true);
            }
            if (friendId == screen.selectedFriendId) screen.setFocused(screen.chatField.box);
        }));
    }

    void removePendingImage(ChatAttachment image) {
        pending().remove(image);
        ChatImages.forget(image.id());
    }

    void openViewer(List<String> urls, int index) {
        viewer = new ImageViewer(urls, index, screen::copyToClipboard, url -> ClientCompat.openLink(screen, url));
        screen.setFocused(null);
    }

    int guiScale() {
        return Math.max(1, (int) Math.ceil(minecraft.getWindow().getGuiScale()));
    }

    /** Pending images above the input: small tiles with a remove button, spinners while preparing. */
    void drawAttachmentStrip(Gfx g, List<ChatAttachment> attachments, int x, int y, int mx, int my) {
        int size = ATTACH_TILE;
        int tx = x;
        for (ChatAttachment attachment : List.copyOf(attachments)) {
            ChatImages.Handle handle = ChatImages.local(attachment.id(), attachment.data(), size * guiScale());
            boolean hovered = UiRender.inside(mx, my, tx, y, size, size);
            drawImageTile(g, handle, tx, y, size, size, Theme.WINDOW, false);
            UiRender.roundBorder(g, tx, y, size, size, 3, hovered ? Theme.BORDER_STRONG : Theme.BORDER);
            if (uploading) {
                UiRender.roundRect(g, tx, y, size, size, 3, 0x99000000);
                UiRender.spinner(g, tx + size / 2, y + size / 2, Theme.TEXT);
            } else {
                int rx = tx + size - 11;
                int ry = y + 1;
                boolean removeHovered = UiRender.inside(mx, my, rx, ry, 10, 10);
                UiRender.roundRect(g, rx, ry, 10, 10, 2, removeHovered ? Theme.DANGER : 0xCC0A0A0A);
                Icon.CLOSE.drawCentered(g, rx + 5, ry + 5, 1, Theme.TEXT);
                if (removeHovered) screen.showTooltip(trs("chat.attach.remove"));
                hits.add(rx, ry, 10, 10, () -> {
                    UiButton.playClick();
                    removePendingImage(attachment);
                });
            }
            tx += size + 4;
        }
        for (int i = 0; i < preparingImages; i++) {
            UiRender.card(g, tx, y, size, size, 3, Theme.SURFACE, Theme.BORDER);
            UiRender.spinner(g, tx + size / 2, y + size / 2, Theme.TEXT_SECONDARY);
            tx += size + 4;
        }
        int count = attachments.size();
        if (count > 0) {
            String info = trs(count == 1 ? "chat.attach.count.one" : "chat.attach.count", count);
            UiRender.text(g, font, info, tx + 4, y + size / 2 - 4, Theme.TEXT_MUTED);
        }
    }

    /** Image cropped into the box with rounded corners; placeholder while loading or when it failed. */
    void drawImageTile(Gfx g, ChatImages.Handle handle, int x, int y, int w, int h, int bg, boolean hovered) {
        if (handle.ready()) {
            UiRender.imageCover(g, handle.texture(), handle.width(), handle.height(), x, y, w, h);
            if (hovered) UiRender.fill(g, x, y, x + w, y + h, 0x22FFFFFF);
            UiRender.roundCorners(g, x, y, w, h, 3, bg);
            return;
        }
        UiRender.roundRect(g, x, y, w, h, 3, Theme.SURFACE);
        if (handle.status() == ChatImages.Status.FAILED) {
            Icon.IMAGE.drawCentered(g, x + w / 2, y + h / 2, w >= 40 ? 2 : 1, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, x + w / 2, y + h / 2, Theme.TEXT_MUTED);
        }
    }

    /** Size of the image block of a message: one fitted preview or a grid of square tiles. */
    record ImageBox(int w, int h, int columns, int tile) {
    }

    int thumbSide() {
        return Math.max(THUMB_MAX_W, THUMB_MAX_H) * guiScale();
    }

    ImageBox imageBox(List<String> urls, int maxW) {
        if (urls.isEmpty()) return null;
        if (urls.size() == 1) {
            // Only peek here: images are requested when they are actually drawn on screen.
            ChatImages.Handle handle = ChatImages.peek(urls.get(0), thumbSide());
            int boxW = Math.min(maxW, THUMB_MAX_W);
            if (handle == null || !handle.ready()) return new ImageBox(boxW, Math.min(THUMB_MAX_H, boxW * 3 / 4), 1, 0);
            float fit = Math.min(boxW / (float) handle.sourceWidth(), THUMB_MAX_H / (float) handle.sourceHeight());
            // Tiny images (emotes, icons) at most at twice their pixel size instead of blown up.
            fit = Math.min(fit, 2.0F / guiScale());
            return new ImageBox(Math.max(16, Math.round(handle.sourceWidth() * fit)),
                    Math.max(16, Math.round(handle.sourceHeight() * fit)), 1, 0);
        }
        int columns = Math.min(3, urls.size());
        int rows = (urls.size() + columns - 1) / columns;
        int tile = Math.min(TILE, (maxW - (columns - 1) * 2) / columns);
        return new ImageBox(columns * tile + (columns - 1) * 2, rows * tile + (rows - 1) * 2, columns, tile);
    }
}
