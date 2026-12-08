package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.config.ClientSettings;
import net.craftproxy.mod.client.config.ClientSettings.Toggle;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles.Shot;
import net.craftproxy.mod.client.screenshots.ScreenshotTextures;
import net.craftproxy.mod.client.screenshots.ScreenshotUploads;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.ContextMenu;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.ui.ZoomView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-game screenshot manager: a gallery of {@code <gameDir>/screenshots}, a viewer with zoom and
 * pan, delete (to the system trash where possible), CraftShot upload and an editor
 * ({@link ScreenshotEditor}) for crop and drawing.
 * <p>
 * Gallery, viewer and editor are modes of this one screen, so all textures live in one
 * {@link ScreenshotTextures} that is released as soon as the screen is closed or replaced.
 */
public class ScreenshotsScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.screenshots.";
    private static final int GAP = 8;
    private static final int MIN_TILE_W = 112;
    private static final int INFO_H = 26;
    static final int VIEW_TOP = 30;
    static final int VIEW_BOTTOM = 40;
    static final int VIEW_SIDE = 34;
    private static final long POLL_MS = 1500L;
    /** Real screen pixels per image pixel: small images are not blown up more than this when fitted... */
    private static final float MAX_FIT_PIXELS = 2.0F;
    /** ...and zooming stops here. */
    private static final float MAX_ZOOM_PIXELS = 16.0F;

    /** Deleting, trashing and saving; one at a time, off the render thread. */
    static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxy-Screenshot-Files");
        thread.setDaemon(true);
        return thread;
    });

    private enum Mode {GALLERY, VIEWER, EDITOR}

    private final Screen parent;
    private Path pendingOpen;
    private ScreenshotTextures textures;
    private List<Shot> shots = List.of();
    private boolean loaded;
    private long folderStamp;
    private long lastPollMillis;
    private Mode mode = Mode.GALLERY;
    private int index;
    private boolean busy;
    /** Screenshots picked for one CraftShot post (a gallery when more than one), in the order picked. */
    private final List<Path> selected = new ArrayList<>();
    private UiTextField captionField;
    /** Text of the editor's text tool; a widget of this screen, so it survives resizes like the caption. */
    private UiTextField editorTextField;
    private UiButton postButton;
    private UiButton cancelSelectionButton;
    private boolean posting;
    /** Opened from CraftShot's "New post": a click picks, the selection bar is always there, and posting goes back. */
    private boolean pickMode;
    private static final int GALLERY_MAX = 10;
    private static final int SELECTION_BAR_H = 32;

    // --- Gallery ---
    private int wx, wy, ww, wh, headerBottom;
    private final ScrollArea scroll = new ScrollArea();
    private final Hits hits = new Hits();
    private final Anim.Group<String> hover = new Anim.Group<>();
    private UiButton closeButton;
    private UiButton refreshButton;
    private UiButton folderButton;
    private UiButton emptyFolderButton;

    // --- Viewer ---
    private final ZoomView view = new ZoomView();
    private Shot viewedShot;
    private boolean panning;
    private double lastMouseX, lastMouseY;
    private UiButton backButton;
    private UiButton previousButton;
    private UiButton nextButton;
    private UiButton editButton;
    private UiButton uploadButton;
    private UiButton shareButton;
    private UiButton copyLinkButton;
    private UiButton openLinkButton;
    private UiButton deleteButton;
    private final List<UiButton> toolbar = new ArrayList<>();

    private ScreenshotEditor editor;

    private ScreenshotsScreen(Screen parent, Path open) {
        super(tr("title"));
        // Opened from a chat link: the chat is gone by then, closing returns to the game.
        this.parent = parent instanceof ChatScreen ? null : parent;
        this.pendingOpen = open;
    }

    /** Opens the manager on top of {@code parent} (null: the game), showing {@code file} in the viewer if given. */
    public static void open(Screen parent, File file) {
        ClientCompat.setScreen(new ScreenshotsScreen(parent, file != null ? file.toPath() : null));
    }

    /** Opens the manager to pick screenshots for a CraftShot post; after posting, the post opens in CraftShot. */
    public static void openForPost(Screen parent) {
        ScreenshotsScreen screen = new ScreenshotsScreen(parent, null);
        screen.pickMode = true;
        ClientCompat.setScreen(screen);
    }

    private boolean selecting() {
        return pickMode || !selected.isEmpty();
    }

    static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    // =====================================================================================
    // Lifecycle
    // =====================================================================================

    @Override
    protected void init() {
        super.init();
        if (textures == null) textures = new ScreenshotTextures();
        if (!loaded) {
            reload();
            loaded = true;
            if (pendingOpen != null) {
                int found = indexOf(pendingOpen);
                if (found >= 0) openViewer(found);
                pendingOpen = null;
            }
        }

        ww = Math.min(760, this.width - 16);
        wh = this.height - 16;
        wx = (this.width - ww) / 2;
        wy = 8;
        headerBottom = wy + Theme.HEADER_HEIGHT;

        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, this::onClose).bounds(wx + ww - 24, wy + 6, 18, 18);
        refreshButton = UiButton.icon(Icon.RESET, UiButton.Style.GHOST, trs("refresh"), () -> {
            reload();
            showNotice(tr("notice.refreshed"), Icon.RESET, Theme.TEXT_SECONDARY);
        }).bounds(closeButton.x - 22, wy + 6, 18, 18);
        Component folderLabel = tr("open_folder");
        int folderW = UiButton.widthFor(this.font, folderLabel, Icon.FOLDER);
        folderButton = new UiButton(folderLabel, Icon.FOLDER, UiButton.Style.SECONDARY, ScreenshotFiles::openFolder)
                .bounds(refreshButton.x - 6 - folderW, wy + 6, folderW, 18);
        emptyFolderButton = new UiButton(folderLabel, Icon.FOLDER, UiButton.Style.PRIMARY, ScreenshotFiles::openFolder);

        String caption = captionField != null ? captionField.getValue() : "";
        captionField = new UiTextField(this.font, 500, tr("post.caption_hint"), Icon.PENCIL);
        captionField.setValue(caption);
        captionField.setVisible(false);
        this.addRenderableWidget(captionField.box);
        String editorText = editorTextField != null ? editorTextField.getValue() : "";
        editorTextField = new UiTextField(this.font, 200, tr("editor.text_placeholder"), Icon.TEXT);
        editorTextField.setValue(editorText);
        editorTextField.setVisible(false);
        this.addRenderableWidget(editorTextField.box);
        postButton = new UiButton(tr("post.button"), Icon.SEND, UiButton.Style.PRIMARY, this::postSelection)
                .enabledWhen(() -> !posting && !selected.isEmpty());
        cancelSelectionButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, trs("post.cancel"), this::clearSelection);

        backButton = new UiButton(tr("back"), Icon.CHEVRON_LEFT, UiButton.Style.GHOST, this::backToGallery);
        previousButton = UiButton.icon(Icon.CHEVRON_LEFT, UiButton.Style.SECONDARY, trs("previous"), () -> step(-1));
        nextButton = UiButton.icon(Icon.CHEVRON_RIGHT, UiButton.Style.SECONDARY, trs("next"), () -> step(1));
        editButton = new UiButton(tr("edit"), Icon.PENCIL, UiButton.Style.SECONDARY, () -> {
            Shot shot = current();
            if (shot != null) openEditor(shot);
        }).enabledWhen(() -> !busy);
        uploadButton = new UiButton(tr("upload"), Icon.UPLOAD, UiButton.Style.PRIMARY, this::uploadCurrent)
                .enabledWhen(() -> ClientSettings.get(Toggle.SCREENSHOT_UPLOAD))
                .tooltip(() -> ClientSettings.get(Toggle.SCREENSHOT_UPLOAD) ? trs("upload.tooltip") : trs("upload.disabled"));
        shareButton = new UiButton(tr("share"), Icon.SEND, UiButton.Style.SECONDARY, () -> {
            Shot shot = current();
            if (shot != null) SocialScreen.shareImage(shot.path());
        }).enabledWhen(() -> !busy).tooltip(() -> trs("share.tooltip"));
        copyLinkButton = new UiButton(tr("copy_link"), Icon.COPY, UiButton.Style.SECONDARY, () -> {
            String url = currentUrl();
            if (url != null) copyToClipboard(url);
        });
        openLinkButton = new UiButton(tr("open_link"), Icon.CAMERA, UiButton.Style.SECONDARY, () -> {
            String url = currentUrl();
            if (url != null) ScreenshotUploads.openPostInGame(url);
        });
        deleteButton = new UiButton(tr("delete"), Icon.TRASH, UiButton.Style.DANGER, () -> {
            Shot shot = current();
            if (shot != null) confirmDelete(shot);
        }).enabledWhen(() -> !busy);
    }

    @Override
    public void removed() {
        super.removed();
        // Also runs when another screen (e.g. a link confirmation) takes over; init() loads again on return.
        if (textures != null) {
            textures.close();
            textures = null;
        }
        if (editor != null) editor.releaseLayer();
    }

    @Override
    public void onClose() {
        ClientCompat.setScreen(parent);
    }

    // =====================================================================================
    // Files
    // =====================================================================================

    private void reload() {
        Path selected = current() != null ? current().path() : null;
        shots = ScreenshotFiles.list();
        folderStamp = folderStamp();
        lastPollMillis = System.currentTimeMillis();
        if (selected != null) {
            int found = indexOf(selected);
            if (found >= 0) index = found;
        }
        index = Math.max(0, Math.min(index, shots.size() - 1));
        if (shots.isEmpty() && mode == Mode.VIEWER) mode = Mode.GALLERY;
    }

    private static long folderStamp() {
        try {
            return Files.getLastModifiedTime(ScreenshotFiles.directory()).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** Picks up screenshots taken (or files removed) while the manager is open. */
    private void poll() {
        long now = System.currentTimeMillis();
        if (now - lastPollMillis < POLL_MS || busy) return;
        lastPollMillis = now;
        if (folderStamp() != folderStamp) reload();
    }

    private int indexOf(Path path) {
        for (int i = 0; i < shots.size(); i++) {
            Path candidate = shots.get(i).path();
            if (candidate.equals(path)) return i;
            try {
                if (Files.isSameFile(candidate, path)) return i;
            } catch (IOException ignored) {
            }
        }
        return -1;
    }

    private Shot current() {
        return index >= 0 && index < shots.size() ? shots.get(index) : null;
    }

    private String currentUrl() {
        Shot shot = current();
        return shot != null ? ScreenshotUploads.uploadedUrl(shot.path().toFile()) : null;
    }

    static int guiScale() {
        return Math.max(1, (int) Math.ceil(Minecraft.getInstance().getWindow().getGuiScale()));
    }

    // =====================================================================================
    // Actions
    // =====================================================================================

    private void openViewer(int i) {
        if (i < 0 || i >= shots.size()) return;
        index = i;
        mode = Mode.VIEWER;
        viewedShot = null;
    }

    private void backToGallery() {
        mode = Mode.GALLERY;
        panning = false;
        // Keep the shot that was viewed in sight.
        scrollToIndex = index;
    }

    private int scrollToIndex = -1;

    private void step(int delta) {
        if (shots.size() < 2) return;
        index = Math.floorMod(index + delta, shots.size());
        viewedShot = null;
    }

    private void openEditor(Shot shot) {
        editor = new ScreenshotEditor(this, shot);
        mode = Mode.EDITOR;
    }

    /** Called by the editor when it closes; {@code saved} is the written file or null. */
    void closeEditor(Path saved) {
        if (editor != null) editor.dispose();
        editor = null;
        mode = Mode.VIEWER;
        if (saved != null) {
            reload();
            int found = indexOf(saved);
            if (found >= 0) index = found;
        }
        viewedShot = null;
    }

    void forgetTextures(Shot shot) {
        if (textures != null) textures.forget(shot);
    }

    private void copyToClipboard(String text) {
        Minecraft.getInstance().keyboardHandler.setClipboard(text);
        showNotice(tr("notice.copied"), Icon.COPY, Theme.ACCENT);
    }

    private void uploadCurrent() {
        Shot shot = current();
        if (shot == null) return;
        File file = shot.path().toFile();
        boolean started = ScreenshotUploads.upload(file, url -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(url);
            if (ClientCompat.currentScreen() == this) showNotice(tr("notice.uploaded"), Icon.CHECK, Theme.SUCCESS);
        }, error -> {
            if (ClientCompat.currentScreen() == this) showNotice(error, Icon.CLOSE, Theme.DANGER);
        });
        if (started && ScreenshotUploads.isUploading(file)) {
            showNotice(tr("notice.uploading"), Icon.UPLOAD, Theme.ACCENT);
        }
    }

    // --- Posting to CraftShot (caption, galleries) ---

    private static boolean canPost() {
        return !ScreenshotUploads.craftShotModInstalled() && CraftShotApi.available() && ClientSettings.get(Toggle.SCREENSHOT_UPLOAD);
    }

    private void toggleSelected(Shot shot) {
        if (posting) return;
        if (!selected.remove(shot.path())) {
            if (selected.size() >= GALLERY_MAX) {
                showNotice(tr("post.full", GALLERY_MAX), Icon.INFO, Theme.WARNING);
                return;
            }
            selected.add(shot.path());
        }
    }

    private void clearSelection() {
        if (posting) return;
        if (pickMode && selected.isEmpty()) {
            // Nothing picked yet: the X leaves, back to CraftShot
            this.onClose();
            return;
        }
        selected.clear();
        captionField.setValue("");
    }

    private void drawSelectionBar(Gfx g, int x, int y, int w, int mx, int my) {
        int h = SELECTION_BAR_H - 6;
        UiRender.card(g, x, y, w, h, 4, Theme.SURFACE, Theme.BORDER_STRONG);
        String count = selected.isEmpty() ? trs("post.pick_hint")
                : trs(selected.size() == 1 ? "post.selected_one" : "post.selected", selected.size(), GALLERY_MAX);
        UiRender.text(g, this.font, count, x + 8, y + (h - 8) / 2, selected.isEmpty() ? Theme.TEXT_MUTED : Theme.TEXT);
        int fieldX = x + 14 + this.font.width(count);
        Component label = tr(posting ? "post.posting" : "post.button");
        int bw = UiButton.widthFor(this.font, label, Icon.SEND);
        postButton.setLabel(label);
        cancelSelectionButton.bounds(x + w - 22, y + (h - 18) / 2, 18, 18);
        postButton.bounds(cancelSelectionButton.x - 4 - bw, y + (h - 18) / 2, bw, 18);
        captionField.setBounds(fieldX, y + (h - 18) / 2, postButton.x - 6 - fieldX, 18);
        captionField.draw(g, mx, my);
        drawButton(g, postButton, mx, my);
        drawButton(g, cancelSelectionButton, mx, my);
    }

    /** Uploads the picked screenshots that are not on CraftShot yet, then makes them one post with the caption. */
    private void postSelection() {
        if (posting || selected.isEmpty()) return;
        posting = true;
        List<Path> files = new ArrayList<>(selected);
        String[] guids = new String[files.size()];
        int[] remaining = {files.size()};
        boolean[] failed = {false};
        showNotice(tr("notice.uploading"), Icon.UPLOAD, Theme.ACCENT);
        for (int i = 0; i < files.size(); i++) {
            int index = i;
            ScreenshotUploads.upload(files.get(i).toFile(), url -> {
                guids[index] = guidOf(url);
                if (--remaining[0] == 0) finishPost(guids, failed[0]);
            }, error -> {
                failed[0] = true;
                if (ClientCompat.currentScreen() == this) showNotice(error, Icon.CLOSE, Theme.DANGER);
                if (--remaining[0] == 0) finishPost(guids, true);
            });
        }
    }

    private static String guidOf(String url) {
        if (url == null) return null;
        String path = url.replaceFirst("[?#].*$", "").replaceFirst("/+$", "");
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private void finishPost(String[] guids, boolean failed) {
        if (failed) {
            posting = false;
            return;
        }
        List<String> list = new ArrayList<>();
        for (String guid : guids) if (guid != null && !guid.isBlank()) list.add(guid);
        String caption = captionField.getValue().strip();
        CraftShotApi.gallery(list, caption).whenComplete((post, error) -> Minecraft.getInstance().execute(() -> {
            posting = false;
            if (error != null) {
                if (ClientCompat.currentScreen() == this) showNotice(tr("post.failed"), Icon.CLOSE, Theme.DANGER);
                return;
            }
            selected.clear();
            captionField.setValue("");
            if (pickMode && post != null && post.guid != null && ClientCompat.currentScreen() == this) {
                // Picked from CraftShot: back there, on the new post
                CraftShotScreen.openPost(post.guid);
                return;
            }
            if (ClientCompat.currentScreen() == this) showNotice(tr("post.done"), Icon.CHECK, Theme.SUCCESS);
            if (post != null && post.url != null) Minecraft.getInstance().keyboardHandler.setClipboard(post.url);
        }));
    }

    private void confirmDelete(Shot shot) {
        boolean trash = ScreenshotFiles.trashSupported();
        openDialog(new UiDialog(tr("delete.title"),
                tr(trash ? "delete.trash_message" : "delete.permanent_message", shot.name()),
                tr(trash ? "delete.trash_confirm" : "delete.permanent_confirm"), true,
                () -> delete(shot, trash)));
    }

    private void delete(Shot shot, boolean trash) {
        busy = true;
        IO.execute(() -> {
            boolean ok = trash ? ScreenshotFiles.moveToTrash(shot.path()) : ScreenshotFiles.deletePermanently(shot.path());
            Minecraft.getInstance().execute(() -> {
                busy = false;
                if (ok) {
                    forgetTextures(shot);
                    reload();
                    showNotice(tr(trash ? "notice.trashed" : "notice.deleted", shot.name()), Icon.TRASH,
                            trash ? Theme.TEXT_SECONDARY : Theme.WARNING);
                } else if (trash) {
                    // Never fall back to deleting for good without asking.
                    openDialog(new UiDialog(tr("delete.trash_failed_title"),
                            tr("delete.trash_failed_message", shot.name()),
                            tr("delete.permanent_confirm"), true, () -> delete(shot, false)));
                } else {
                    showNotice(tr("notice.delete_failed"), Icon.CLOSE, Theme.DANGER);
                }
            });
        });
    }

    private void openContextMenu(int i, int mx, int my) {
        Shot shot = shots.get(i);
        ContextMenu menu = new ContextMenu().header(UiRender.ellipsize(this.font, shot.name(), 160))
                .add(trs("menu.view"), Icon.IMAGE, () -> openViewer(i))
                .add(trs("edit"), Icon.PENCIL, () -> {
                    index = i;
                    openEditor(shot);
                })
                .add(trs("share"), Icon.SEND, () -> SocialScreen.shareImage(shot.path()));
        if (canPost()) {
            boolean picked = selected.contains(shot.path());
            menu.add(trs(picked ? "post.unselect" : selected.isEmpty() ? "post.select" : "post.select_more"), Icon.CHECK,
                    picked || selected.size() < GALLERY_MAX, trs("post.full", GALLERY_MAX), () -> toggleSelected(shot));
        }
        if (!ScreenshotUploads.craftShotModInstalled()) {
            String url = ScreenshotUploads.uploadedUrl(shot.path().toFile());
            // Always listed, so it is clear where uploading lives; an uploaded shot says so instead of uploading twice.
            boolean uploadable = url == null && ClientSettings.get(Toggle.SCREENSHOT_UPLOAD);
            menu.add(trs("upload"), Icon.UPLOAD, uploadable, trs(url != null ? "upload.done" : "upload.disabled"), () -> {
                index = i;
                uploadCurrent();
            });
            if (url != null) {
                menu.add(trs("copy_link"), Icon.COPY, () -> copyToClipboard(url));
                menu.add(trs("open_link"), Icon.CAMERA, () -> ScreenshotUploads.openPostInGame(url));
                menu.add(trs("open_browser"), Icon.WORLD, () -> ScreenshotUploads.openPost(url));
            }
        }
        menu.separator().danger(trs("delete"), Icon.TRASH, () -> confirmDelete(shot));
        openContextMenu(menu, mx, my);
    }

    // =====================================================================================
    // Shared drawing (also used by the editor)
    // =====================================================================================

    Font font() {
        return this.font;
    }

    void tip(String text) {
        showTooltip(text);
    }

    void button(Gfx g, UiButton button, int mx, int my) {
        drawButton(g, button, mx, my);
    }

    void notice(Component text, Icon icon, int color) {
        showNotice(text, icon, color);
    }

    void dialog(UiDialog dialog) {
        openDialog(dialog);
    }

    UiTextField editorTextField() {
        return editorTextField;
    }

    /** Size of the source image once anything of it is loaded, else {@code null}. */
    int[] sourceSize(Shot shot, int areaW, int areaH) {
        ScreenshotTextures.Handle fit = textures.get(shot, Math.max(areaW, areaH) * guiScale());
        ScreenshotTextures.Handle any = fit.ready() ? fit : textures.anyReady(shot);
        return any != null ? new int[]{any.sourceWidth(), any.sourceHeight()} : null;
    }

    boolean loadFailed(Shot shot, int areaW, int areaH) {
        return textures.get(shot, Math.max(areaW, areaH) * guiScale()).status() == ScreenshotTextures.Status.FAILED;
    }

    /** Lays out {@code view} for the region of the shot (in source pixels) inside the area. */
    void layoutView(ZoomView view, int areaX, int areaY, int areaW, int areaH, float regionW, float regionH) {
        float gs = guiScale();
        view.layout(areaX, areaY, areaW, areaH, regionW, regionH, MAX_FIT_PIXELS / gs, MAX_ZOOM_PIXELS / gs);
    }

    /**
     * Draws the region ({@code rx}, {@code ry}, {@code rw} x {@code rh} source pixels) of the shot as
     * laid out in {@code view}, clipped to the area. Uses a texture scaled to the fitted size, a
     * full-size one once zoomed in far enough, and any smaller one (e.g. the thumbnail) while loading.
     */
    void drawShot(Gfx g, Shot shot, ZoomView view, int areaX, int areaY, int areaW, int areaH,
                  float rx, float ry, float rw, float rh, int sourceW, int sourceH) {
        int gs = guiScale();
        ScreenshotTextures.Handle fit = textures.get(shot, Math.max(areaW, areaH) * gs);
        ScreenshotTextures.Handle texture = fit.ready() ? fit : textures.anyReady(shot);
        int sourceMax = Math.max(sourceW, sourceH);
        float shownSide = sourceMax * view.scale() * gs;
        int fitSide = Math.max(fit.width(), fit.height());
        if (fit.ready() && shownSide > fitSide * 1.15F && fitSide < sourceMax) {
            ScreenshotTextures.Handle full = textures.get(shot, Math.min(ScreenshotTextures.MAX_SIDE, sourceMax));
            if (full.ready()) texture = full;
        }
        if (texture == null) return;

        float k = texture.width() / (float) sourceW;
        int x = Math.round(view.left());
        int y = Math.round(view.top());
        int w = Math.max(1, Math.round(view.width()));
        int h = Math.max(1, Math.round(view.height()));
        if (!view.isZoomed()) UiRender.shadow(g, x, y, w, h, 3, 4);
        g.enableScissor(areaX, areaY, areaX + areaW, areaY + areaH);
        g.blit(texture.texture(), x, y, rx * k, ry * k, w, h,
                Math.max(1, Math.round(rw * k)), Math.max(1, Math.round(rh * k)), texture.width(), texture.height());
        g.disableScissor();
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    @Override
    protected int noticeY() {
        return mode == Mode.GALLERY ? this.height - 26 : this.height - VIEW_BOTTOM - 16;
    }

    @Override
    protected void drawBackdrop(Gfx g, int mx, int my) {
        poll();
        hits.clear();
        if (mode != Mode.GALLERY && ClientCompat.isVisible(captionField.box)) captionField.setVisible(false);
        if (mode != Mode.EDITOR && ClientCompat.isVisible(editorTextField.box)) editorTextField.setVisible(false);
        if (mode == Mode.EDITOR && editor != null) {
            editor.draw(g, mx, my, this.width, this.height);
        } else if (mode == Mode.VIEWER && current() != null) {
            drawViewer(g, mx, my);
        } else {
            mode = Mode.GALLERY;
            drawGallery(g, mx, my);
        }
    }

    // --- Gallery ---

    private void drawGallery(Gfx g, int mx, int my) {
        drawWindow(g, wx, wy, ww, wh);
        drawHeader(g, mx, my);

        int gx = wx + 10;
        int gy = headerBottom + 8;
        int gw = ww - 20;
        int gh = wy + wh - 8 - gy;
        boolean selecting = selecting();
        if (ClientCompat.isVisible(captionField.box) != selecting) captionField.setVisible(selecting);
        if (selecting) {
            gh -= SELECTION_BAR_H;
            drawSelectionBar(g, gx, gy + gh + 4, gw, mx, my);
        }
        if (shots.isEmpty()) {
            drawEmpty(g, mx, my, gx, gy, gw, gh);
            return;
        }

        int innerW = gw - 6;
        int columns = Math.max(1, (innerW + GAP) / (MIN_TILE_W + GAP));
        int tileW = (innerW - (columns - 1) * GAP) / columns;
        int thumbH = tileW * 9 / 16;
        int tileH = thumbH + INFO_H;
        int rows = (shots.size() + columns - 1) / columns;

        scroll.setBounds(gx, gy, gw, gh);
        scroll.setContentHeight(rows * (tileH + GAP) - GAP + 2);
        if (scrollToIndex >= 0) {
            int row = scrollToIndex / columns;
            scroll.ensureVisible(row * (tileH + GAP), row * (tileH + GAP) + tileH + 2);
            scrollToIndex = -1;
        }
        scroll.update();

        scroll.begin(g);
        hits.clip(gx, gy, gw, gh);
        int thumbSide = Math.max(tileW, thumbH * 16 / 9) * guiScale();
        int firstRow = Math.max(0, scroll.offset() / (tileH + GAP));
        int lastRow = Math.min(rows - 1, (scroll.offset() + gh) / (tileH + GAP));
        for (int row = firstRow; row <= lastRow; row++) {
            for (int col = 0; col < columns; col++) {
                int i = row * columns + col;
                if (i >= shots.size()) break;
                int x = gx + col * (tileW + GAP);
                int y = gy + 1 + row * (tileH + GAP) - scroll.offset();
                drawTile(g, i, x, y, tileW, thumbH, tileH, thumbSide, mx, my);
            }
        }
        hits.clearClip();
        scroll.end(g, mx, my);
    }

    private void drawHeader(Gfx g, int mx, int my) {
        Icon.CAMERA.draw(g, wx + 10, wy + 8, 2, Theme.TEXT);
        Component title = tr("header").withStyle(s -> s.withBold(true));
        UiRender.text(g, this.font, title, wx + 34, wy + 11, Theme.TEXT);
        long total = 0;
        for (Shot shot : shots) total += shot.size();
        String summary = shots.isEmpty() ? "" : trs(shots.size() == 1 ? "summary.one" : "summary.many",
                shots.size(), ScreenshotFiles.formatSize(total));
        int sx = wx + 34 + this.font.width(title) + 8;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, summary, folderButton.x - sx - 8), sx, wy + 11, Theme.TEXT_MUTED);
        drawButton(g, folderButton, mx, my);
        drawButton(g, refreshButton, mx, my);
        drawButton(g, closeButton, mx, my);
        UiRender.divider(g, wx + 1, wx + ww - 1, headerBottom - 1, Theme.BORDER);
    }

    private void drawEmpty(Gfx g, int mx, int my, int x, int y, int w, int h) {
        int cx = x + w / 2;
        int cy = y + h / 2 - 20;
        Icon.CAMERA.drawCentered(g, cx, cy - 14, 3, Theme.TEXT_MUTED);
        String title = trs("empty.title");
        UiRender.text(g, this.font, Component.literal(title).withStyle(s -> s.withBold(true)),
                cx - this.font.width(title) / 2, cy + 4, Theme.TEXT);
        String hint = trs("empty.hint", Minecraft.getInstance().options.keyScreenshot.getTranslatedKeyMessage().getString());
        UiRender.textCentered(g, this.font, hint, cx, cy + 18, Theme.TEXT_SECONDARY);
        Component label = tr("open_folder");
        int bw = UiButton.widthFor(this.font, label, Icon.FOLDER);
        emptyFolderButton.bounds(cx - bw / 2, cy + 34, bw, 18);
        drawButton(g, emptyFolderButton, mx, my);
    }

    private void drawTile(Gfx g, int i, int x, int y, int w, int thumbH, int h, int thumbSide, int mx, int my) {
        Shot shot = shots.get(i);
        boolean hovered = scroll.contains(mx, my) && UiRender.inside(mx, my, x, y, w, h);
        float t = hover.update(shot.key(), hovered);
        int bg = Theme.mix(Theme.SURFACE, Theme.SURFACE_HOVER, t);
        UiRender.card(g, x, y, w, h, 4, bg, Theme.mix(Theme.BORDER, Theme.ACCENT, t * 0.8F));

        int tx = x + 1, ty = y + 1, tw = w - 2, th = thumbH;
        ScreenshotTextures.Handle thumb = textures.get(shot, thumbSide);
        if (thumb.ready()) {
            UiRender.imageCover(g, thumb.texture(), thumb.width(), thumb.height(), tx, ty, tw, th);
            if (t > 0.01F) UiRender.fill(g, tx, ty, tx + tw, ty + th, Theme.withAlpha(0xFFFFFF, Math.round(18 * t)));
            // The thumbnail covers the card's rounded top corners: cut them out again and redraw the border.
            UiRender.roundCorners(g, x, y, w, h, 4, Theme.WINDOW);
            UiRender.roundBorder(g, x, y, w, h, 4, Theme.mix(Theme.BORDER, Theme.ACCENT, t * 0.8F));
        } else {
            UiRender.fill(g, tx, ty + 3, tx + tw, ty + th, Theme.INPUT);
            if (thumb.status() == ScreenshotTextures.Status.FAILED) {
                Icon.IMAGE.drawCentered(g, tx + tw / 2, ty + th / 2, 2, Theme.TEXT_MUTED);
            } else {
                UiRender.spinner(g, tx + tw / 2, ty + th / 2, Theme.TEXT_SECONDARY);
            }
        }
        if (ScreenshotUploads.uploadedUrl(shot.path().toFile()) != null) {
            UiRender.roundRect(g, tx + tw - 14, ty + 4, 10, 9, 2, 0xC0101218);
            Icon.UPLOAD.drawCentered(g, tx + tw - 9, ty + 8, 1, Theme.SUCCESS);
        }

        UiRender.text(g, this.font, UiRender.ellipsize(this.font, shot.name(), w - 12), x + 6, y + thumbH + 5, Theme.TEXT);
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, ScreenshotFiles.formatDate(shot.modified()), w - 12),
                x + 6, y + thumbH + 15, Theme.TEXT_MUTED);

        int picked = selected.indexOf(shot.path());
        if (picked >= 0) {
            UiRender.roundBorder(g, x, y, w, h, 4, Theme.ACCENT);
            UiRender.roundBorder(g, x + 1, y + 1, w - 2, h - 2, 3, Theme.ACCENT);
            UiRender.roundRect(g, tx + 4, ty + 4, 13, 13, 6, Theme.ACCENT);
            UiRender.textCentered(g, this.font, Integer.toString(picked + 1), tx + 11, ty + 7, Theme.TEXT_ON_ACCENT);
        } else if (selecting()) {
            UiRender.roundBorder(g, tx + 4, ty + 4, 13, 13, 6, 0xC0FFFFFF);
        }

        hits.add(x, y, w, h, (cx, cy) -> {
            UiButton.playClick();
            if (selecting()) toggleSelected(shot);
            else openViewer(i);
        }, (cx, cy) -> openContextMenu(i, cx, cy));
        if (hovered && this.font.width(shot.name()) > w - 12) showTooltip(shot.name());
    }

    // --- Viewer ---

    private void drawViewer(Gfx g, int mx, int my) {
        Shot shot = current();
        if (shot != viewedShot) {
            viewedShot = shot;
            panning = false;
            view.reset();
        }
        UiRender.fill(g, 0, 0, this.width, this.height, 0xE6050608);

        int areaX = VIEW_SIDE, areaY = VIEW_TOP;
        int areaW = this.width - VIEW_SIDE * 2, areaH = this.height - VIEW_TOP - VIEW_BOTTOM;
        int[] size = sourceSize(shot, areaW, areaH);
        if (size != null) {
            layoutView(view, areaX, areaY, areaW, areaH, size[0], size[1]);
            drawShot(g, shot, view, areaX, areaY, areaW, areaH, 0, 0, size[0], size[1], size[0], size[1]);
        } else if (loadFailed(shot, areaW, areaH)) {
            Icon.IMAGE.drawCentered(g, this.width / 2, areaY + areaH / 2 - 8, 3, Theme.TEXT_MUTED);
            UiRender.textCentered(g, this.font, trs("load_failed"), this.width / 2, areaY + areaH / 2 + 10, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, this.width / 2, areaY + areaH / 2, Theme.TEXT_SECONDARY);
        }

        // Top bar: back, name and details, counter.
        int backW = UiButton.widthFor(this.font, tr("back"), Icon.CHEVRON_LEFT);
        backButton.bounds(6, 6, backW, 18);
        drawButton(g, backButton, mx, my);
        String counter = (index + 1) + " / " + shots.size();
        int counterX = this.width - 10 - this.font.width(counter);
        UiRender.text(g, this.font, counter, counterX, 11, Theme.TEXT_SECONDARY);
        int nameX = backButton.x + backW + 8;
        String name = UiRender.ellipsize(this.font, shot.name(), Math.max(40, (counterX - nameX) / 2));
        UiRender.text(g, this.font, Component.literal(name).withStyle(s -> s.withBold(true)), nameX, 11, Theme.TEXT);
        StringBuilder details = new StringBuilder(ScreenshotFiles.formatDate(shot.modified()));
        if (size != null) details.append("  ·  ").append(size[0]).append(" × ").append(size[1]);
        details.append("  ·  ").append(ScreenshotFiles.formatSize(shot.size()));
        int detailsX = nameX + this.font.width(Component.literal(name).withStyle(s -> s.withBold(true))) + 8;
        UiRender.text(g, this.font, UiRender.ellipsize(this.font, details.toString(), counterX - detailsX - 10), detailsX, 11, Theme.TEXT_MUTED);

        if (shots.size() > 1) {
            previousButton.bounds(8, areaY + areaH / 2 - 10, 20, 20);
            nextButton.bounds(this.width - 28, areaY + areaH / 2 - 10, 20, 20);
            drawButton(g, previousButton, mx, my);
            drawButton(g, nextButton, mx, my);
        }

        drawToolbar(g, shot, mx, my);

        // Zoom level; a click returns to the fitted view.
        if (size != null) {
            String zoom = view.isZoomed() ? Math.round(view.scale() * guiScale() * 100) + "%" : trs("zoom.fit");
            int zw = this.font.width(zoom) + 10;
            int zx = 10, zy = this.height - VIEW_BOTTOM + 12;
            boolean zoomHovered = view.isZoomed() && UiRender.inside(mx, my, zx, zy, zw, 14);
            UiRender.card(g, zx, zy, zw, 14, 3, zoomHovered ? Theme.SURFACE_HOVER : Theme.SURFACE, Theme.BORDER);
            UiRender.text(g, this.font, zoom, zx + 5, zy + 3, Theme.TEXT_SECONDARY);
            if (view.isZoomed()) hits.add(zx, zy, zw, 14, view::reset);
            if (zoomHovered) showTooltip(trs("zoom.reset"));
            else if (!view.isZoomed() && UiRender.inside(mx, my, zx, zy, zw, 14)) showTooltip(trs("zoom.hint"));
        }
    }

    private void drawToolbar(Gfx g, Shot shot, int mx, int my) {
        File file = shot.path().toFile();
        String url = ScreenshotUploads.uploadedUrl(file);
        toolbar.clear();
        toolbar.add(editButton);
        toolbar.add(shareButton);
        if (!ScreenshotUploads.craftShotModInstalled()) {
            if (url != null) {
                toolbar.add(copyLinkButton);
                toolbar.add(openLinkButton);
            } else {
                uploadButton.loading = ScreenshotUploads.isUploading(file);
                toolbar.add(uploadButton);
            }
        }
        toolbar.add(deleteButton);

        int total = -6;
        int[] widths = new int[toolbar.size()];
        for (int i = 0; i < toolbar.size(); i++) {
            UiButton button = toolbar.get(i);
            widths[i] = Math.max(button.loading ? 90 : 0, UiButton.widthFor(this.font, labelOf(button), iconOf(button)));
            total += widths[i] + 6;
        }
        int x = (this.width - total) / 2;
        int y = this.height - VIEW_BOTTOM + 11;
        for (int i = 0; i < toolbar.size(); i++) {
            toolbar.get(i).bounds(x, y, widths[i], 18);
            drawButton(g, toolbar.get(i), mx, my);
            x += widths[i] + 6;
        }
        if (url != null) {
            String shown = UiRender.ellipsize(this.font, url, this.width - 40);
            UiRender.textCentered(g, this.font, shown, this.width / 2, y - 13, Theme.ACCENT_HOVER);
            int lw = this.font.width(shown);
            if (UiRender.inside(mx, my, this.width / 2 - lw / 2, y - 14, lw, 10)) showTooltip(trs("copy_link.tooltip"));
            hits.add(this.width / 2 - lw / 2, y - 14, lw, 10, () -> copyToClipboard(url));
        } else if (uploadButton.loading) {
            UiRender.textCentered(g, this.font, trs("uploading"), this.width / 2, y - 13, Theme.TEXT_SECONDARY);
        }
    }

    private Component labelOf(UiButton button) {
        if (button == editButton) return tr("edit");
        if (button == shareButton) return tr("share");
        if (button == uploadButton) return tr("upload");
        if (button == copyLinkButton) return tr("copy_link");
        if (button == openLinkButton) return tr("open_link");
        return tr("delete");
    }

    private Icon iconOf(UiButton button) {
        if (button == editButton) return Icon.PENCIL;
        if (button == shareButton) return Icon.SEND;
        if (button == uploadButton) return Icon.UPLOAD;
        if (button == copyLinkButton) return Icon.COPY;
        if (button == openLinkButton) return Icon.WORLD;
        return Icon.TRASH;
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    private List<UiButton> viewerButtons() {
        List<UiButton> buttons = new ArrayList<>(toolbar);
        buttons.add(backButton);
        if (shots.size() > 1) {
            buttons.add(previousButton);
            buttons.add(nextButton);
        }
        return buttons;
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        lastMouseX = mx;
        lastMouseY = my;
        if (mode == Mode.EDITOR && editor != null) return editor.mouseClicked(mx, my, button);
        if (mode == Mode.VIEWER) {
            if (button == 0) {
                for (UiButton b : viewerButtons()) {
                    if (b.click(mx, my)) return true;
                }
                if (hits.click(mx, my, 0)) return true;
            }
            if (view.areaContains(mx, my)) {
                panning = true;
                return true;
            }
            return false;
        }
        if (button == 0) {
            if (scroll.mouseClicked(mx, my)) return true;
            if (closeButton.click(mx, my) || refreshButton.click(mx, my) || folderButton.click(mx, my)) return true;
            if (selecting()) {
                if (postButton.click(mx, my) || cancelSelectionButton.click(mx, my)) return true;
                if (captionField.box.isMouseOver(mx, my)) return false;
                if (clickField(captionField, mx, my)) return true;
            }
            if (shots.isEmpty() && emptyFolderButton.click(mx, my)) return true;
        }
        return hits.click(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        double dx = mx - lastMouseX, dy = my - lastMouseY;
        lastMouseX = mx;
        lastMouseY = my;
        if (mode == Mode.EDITOR && editor != null) return editor.mouseDragged(mx, my, dx, dy, button);
        if (mode == Mode.VIEWER) {
            if (panning) view.pan(dx, dy);
            return panning;
        }
        return scroll.mouseDragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        if (mode == Mode.EDITOR && editor != null) editor.mouseReleased(mx, my, button);
        panning = false;
        scroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        if (mode == Mode.EDITOR && editor != null) return editor.scroll(mx, my, amount);
        if (mode == Mode.VIEWER) {
            if (amount != 0 && view.areaContains(mx, my)) view.zoomAt(mx, my, (float) Math.pow(1.25, amount));
            return true;
        }
        return scroll.scroll(mx, my, amount);
    }

    @Override
    protected boolean onKey(int key) {
        if (mode == Mode.EDITOR && editor != null) return editor.key(key);
        if (mode == Mode.VIEWER) {
            if (key == InputConstants.KEY_LEFT) {
                step(-1);
                return true;
            }
            if (key == InputConstants.KEY_RIGHT) {
                step(1);
                return true;
            }
            if (key == InputConstants.KEY_DELETE && !busy && current() != null) {
                confirmDelete(current());
                return true;
            }
            if (key == InputConstants.KEY_0 || key == InputConstants.KEY_NUMPAD0) {
                view.reset();
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean onEscape() {
        if (mode == Mode.EDITOR && editor != null) {
            editor.escape();
            return true;
        }
        if (mode == Mode.VIEWER) {
            backToGallery();
            return true;
        }
        if (!selected.isEmpty() && !posting) {
            clearSelection();
            return true;
        }
        return false;
    }
}
