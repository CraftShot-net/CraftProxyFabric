package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.Textures;
import net.craftproxy.mod.client.images.ImageCodec;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Arrow;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Box;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Censor;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.CensorMode;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Crop;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Item;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Op;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.ShapeItem;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.ShapeKind;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Stroke;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Text;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles.Shot;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiTextField;
import net.craftproxy.mod.client.ui.ZoomView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Editor mode of the {@link ScreenshotsScreen}: brush, highlighter, arrows, text, shapes, censor
 * areas and crop, with undo, reset and save. Edits stay a list of {@link ScreenshotEdits.Op}s;
 * arrows, text, shapes and censor areas stay selectable, movable and resizable until saving bakes
 * everything into the full-size image. Saving writes a new file next to the original unless the
 * player confirms overwriting it.
 * <p>
 * The preview draws the edits with the same code as saving ({@link ScreenshotEdits#render}) onto a
 * transparent layer the size of a scaled copy of the image, rendered off the render thread and
 * drawn over the screenshot. Brush strokes are also drawn directly while they are new, so painting
 * never lags behind the mouse.
 * <p>
 * Left mouse paints, places or selects, right or middle mouse pans, the wheel zooms.
 */
final class ScreenshotEditor {
    private static final int SIDE = 12;
    private static final int TILE = 20;
    private static final int[] COLORS = {
            0xFFFFFFFF, 0xFF141414, 0xFFEF4F5A, 0xFFF5A524, 0xFFFFE14D, 0xFF34C47C, 0xFF4FA8FA, 0xFFB36BFF};
    private static final int[] HIGHLIGHT_COLORS = {0x70FFE14D, 0x7034C47C, 0x70FF5FA2, 0x704FA8FA, 0x70F5A524};
    /** Brush diameters in GUI pixels at the moment the stroke starts. */
    private static final int[] BRUSH_SIZES = {2, 5, 10};
    // The other sizes are thousandths of the image's longer side, so they look the same at any zoom.
    private static final float[] HIGHLIGHT_SIZES = {10, 18, 30};
    private static final float[] ARROW_SIZES = {2.5F, 4.5F, 8};
    private static final float[] OUTLINE_SIZES = {1.5F, 3, 6};
    private static final float[] TEXT_SIZES = {14, 22, 34, 52};
    private static final String[] TEXT_SIZE_LABELS = {"S", "M", "L", "XL"};
    private static final float[] PIXEL_SIZES = {7, 13, 24};
    private static final float[] BLUR_SIZES = {4, 8, 16};
    private static final int MIN_CROP = 4;
    /** Longest side of the preview layer. */
    private static final int LAYER_SIDE = 2048;
    private static final int ROTATE_GAP = 16;

    private static final AtomicInteger IDS = new AtomicInteger();
    private static final ExecutorService RENDER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "CraftProxy-ScreenshotEditor");
        thread.setDaemon(true);
        return thread;
    });

    private enum Tool {
        SELECT(Icon.CURSOR, "select", InputConstants.KEY_V),
        BRUSH(Icon.PENCIL, "brush", InputConstants.KEY_B),
        HIGHLIGHTER(Icon.HIGHLIGHTER, "highlighter", InputConstants.KEY_H),
        ARROW(Icon.ARROW, "arrow", InputConstants.KEY_A),
        TEXT(Icon.TEXT, "text", InputConstants.KEY_T),
        SHAPE(Icon.RECTANGLE, "shape", InputConstants.KEY_S),
        CENSOR(Icon.PIXELATE, "censor", InputConstants.KEY_X),
        CROP(Icon.CROP, "crop", InputConstants.KEY_C);

        final Icon icon;
        final String key;
        final int shortcut;

        Tool(Icon icon, String key, int shortcut) {
            this.icon = icon;
            this.key = key;
            this.shortcut = shortcut;
        }
    }

    private enum Drag {NONE, CREATE_BOX, CREATE_ARROW, MOVE, RESIZE, ROTATE, ARROW_START, ARROW_END}

    private final ScreenshotsScreen screen;
    private final Shot shot;
    private final ZoomView view = new ZoomView();
    private final List<Op> ops = new ArrayList<>();
    /** States before each change, for undo. */
    private final List<List<Op>> history = new ArrayList<>();
    private final Hits hits = new Hits();

    private Tool tool = Tool.BRUSH;
    private int color = COLORS[2];
    private int highlightColor = HIGHLIGHT_COLORS[0];
    private int brush = 1;
    private int highlightSize = 1;
    private int arrowSize = 1;
    private int outlineSize = 1;
    private int textSize = 1;
    private int censorLevel = 1;
    private ShapeKind shapeKind = ShapeKind.RECTANGLE;
    private boolean rounded;
    private boolean fill;
    private int fillColor = COLORS[0];
    /** Whether the palette sets the fill instead of the outline color of shapes. */
    private boolean fillTarget;
    private CensorMode censorMode = CensorMode.PIXELATE;

    private Stroke drawing;
    private boolean panning;
    private boolean selecting;
    private boolean hasSelection;
    /** Selection corners in source pixels. */
    private float selX0, selY0, selX1, selY1;
    private boolean saving;

    // Selected item and the drag that changes it.
    private Item selected;
    private Drag drag = Drag.NONE;
    private Item dragStart;
    private int handleX, handleY;
    private float downX, downY, lastX, lastY;
    /** State before the running drag, added to the history once the drag changes something. */
    private List<Op> pending;
    // Text editing through the screen's text field.
    private Text createdText;
    private Text boundText;
    private UiTextField boundField;
    private boolean textHistoryPushed;

    // Preview layer.
    private BufferedImage base;
    private boolean baseLoading;
    private Identifier layerTexture;
    private int layerW, layerH;
    private Set<Op> layerStrokes = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean dirty = true;
    private boolean rendering;
    private boolean disposed;

    // Region shown, from the last crop (source pixels), and the source size.
    private float rx, ry, rw, rh;
    private int sourceW, sourceH;
    private boolean ready;

    private final UiButton cancelButton;
    private final UiButton undoButton;
    private final UiButton resetButton;
    private final UiButton overwriteButton;
    private final UiButton saveButton;
    private final UiButton applyCropButton;
    private final UiButton clearSelectionButton;

    ScreenshotEditor(ScreenshotsScreen screen, Shot shot) {
        this.screen = screen;
        this.shot = shot;
        cancelButton = new UiButton(ScreenshotsScreen.tr("editor.cancel"), Icon.CLOSE, UiButton.Style.GHOST, this::escapeToViewer)
                .enabledWhen(() -> !saving);
        undoButton = UiButton.icon(Icon.UNDO, UiButton.Style.SECONDARY, ScreenshotsScreen.trs("editor.undo"), this::undo)
                .enabledWhen(() -> !saving && !history.isEmpty());
        resetButton = UiButton.icon(Icon.RESET, UiButton.Style.SECONDARY, ScreenshotsScreen.trs("editor.reset"), this::confirmReset)
                .enabledWhen(() -> !saving && !ops.isEmpty());
        overwriteButton = new UiButton(ScreenshotsScreen.tr("editor.overwrite"), null, UiButton.Style.SECONDARY, this::confirmOverwrite)
                .enabledWhen(() -> !saving && !ops.isEmpty())
                .tooltip(() -> ScreenshotsScreen.trs("editor.overwrite.tooltip"));
        saveButton = new UiButton(ScreenshotsScreen.tr("editor.save"), Icon.SAVE, UiButton.Style.PRIMARY, this::saveCopy)
                .enabledWhen(() -> !ops.isEmpty())
                .tooltip(() -> ScreenshotsScreen.trs("editor.save.tooltip"));
        applyCropButton = new UiButton(ScreenshotsScreen.tr("editor.apply_crop"), Icon.CHECK, UiButton.Style.PRIMARY, this::applyCrop);
        clearSelectionButton = new UiButton(ScreenshotsScreen.tr("editor.clear_selection"), null, UiButton.Style.GHOST, this::clearSelection);
    }

    private Font font() {
        return screen.font();
    }

    /** Image pixels per thousandth of the longer side. */
    private float unit() {
        return Math.max(sourceW, sourceH) / 1000.0F;
    }

    private static int nearest(float[] levels, float value, float unit) {
        int best = 0;
        for (int i = 1; i < levels.length; i++) {
            if (Math.abs(levels[i] * unit - value) < Math.abs(levels[best] * unit - value)) best = i;
        }
        return best;
    }

    // =====================================================================================
    // Edits and history
    // =====================================================================================

    private void updateRegion() {
        Crop crop = ScreenshotEdits.currentCrop(ops);
        if (crop != null) {
            rx = crop.x();
            ry = crop.y();
            rw = crop.w();
            rh = crop.h();
        } else {
            rx = 0;
            ry = 0;
            rw = sourceW;
            rh = sourceH;
        }
    }

    private void changed() {
        dirty = true;
    }

    /** Remembers the current state for undo, right before a change. */
    private void pushHistory() {
        history.add(ScreenshotEdits.snapshot(ops));
    }

    /** Adds the state from before the running drag to the history, once. */
    private void pushPending() {
        if (pending != null) {
            history.add(pending);
            pending = null;
        }
    }

    private void undo() {
        if (history.isEmpty() || drawing != null || drag != Drag.NONE) return;
        screen.setFocused(null);
        Crop before = ScreenshotEdits.currentCrop(ops);
        List<Op> previous = history.remove(history.size() - 1);
        ops.clear();
        ops.addAll(previous);
        selected = null;
        createdText = null;
        boundText = null;
        if (ScreenshotEdits.currentCrop(ops) != before) {
            clearSelection();
            view.reset();
        }
        changed();
    }

    private void confirmReset() {
        if (ops.isEmpty()) return;
        screen.dialog(new UiDialog(ScreenshotsScreen.tr("editor.reset.title"), ScreenshotsScreen.tr("editor.reset.message"),
                ScreenshotsScreen.tr("editor.reset.confirm"), true, () -> {
            ops.clear();
            history.clear();
            select(null);
            clearSelection();
            view.reset();
            changed();
        }));
    }

    private void clearSelection() {
        hasSelection = false;
        selecting = false;
    }

    private int[] selectionRect() {
        int x0 = (int) Math.floor(Math.min(selX0, selX1));
        int y0 = (int) Math.floor(Math.min(selY0, selY1));
        int x1 = (int) Math.ceil(Math.max(selX0, selX1));
        int y1 = (int) Math.ceil(Math.max(selY0, selY1));
        x0 = Math.max(x0, (int) rx);
        y0 = Math.max(y0, (int) ry);
        x1 = Math.min(x1, (int) (rx + rw));
        y1 = Math.min(y1, (int) (ry + rh));
        return new int[]{x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0)};
    }

    private void applyCrop() {
        if (!hasSelection) return;
        int[] r = selectionRect();
        if (r[2] < MIN_CROP || r[3] < MIN_CROP) return;
        pushHistory();
        ops.add(new Crop(r[0], r[1], r[2], r[3]));
        clearSelection();
        view.reset();
    }

    /** Selects {@code item} (or nothing); text left empty is removed. */
    private void select(Item item) {
        if (selected == item) return;
        if (selected instanceof Text text && text.text.isBlank() && ops.contains(text)) {
            ops.remove(text);
            // An empty text that was just placed leaves no trace in the history either.
            if (createdText == text && !history.isEmpty()) history.remove(history.size() - 1);
            changed();
        }
        if (createdText != item) createdText = null;
        selected = item;
        if (!(item instanceof Text)) screen.setFocused(null);
    }

    private void deleteSelected() {
        if (selected == null) return;
        Item item = selected;
        boolean wasEmptyText = item instanceof Text text && text.text.isBlank();
        selected = null;
        screen.setFocused(null);
        if (wasEmptyText) {
            selected = item;
            select(null);
            return;
        }
        pushHistory();
        ops.remove(item);
        createdText = null;
        changed();
    }

    /** Changes the selected item, if it is a {@code type}, as one undo step. */
    private <T extends Item> void modify(Class<T> type, Consumer<T> change) {
        if (!type.isInstance(selected)) return;
        pushHistory();
        change.accept(type.cast(selected));
        changed();
    }

    // =====================================================================================
    // Saving and closing
    // =====================================================================================

    private void saveCopy() {
        if (ops.isEmpty() || saving) return;
        Path target = ScreenshotFiles.editedCopyPath(shot.path());
        save(target, false);
    }

    private void confirmOverwrite() {
        if (ops.isEmpty() || saving) return;
        screen.dialog(new UiDialog(ScreenshotsScreen.tr("editor.overwrite.title"),
                ScreenshotsScreen.tr("editor.overwrite.message", shot.name()),
                ScreenshotsScreen.tr("editor.overwrite.confirm"), true, () -> save(shot.path(), true)));
    }

    private void save(Path target, boolean overwrite) {
        select(null);
        if (ops.isEmpty()) return;
        saving = true;
        List<Op> snapshot = ScreenshotEdits.snapshot(ops);
        ScreenshotsScreen.IO.execute(() -> {
            Exception failure = null;
            try {
                ScreenshotFiles.writeEdited(shot.path(), target, snapshot);
            } catch (Exception e) {
                failure = e;
                System.err.println("[CraftProxy] Could not save the edited screenshot: " + e.getMessage());
            }
            Exception error = failure;
            Minecraft.getInstance().execute(() -> {
                saving = false;
                if (error != null) {
                    screen.notice(ScreenshotsScreen.tr("notice.save_failed"), Icon.CLOSE, Theme.DANGER);
                    return;
                }
                if (overwrite) screen.forgetTextures(shot);
                screen.notice(overwrite ? ScreenshotsScreen.tr("notice.overwritten", shot.name())
                        : ScreenshotsScreen.tr("notice.saved", target.getFileName().toString()), Icon.CHECK, Theme.SUCCESS);
                screen.closeEditor(target);
            });
        });
    }

    /** Back to the viewer, asking first when there are unsaved edits. */
    private void escapeToViewer() {
        if (saving) return;
        select(null);
        if (ops.isEmpty()) {
            screen.closeEditor(null);
            return;
        }
        screen.dialog(new UiDialog(ScreenshotsScreen.tr("editor.discard.title"), ScreenshotsScreen.tr("editor.discard.message"),
                ScreenshotsScreen.tr("editor.discard.confirm"), true, () -> screen.closeEditor(null)));
    }

    void escape() {
        if (screen.editorTextField().isFocused()) {
            screen.setFocused(null);
            return;
        }
        if (selected != null) {
            select(null);
            return;
        }
        if (hasSelection || selecting) {
            clearSelection();
            return;
        }
        escapeToViewer();
    }

    /** Frees the preview layer for good; called when the editor closes. */
    void dispose() {
        disposed = true;
        releaseLayer();
        screen.editorTextField().setVisible(false);
    }

    /** Frees the preview layer's texture; it is rendered again on the next frame. */
    void releaseLayer() {
        if (layerTexture != null) {
            Textures.release(layerTexture);
            layerTexture = null;
        }
        layerStrokes = Collections.newSetFromMap(new IdentityHashMap<>());
        dirty = true;
    }

    // =====================================================================================
    // Preview layer
    // =====================================================================================

    private void loadBase() {
        if (base != null || baseLoading || !ready) return;
        baseLoading = true;
        int side = Math.min(LAYER_SIDE, Math.max(sourceW, sourceH));
        ScreenshotsScreen.IO.execute(() -> {
            BufferedImage image = null;
            try {
                BufferedImage decoded = ImageCodec.decode(Files.readAllBytes(shot.path()), side).image();
                image = new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = image.createGraphics();
                try {
                    g.drawImage(decoded, 0, 0, null);
                } finally {
                    g.dispose();
                }
            } catch (Throwable e) {
                System.err.println("[CraftProxy] Could not load the screenshot for the editor preview: " + e.getMessage());
            }
            BufferedImage result = image;
            Minecraft.getInstance().execute(() -> {
                base = result;
                dirty = true;
            });
        });
    }

    /** Starts rendering the layer again when something changed and no render is running. */
    private void updateLayer() {
        if (base == null || rendering || !dirty || disposed) return;
        dirty = false;
        List<Op> snapshot = new ArrayList<>();
        Set<Op> strokes = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Op op : ops) {
            if (op instanceof Crop) continue;
            if (op == drawing) {
                // New brush strokes are drawn directly; the highlighter only looks right from the layer.
                if (drawing.highlighter) snapshot.add(drawing.copy());
                continue;
            }
            if (op instanceof Stroke) strokes.add(op);
            snapshot.add(op instanceof Item item ? item.copy() : op);
        }
        if (snapshot.isEmpty()) {
            releaseLayer();
            dirty = false;
            return;
        }
        rendering = true;
        BufferedImage under = base;
        float k = under.getWidth() / (float) sourceW;
        RENDER.execute(() -> {
            NativeImage image = null;
            int w = under.getWidth(), h = under.getHeight();
            try {
                BufferedImage layer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                ScreenshotEdits.render(layer, under, snapshot, k);
                image = Textures.fromArgb(layer.getRGB(0, 0, w, h, null, 0, w), w, h);
            } catch (Throwable e) {
                System.err.println("[CraftProxy] Could not render the editor preview: " + e.getMessage());
            }
            NativeImage result = image;
            Minecraft.getInstance().execute(() -> {
                rendering = false;
                if (result == null) return;
                if (disposed) {
                    result.close();
                    return;
                }
                Identifier id = CraftProxy.id("screenshot_edit/" + IDS.incrementAndGet());
                Textures.register(id, result, "craftproxy_screenshot_edit");
                if (layerTexture != null) Textures.release(layerTexture);
                layerTexture = id;
                layerW = w;
                layerH = h;
                layerStrokes = strokes;
            });
        });
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    private int toolbarWidth(int areaH) {
        int rows = Math.max(1, (areaH + 2) / (TILE + 2));
        int columns = (Tool.values().length + rows - 1) / rows;
        return columns * (TILE + 2) + 4;
    }

    void draw(Gfx g, int mx, int my, int width, int height) {
        hits.clear();
        UiRender.fill(g, 0, 0, width, height, 0xF0050505);
        int areaY = ScreenshotsScreen.VIEW_TOP;
        int areaH = height - ScreenshotsScreen.VIEW_TOP - ScreenshotsScreen.VIEW_BOTTOM;
        int toolbarW = toolbarWidth(areaH);
        int areaX = 8 + toolbarW + 6;
        int areaW = width - areaX - SIDE;

        syncTextField();
        int[] size = screen.sourceSize(shot, areaW, areaH);
        ready = size != null;
        if (ready) {
            sourceW = size[0];
            sourceH = size[1];
            updateRegion();
            loadBase();
            updateLayer();
            screen.layoutView(view, areaX, areaY, areaW, areaH, rw, rh);
            screen.drawShot(g, shot, view, areaX, areaY, areaW, areaH, rx, ry, rw, rh, sourceW, sourceH);
            drawLayer(g, areaX, areaY, areaW, areaH);
            drawStrokes(g, areaX, areaY, areaW, areaH);
            g.enableScissor(areaX, areaY, areaX + areaW, areaY + areaH);
            drawItemFrames(g, mx, my);
            g.disableScissor();
            if (tool == Tool.CROP) drawSelection(g);
            drawCursor(g, mx, my);
        } else if (screen.loadFailed(shot, areaW, areaH)) {
            Icon.IMAGE.drawCentered(g, areaX + areaW / 2, areaY + areaH / 2 - 8, 3, Theme.TEXT_MUTED);
            UiRender.textCentered(g, font(), ScreenshotsScreen.trs("load_failed"), areaX + areaW / 2, areaY + areaH / 2 + 10, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, areaX + areaW / 2, areaY + areaH / 2, Theme.TEXT_SECONDARY);
        }

        drawToolbar(g, mx, my, 8, areaY, areaH);
        drawTopBar(g, mx, my, width);
        drawBottomBar(g, mx, my, width, height);
    }

    private void drawCursor(Gfx g, int mx, int my) {
        if (!view.imageContains(mx, my) || panning || drag != Drag.NONE) return;
        if (tool == Tool.BRUSH) {
            int d = Math.max(2, BRUSH_SIZES[brush]);
            UiRender.roundBorder(g, mx - d / 2 - 1, my - d / 2 - 1, d + 2, d + 2, Math.min(6, d / 2 + 1), 0xC0FFFFFF);
        } else if (tool == Tool.HIGHLIGHTER) {
            int d = Math.max(2, Math.round(HIGHLIGHT_SIZES[highlightSize] * unit() * view.scale()));
            UiRender.roundBorder(g, mx - d / 2 - 1, my - d / 2 - 1, d + 2, d + 2, 1, 0xC0FFFFFF);
        }
    }

    private void drawLayer(Gfx g, int areaX, int areaY, int areaW, int areaH) {
        if (layerTexture == null) return;
        float k = layerW / (float) sourceW;
        int x = Math.round(view.left());
        int y = Math.round(view.top());
        int w = Math.max(1, Math.round(view.width()));
        int h = Math.max(1, Math.round(view.height()));
        g.enableScissor(areaX, areaY, areaX + areaW, areaY + areaH);
        g.blit(layerTexture, x, y, rx * k, ry * k, w, h,
                Math.max(1, Math.round(rw * k)), Math.max(1, Math.round(rh * k)), layerW, layerH);
        g.disableScissor();
    }

    private void drawToolbar(Gfx g, int mx, int my, int x, int y, int areaH) {
        int rows = Math.max(1, (areaH + 2) / (TILE + 2));
        Tool[] tools = Tool.values();
        int columns = (tools.length + rows - 1) / rows;
        int shownRows = Math.min(rows, tools.length);
        UiRender.card(g, x - 2, y - 2, columns * (TILE + 2) + 2, shownRows * (TILE + 2) + 2, 4, Theme.WINDOW, Theme.BORDER);
        for (int i = 0; i < tools.length; i++) {
            Tool t = tools[i];
            int tx = x + (i / rows) * (TILE + 2);
            int ty = y + (i % rows) * (TILE + 2);
            boolean active = tool == t;
            boolean hovered = UiRender.inside(mx, my, tx, ty, TILE, TILE);
            UiRender.card(g, tx, ty, TILE, TILE, 3, active ? Theme.ACCENT_DIM : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
                    active ? Theme.ACCENT : Theme.BORDER);
            t.icon.drawCentered(g, tx + TILE / 2, ty + TILE / 2, 1, active ? Theme.TEXT : Theme.TEXT_SECONDARY);
            hits.add(tx, ty, TILE, TILE, () -> {
                UiButton.playClick();
                selectTool(t);
            });
            if (hovered) screen.tip(ScreenshotsScreen.trs("editor.tool." + t.key));
        }
    }

    private void drawTopBar(Gfx g, int mx, int my, int width) {
        int cancelW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.cancel"), Icon.CLOSE);
        cancelButton.bounds(6, 6, cancelW, 18);
        screen.drawButton(g, cancelButton, mx, my);

        int saveW = Math.max(70, UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.save"), Icon.SAVE));
        int overwriteW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.overwrite"), null);
        saveButton.loading = saving;
        saveButton.bounds(width - 8 - saveW, 6, saveW, 18);
        overwriteButton.bounds(saveButton.x - 6 - overwriteW, 6, overwriteW, 18);
        resetButton.bounds(overwriteButton.x - 14 - 18, 6, 18, 18);
        undoButton.bounds(resetButton.x - 4 - 18, 6, 18, 18);
        screen.drawButton(g, saveButton, mx, my);
        screen.drawButton(g, overwriteButton, mx, my);
        screen.drawButton(g, resetButton, mx, my);
        screen.drawButton(g, undoButton, mx, my);

        int nameEnd = undoButton.x - 10;
        if (ready) {
            String zoom = view.isZoomed() ? Math.round(view.scale() * ScreenshotsScreen.guiScale() * 100) + "%" : ScreenshotsScreen.trs("zoom.fit");
            int zw = font().width(zoom) + 10;
            int zx = undoButton.x - 10 - zw, zy = 8;
            boolean zoomHovered = UiRender.inside(mx, my, zx, zy, zw, 14);
            UiRender.card(g, zx, zy, zw, 14, 3, zoomHovered && view.isZoomed() ? Theme.SURFACE_HOVER : Theme.SURFACE, Theme.BORDER);
            UiRender.text(g, font(), zoom, zx + 5, zy + 3, Theme.TEXT_SECONDARY);
            if (view.isZoomed()) hits.add(zx, zy, zw, 14, view::reset);
            if (zoomHovered) screen.tip(ScreenshotsScreen.trs(view.isZoomed() ? "zoom.reset" : "editor.zoom_hint"));
            nameEnd = zx - 10;
        }

        int titleX = cancelButton.x + cancelW + 8;
        Component title = ScreenshotsScreen.tr("editor.title").withStyle(s -> UiFont.bold(s));
        UiRender.text(g, font(), title, titleX, 11, Theme.TEXT);
        int nameX = titleX + font().width(title) + 6;
        UiRender.text(g, font(), UiRender.ellipsize(font(), shot.name(), nameEnd - nameX), nameX, 11, Theme.TEXT_MUTED);
    }

    // --- Option bar ---

    /** Parts of the bottom bar, measured first so the bar can be centered. */
    private final class Bar {
        private final List<Integer> widths = new ArrayList<>();
        private final List<Consumer<Integer>> parts = new ArrayList<>();
        private final int y, mx, my;

        Bar(int y, int mx, int my) {
            this.y = y;
            this.mx = mx;
            this.my = my;
        }

        void add(int width, Consumer<Integer> part) {
            widths.add(width);
            parts.add(part);
        }

        void separator() {
            add(15, x -> UiRender.fill(screenG, x + 7, y + 2, x + 8, y + 16, Theme.BORDER_STRONG));
        }

        void swatch(int c, boolean selected, Runnable pick) {
            add(17, x -> {
                boolean hovered = UiRender.inside(mx, my, x, y + 2, 14, 14);
                if (selected) UiRender.roundBorder(screenG, x - 2, y, 18, 18, 3, Theme.ACCENT_HOVER);
                UiRender.card(screenG, x, y + 2, 14, 14, 2, c, hovered ? Theme.TEXT : Theme.BORDER_STRONG);
                hits.add(x, y + 2, 14, 14, () -> {
                    UiButton.playClick();
                    pick.run();
                });
            });
        }

        void colors(int[] palette, int current, Consumer<Integer> pick) {
            for (int c : palette) swatch(c | 0xFF000000, (c | 0xFF000000) == (current | 0xFF000000), () -> pick.accept(c));
        }

        /** A tile with an icon or a short label; {@code tint} colors the icon. */
        void tile(Icon icon, String label, int tint, boolean selected, String tooltip, Runnable click) {
            add(21, x -> {
                boolean hovered = UiRender.inside(mx, my, x, y, 18, 18);
                UiRender.card(screenG, x, y, 18, 18, 3, selected ? Theme.SURFACE_ACTIVE : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
                        selected ? Theme.ACCENT : Theme.BORDER);
                int fg = tint != 0 ? tint : selected ? Theme.TEXT : Theme.TEXT_SECONDARY;
                if (icon != null) icon.drawCentered(screenG, x + 9, y + 9, 1, fg);
                else UiRender.textCentered(screenG, font(), label, x + 9, y + 5, fg);
                hits.add(x, y, 18, 18, () -> {
                    UiButton.playClick();
                    click.run();
                });
                if (hovered && tooltip != null) screen.tip(tooltip);
            });
        }

        void dot(int diameter, boolean selected, String tooltip, Runnable click) {
            add(21, x -> {
                boolean hovered = UiRender.inside(mx, my, x, y, 18, 18);
                UiRender.card(screenG, x, y, 18, 18, 3, selected ? Theme.SURFACE_ACTIVE : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
                        selected ? Theme.ACCENT : Theme.BORDER);
                int d = Math.min(12, diameter);
                UiRender.roundRect(screenG, x + 9 - d / 2, y + 9 - d / 2, d, d, d / 2, selected ? Theme.TEXT : Theme.TEXT_SECONDARY);
                hits.add(x, y, 18, 18, () -> {
                    UiButton.playClick();
                    click.run();
                });
                if (hovered && tooltip != null) screen.tip(tooltip);
            });
        }

        void text(String text, int color) {
            add(font().width(text) + 8, x -> UiRender.text(screenG, font(), text, x, y + 5, color));
        }

        void draw(int width) {
            int total = 0;
            for (int w : widths) total += w;
            int x = Math.max(8, (width - total) / 2);
            for (int i = 0; i < parts.size(); i++) {
                parts.get(i).accept(x);
                x += widths.get(i);
            }
        }
    }

    /** The graphics of the frame being drawn, for the option bar's parts. */
    private Gfx screenG;

    private void drawBottomBar(Gfx g, int mx, int my, int width, int height) {
        screenG = g;
        int y = height - ScreenshotsScreen.VIEW_BOTTOM + 11;
        Bar bar = new Bar(y, mx, my);
        float u = unit();

        if (selected instanceof Arrow arrow) {
            arrowOptions(bar, arrow.color, nearest(ARROW_SIZES, arrow.width, u));
        } else if (selected instanceof Text text) {
            textOptions(bar, text.color, nearest(TEXT_SIZES, text.size, u), true);
        } else if (selected instanceof ShapeItem shape) {
            shapeOptions(bar, shape.kind, shape.rounded, shape.fill, shape.fillColor, shape.outlineColor, nearest(OUTLINE_SIZES, shape.outlineWidth, u));
        } else if (selected instanceof Censor censor) {
            float[] levels = censor.mode == CensorMode.BLUR ? BLUR_SIZES : PIXEL_SIZES;
            censorOptions(bar, censor.mode, nearest(levels, censor.strength, u));
        } else {
            switch (tool) {
                case SELECT -> bar.text(ScreenshotsScreen.trs("editor.select_hint"), Theme.TEXT_MUTED);
                case BRUSH -> {
                    bar.colors(COLORS, color, c -> color = c);
                    bar.separator();
                    for (int i = 0; i < BRUSH_SIZES.length; i++) {
                        int pick = i;
                        bar.dot(BRUSH_SIZES[i] + 1, i == brush, ScreenshotsScreen.trs("editor.size." + i), () -> brush = pick);
                    }
                }
                case HIGHLIGHTER -> {
                    bar.colors(HIGHLIGHT_COLORS, highlightColor, c -> highlightColor = c);
                    bar.separator();
                    for (int i = 0; i < HIGHLIGHT_SIZES.length; i++) {
                        int pick = i;
                        bar.dot(4 + i * 4, i == highlightSize, ScreenshotsScreen.trs("editor.size." + i), () -> highlightSize = pick);
                    }
                }
                case ARROW -> arrowOptions(bar, color, arrowSize);
                case TEXT -> textOptions(bar, color, textSize, false);
                case SHAPE -> shapeOptions(bar, shapeKind, rounded, fill, fillColor, color, outlineSize);
                case CENSOR -> censorOptions(bar, censorMode, censorLevel);
                case CROP -> cropOptions(bar);
            }
        }
        if (selected != null) {
            bar.separator();
            bar.tile(Icon.TRASH, null, Theme.DANGER, false, ScreenshotsScreen.trs("editor.delete"), this::deleteSelected);
        }
        bar.draw(width);
    }

    private void arrowOptions(Bar bar, int current, int size) {
        bar.colors(COLORS, current, c -> {
            color = c;
            modify(Arrow.class, a -> a.color = c);
        });
        bar.separator();
        for (int i = 0; i < ARROW_SIZES.length; i++) {
            int pick = i;
            bar.dot(2 + i * 3, i == size, ScreenshotsScreen.trs("editor.size." + i), () -> {
                arrowSize = pick;
                modify(Arrow.class, a -> a.width = ARROW_SIZES[pick] * unit());
            });
        }
    }

    private void textOptions(Bar bar, int current, int size, boolean editing) {
        bar.colors(COLORS, current, c -> {
            color = c;
            modify(Text.class, t -> t.color = c);
        });
        bar.separator();
        for (int i = 0; i < TEXT_SIZES.length; i++) {
            int pick = i;
            bar.tile(null, TEXT_SIZE_LABELS[i], 0, i == size, ScreenshotsScreen.trs("editor.text_size." + i), () -> {
                textSize = pick;
                modify(Text.class, t -> t.size = TEXT_SIZES[pick] * unit());
            });
        }
        if (editing) {
            bar.separator();
            UiTextField field = screen.editorTextField();
            bar.add(124, x -> {
                field.setBounds(x, bar.y, 120, 18);
                field.draw(screenG, bar.mx, bar.my);
            });
        } else {
            bar.separator();
            bar.text(ScreenshotsScreen.trs("editor.text_hint"), Theme.TEXT_MUTED);
        }
    }

    private void shapeOptions(Bar bar, ShapeKind kind, boolean round, boolean filled, int fillC, int outline, int size) {
        ShapeKind[] kinds = ShapeKind.values();
        Icon[] icons = {Icon.RECTANGLE, Icon.ELLIPSE, Icon.TRIANGLE, Icon.STAR};
        for (int i = 0; i < kinds.length; i++) {
            ShapeKind k = kinds[i];
            bar.tile(icons[i], null, 0, k == kind, ScreenshotsScreen.trs("editor.shape." + k.name().toLowerCase(java.util.Locale.ROOT)), () -> {
                shapeKind = k;
                modify(ShapeItem.class, s -> s.kind = k);
            });
        }
        if (kind == ShapeKind.RECTANGLE) {
            bar.tile(Icon.ROUNDED, null, 0, round, ScreenshotsScreen.trs("editor.shape.rounded"), () -> {
                rounded = !round;
                modify(ShapeItem.class, s -> s.rounded = !round);
            });
        }
        bar.separator();
        bar.tile(Icon.RECTANGLE, null, outline | 0xFF000000, !fillTarget, ScreenshotsScreen.trs("editor.shape.outline"), () -> fillTarget = false);
        bar.tile(filled ? Icon.SQUARE_FILLED : Icon.SLASH, null, filled ? fillC | 0xFF000000 : Theme.TEXT_MUTED, fillTarget,
                ScreenshotsScreen.trs("editor.shape.fill"), () -> fillTarget = true);
        bar.separator();
        if (fillTarget) {
            bar.tile(Icon.SLASH, null, Theme.TEXT_MUTED, !filled, ScreenshotsScreen.trs("editor.shape.no_fill"), () -> {
                fill = false;
                modify(ShapeItem.class, s -> s.fill = false);
            });
            bar.colors(COLORS, filled ? fillC : 0, c -> {
                fill = true;
                fillColor = c;
                modify(ShapeItem.class, s -> {
                    s.fill = true;
                    s.fillColor = c;
                });
            });
        } else {
            bar.colors(COLORS, outline, c -> {
                color = c;
                modify(ShapeItem.class, s -> s.outlineColor = c);
            });
        }
        bar.separator();
        for (int i = 0; i < OUTLINE_SIZES.length; i++) {
            int pick = i;
            bar.dot(2 + i * 3, i == size, ScreenshotsScreen.trs("editor.size." + i), () -> {
                outlineSize = pick;
                modify(ShapeItem.class, s -> s.outlineWidth = OUTLINE_SIZES[pick] * unit());
            });
        }
    }

    private void censorOptions(Bar bar, CensorMode mode, int level) {
        CensorMode[] modes = CensorMode.values();
        Icon[] icons = {Icon.PIXELATE, Icon.BLUR, Icon.SQUARE_FILLED};
        for (int i = 0; i < modes.length; i++) {
            CensorMode m = modes[i];
            bar.tile(icons[i], null, 0, m == mode, ScreenshotsScreen.trs("editor.censor." + m.name().toLowerCase(java.util.Locale.ROOT)), () -> {
                censorMode = m;
                modify(Censor.class, c -> {
                    c.mode = m;
                    c.strength = censorStrength(m, censorLevel);
                });
            });
        }
        if (mode != CensorMode.BLACK) {
            bar.separator();
            for (int i = 0; i < PIXEL_SIZES.length; i++) {
                int pick = i;
                bar.dot(3 + i * 3, i == level, ScreenshotsScreen.trs("editor.censor.strength." + i), () -> {
                    censorLevel = pick;
                    modify(Censor.class, c -> c.strength = censorStrength(c.mode, pick));
                });
            }
        }
    }

    private float censorStrength(CensorMode mode, int level) {
        return (mode == CensorMode.BLUR ? BLUR_SIZES : PIXEL_SIZES)[level] * unit();
    }

    private void cropOptions(Bar bar) {
        if (!hasSelection) {
            bar.text(ScreenshotsScreen.trs("editor.crop_hint"), Theme.TEXT_MUTED);
            return;
        }
        int[] r = selectionRect();
        bar.text(r[2] + " × " + r[3], Theme.TEXT_SECONDARY);
        int applyW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.apply_crop"), Icon.CHECK);
        int clearW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.clear_selection"), null);
        bar.add(applyW + 4, x -> {
            applyCropButton.bounds(x, bar.y, applyW, 18);
            screen.drawButton(screenG, applyCropButton, bar.mx, bar.my);
        });
        bar.add(clearW, x -> {
            clearSelectionButton.bounds(x, bar.y, clearW, 18);
            screen.drawButton(screenG, clearSelectionButton, bar.mx, bar.my);
        });
    }

    private void selectTool(Tool next) {
        tool = next;
        drawing = null;
        clearSelection();
        if (selected != null && !picks(selected)) select(null);
    }

    /** Keeps the text field and the selected text in step. */
    private void syncTextField() {
        UiTextField field = screen.editorTextField();
        Text text = selected instanceof Text t ? t : null;
        if (ClientCompat.isVisible(field.box) != (text != null)) field.setVisible(text != null);
        if (text == null) {
            boundText = null;
            return;
        }
        if (boundText != text || boundField != field) {
            field.setValue(text.text);
            boundText = text;
            boundField = field;
            textHistoryPushed = createdText == text;
            return;
        }
        String value = field.getValue();
        if (!value.equals(text.text)) {
            if (!textHistoryPushed) {
                pushHistory();
                textHistoryPushed = true;
            }
            text.text = value;
            changed();
        }
    }

    // --- Strokes, frames and handles ---

    private void drawStrokes(Gfx g, int areaX, int areaY, int areaW, int areaH) {
        int x0 = Math.max(areaX, (int) Math.floor(view.left()));
        int y0 = Math.max(areaY, (int) Math.floor(view.top()));
        int x1 = Math.min(areaX + areaW, (int) Math.ceil(view.left() + view.width()));
        int y1 = Math.min(areaY + areaH, (int) Math.ceil(view.top() + view.height()));
        if (x1 <= x0 || y1 <= y0) return;
        g.enableScissor(x0, y0, x1, y1);
        for (Op op : ops) {
            // Until the layer has caught up with them.
            if (op instanceof Stroke stroke && !stroke.highlighter && !layerStrokes.contains(stroke)) drawStroke(g, stroke, x0, y0, x1, y1);
        }
        g.disableScissor();
    }

    private void drawStroke(Gfx g, Stroke stroke, int clipX0, int clipY0, int clipX1, int clipY1) {
        if (stroke.count() == 0) return;
        float d = Math.max(1.0F, stroke.size * view.scale());
        float spacing = Math.max(1.0F, d * 0.35F);
        float px = view.toScreenX(stroke.x(0) - rx);
        float py = view.toScreenY(stroke.y(0) - ry);
        stamp(g, px, py, d, stroke.color, clipX0, clipY0, clipX1, clipY1);
        for (int i = 1; i < stroke.count(); i++) {
            float qx = view.toScreenX(stroke.x(i) - rx);
            float qy = view.toScreenY(stroke.y(i) - ry);
            float length = (float) Math.hypot(qx - px, qy - py);
            int steps = Math.max(1, (int) Math.ceil(length / spacing));
            for (int k = 1; k <= steps; k++) {
                float t = k / (float) steps;
                stamp(g, px + (qx - px) * t, py + (qy - py) * t, d, stroke.color, clipX0, clipY0, clipX1, clipY1);
            }
            px = qx;
            py = qy;
        }
    }

    /** A filled disc of diameter {@code d}, made of a few horizontal bands. */
    private static void stamp(Gfx g, float cx, float cy, float d, int color, int clipX0, int clipY0, int clipX1, int clipY1) {
        float r = d / 2;
        if (cx + r < clipX0 || cx - r > clipX1 || cy + r < clipY0 || cy - r > clipY1) return;
        if (d <= 2.5F) {
            int size = Math.max(1, Math.round(d));
            int x = Math.round(cx - size / 2.0F);
            int y = Math.round(cy - size / 2.0F);
            UiRender.fill(g, x, y, x + size, y + size, color);
            return;
        }
        int bands = Math.min(8, Math.max(2, Math.round(d / 2)));
        float bandH = d / bands;
        for (int b = 0; b < bands; b++) {
            float top = cy - r + b * bandH;
            float mid = top + bandH / 2 - cy;
            float half = (float) Math.sqrt(Math.max(0, r * r - mid * mid));
            UiRender.fill(g, Math.round(cx - half), Math.round(top), Math.round(cx + half), Math.round(top + bandH), color);
        }
    }

    private float sx(float imageX) {
        return view.toScreenX(imageX - rx);
    }

    private float sy(float imageY) {
        return view.toScreenY(imageY - ry);
    }

    /** Image position of a point given in the box's own (unrotated, centered) coordinates. */
    private static float[] boxPoint(Box b, float lx, float ly) {
        float cos = (float) Math.cos(b.rotation), sin = (float) Math.sin(b.rotation);
        return new float[]{b.cx + lx * cos - ly * sin, b.cy + lx * sin + ly * cos};
    }

    /** The point in the box's own coordinates. */
    private static float[] toLocal(Box b, float x, float y) {
        float cos = (float) Math.cos(-b.rotation), sin = (float) Math.sin(-b.rotation);
        float dx = x - b.cx, dy = y - b.cy;
        return new float[]{dx * cos - dy * sin, dx * sin + dy * cos};
    }

    private static boolean rotatable(Item item) {
        return item instanceof ShapeItem;
    }

    /** Thin line between two screen points, one pixel at a time. */
    private static void line(Gfx g, float x0, float y0, float x1, float y1, int color) {
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int x = Math.round(x0 + (x1 - x0) * t), y = Math.round(y0 + (y1 - y0) * t);
            UiRender.fill(g, x, y, x + 1, y + 1, color);
        }
    }

    private static void handle(Gfx g, float x, float y, boolean round) {
        int hx = Math.round(x), hy = Math.round(y);
        if (round) {
            UiRender.roundRect(g, hx - 3, hy - 3, 7, 7, 3, Theme.ACCENT);
            UiRender.roundRect(g, hx - 2, hy - 2, 5, 5, 2, 0xFFFFFFFF);
        } else {
            UiRender.fill(g, hx - 3, hy - 3, hx + 4, hy + 4, Theme.ACCENT);
            UiRender.fill(g, hx - 2, hy - 2, hx + 3, hy + 3, 0xFFFFFFFF);
        }
    }

    private void drawItemFrames(Gfx g, int mx, int my) {
        boolean itemTool = tool != Tool.BRUSH && tool != Tool.HIGHLIGHTER && tool != Tool.CROP;
        if (itemTool && drag == Drag.NONE && view.imageContains(mx, my)) {
            Item hovered = itemAt(imageX(mx), imageY(my));
            if (hovered != null && hovered != selected) drawFrame(g, hovered, 0x90FFFFFF, false);
        }
        if (selected != null && ops.contains(selected)) drawFrame(g, selected, Theme.ACCENT_HOVER, true);
    }

    private void drawFrame(Gfx g, Item item, int color, boolean handles) {
        if (item instanceof Box b) {
            float[][] corners = {
                    boxPoint(b, -b.w / 2, -b.h / 2), boxPoint(b, b.w / 2, -b.h / 2),
                    boxPoint(b, b.w / 2, b.h / 2), boxPoint(b, -b.w / 2, b.h / 2)};
            for (int i = 0; i < 4; i++) {
                float[] p = corners[i], q = corners[(i + 1) % 4];
                line(g, sx(p[0]), sy(p[1]), sx(q[0]), sy(q[1]), color);
            }
            if (!handles) return;
            if (rotatable(b)) {
                float[] top = boxPoint(b, 0, -b.h / 2);
                float[] knob = boxPoint(b, 0, -b.h / 2 - ROTATE_GAP / view.scale());
                line(g, sx(top[0]), sy(top[1]), sx(knob[0]), sy(knob[1]), color);
                handle(g, sx(knob[0]), sy(knob[1]), true);
            }
            for (int hx = -1; hx <= 1; hx++) {
                for (int hy = -1; hy <= 1; hy++) {
                    if (hx == 0 && hy == 0) continue;
                    float[] p = boxPoint(b, hx * b.w / 2, hy * b.h / 2);
                    handle(g, sx(p[0]), sy(p[1]), false);
                }
            }
        } else if (item instanceof Arrow a) {
            if (!handles) {
                line(g, sx(a.x0), sy(a.y0), sx(a.x1), sy(a.y1), color);
                return;
            }
            handle(g, sx(a.x0), sy(a.y0), true);
            handle(g, sx(a.x1), sy(a.y1), true);
        } else if (item instanceof Text t) {
            Rectangle2D.Float r = ScreenshotEdits.textBounds(t);
            float x0 = sx(r.x), y0 = sy(r.y), x1 = sx(r.x + r.width), y1 = sy(r.y + r.height);
            line(g, x0, y0, x1, y0, color);
            line(g, x1, y0, x1, y1, color);
            line(g, x1, y1, x0, y1, color);
            line(g, x0, y1, x0, y0, color);
            if (handles && t.text.isEmpty() && (System.currentTimeMillis() / 500) % 2 == 0) {
                UiRender.fill(g, Math.round(x0 + 2), Math.round(y0 + 2), Math.round(x0 + 3), Math.round(y1 - 2), color);
            }
        }
    }

    private void drawSelection(Gfx g) {
        if (!hasSelection && !selecting) return;
        int[] r = selectionRect();
        int ix0 = Math.round(view.left()), iy0 = Math.round(view.top());
        int ix1 = Math.round(view.left() + view.width()), iy1 = Math.round(view.top() + view.height());
        int sx0 = Math.round(view.toScreenX(r[0] - rx)), sy0 = Math.round(view.toScreenY(r[1] - ry));
        int sx1 = Math.round(view.toScreenX(r[0] + r[2] - rx)), sy1 = Math.round(view.toScreenY(r[1] + r[3] - ry));
        int shade = 0xA0000000;
        UiRender.fill(g, ix0, iy0, ix1, sy0, shade);
        UiRender.fill(g, ix0, sy1, ix1, iy1, shade);
        UiRender.fill(g, ix0, sy0, sx0, sy1, shade);
        UiRender.fill(g, sx1, sy0, ix1, sy1, shade);
        int border = 0xF0FFFFFF;
        UiRender.fill(g, sx0 - 1, sy0 - 1, sx1 + 1, sy0, border);
        UiRender.fill(g, sx0 - 1, sy1, sx1 + 1, sy1 + 1, border);
        UiRender.fill(g, sx0 - 1, sy0, sx0, sy1, border);
        UiRender.fill(g, sx1, sy0, sx1 + 1, sy1, border);
        // Thirds, like a camera grid.
        if (sx1 - sx0 > 30 && sy1 - sy0 > 30) {
            int grid = 0x50FFFFFF;
            for (int i = 1; i < 3; i++) {
                int gx = sx0 + (sx1 - sx0) * i / 3;
                int gy = sy0 + (sy1 - sy0) * i / 3;
                UiRender.fill(g, gx, sy0, gx + 1, sy1, grid);
                UiRender.fill(g, sx0, gy, sx1, gy + 1, grid);
            }
        }
    }

    // =====================================================================================
    // Hit tests
    // =====================================================================================

    /** Whether the item is under the image point, with a few GUI pixels of slack. */
    private boolean hit(Item item, float x, float y) {
        float slack = 4 / view.scale();
        if (item instanceof Box b) {
            float[] l = toLocal(b, x, y);
            return Math.abs(l[0]) <= b.w / 2 + slack && Math.abs(l[1]) <= b.h / 2 + slack;
        }
        if (item instanceof Arrow a) {
            float dx = a.x1 - a.x0, dy = a.y1 - a.y0;
            float lengthSq = dx * dx + dy * dy;
            float t = lengthSq == 0 ? 0 : Math.max(0, Math.min(1, ((x - a.x0) * dx + (y - a.y0) * dy) / lengthSq));
            float px = a.x0 + dx * t, py = a.y0 + dy * t;
            return Math.hypot(x - px, y - py) <= a.width * 2 + slack;
        }
        if (item instanceof Text t) {
            Rectangle2D.Float r = ScreenshotEdits.textBounds(t);
            return x >= r.x - slack && x <= r.x + r.width + slack && y >= r.y - slack && y <= r.y + r.height + slack;
        }
        return false;
    }

    /** Topmost item under the image point that the current tool may pick up. */
    private Item itemAt(float x, float y) {
        for (int i = ops.size() - 1; i >= 0; i--) {
            if (ops.get(i) instanceof Item item && picks(item) && hit(item, x, y)) return item;
        }
        return null;
    }

    private boolean picks(Item item) {
        return switch (tool) {
            case SELECT -> true;
            case ARROW -> item instanceof Arrow;
            case TEXT -> item instanceof Text;
            case SHAPE -> item instanceof ShapeItem;
            case CENSOR -> item instanceof Censor;
            default -> false;
        };
    }

    /** Starts dragging a handle of the selected item if one is under the mouse. */
    private boolean grabHandle(double mx, double my) {
        if (selected == null || !ops.contains(selected)) return false;
        if (selected instanceof Box b) {
            if (rotatable(b)) {
                float[] knob = boxPoint(b, 0, -b.h / 2 - ROTATE_GAP / view.scale());
                if (near(mx, my, knob)) {
                    beginDrag(Drag.ROTATE);
                    return true;
                }
            }
            for (int hx = -1; hx <= 1; hx++) {
                for (int hy = -1; hy <= 1; hy++) {
                    if (hx == 0 && hy == 0) continue;
                    if (near(mx, my, boxPoint(b, hx * b.w / 2, hy * b.h / 2))) {
                        handleX = hx;
                        handleY = hy;
                        beginDrag(Drag.RESIZE);
                        return true;
                    }
                }
            }
        } else if (selected instanceof Arrow a) {
            if (near(mx, my, new float[]{a.x1, a.y1})) {
                beginDrag(Drag.ARROW_END);
                return true;
            }
            if (near(mx, my, new float[]{a.x0, a.y0})) {
                beginDrag(Drag.ARROW_START);
                return true;
            }
        }
        return false;
    }

    private boolean near(double mx, double my, float[] p) {
        return Math.abs(mx - sx(p[0])) <= 4 && Math.abs(my - sy(p[1])) <= 4;
    }

    private void beginDrag(Drag mode) {
        drag = mode;
        dragStart = selected.copy();
        pending = ScreenshotEdits.snapshot(ops);
    }

    // =====================================================================================
    // Input
    // =====================================================================================

    private boolean clickButtons(double mx, double my) {
        if (cancelButton.click(mx, my) || undoButton.click(mx, my) || resetButton.click(mx, my)
                || overwriteButton.click(mx, my) || saveButton.click(mx, my)) return true;
        if (tool == Tool.CROP && hasSelection && (applyCropButton.click(mx, my) || clearSelectionButton.click(mx, my))) return true;
        return hits.click(mx, my, 0);
    }

    private float imageX(double mx) {
        return view.toImageX(mx) + rx;
    }

    private float imageY(double my) {
        return view.toImageY(my) + ry;
    }

    boolean mouseClicked(double mx, double my, int button) {
        UiTextField field = screen.editorTextField();
        if (field.contains(mx, my)) {
            // The edit box itself handles the click as a widget.
            if (!field.box.isMouseOver(mx, my)) screen.setFocused(field.box);
            return !field.box.isMouseOver(mx, my);
        }
        if (button == 0 && clickButtons(mx, my)) return true;
        if (!ready || saving || !view.areaContains(mx, my)) return false;
        if (button != 0) {
            panning = true;
            return true;
        }
        float ix = imageX(mx), iy = imageY(my);
        downX = lastX = ix;
        downY = lastY = iy;
        switch (tool) {
            case BRUSH, HIGHLIGHTER -> {
                select(null);
                if (!view.imageContains(mx, my)) return true;
                pushHistory();
                boolean marker = tool == Tool.HIGHLIGHTER;
                drawing = marker ? new Stroke(highlightColor, HIGHLIGHT_SIZES[highlightSize] * unit(), true)
                        : new Stroke(color, BRUSH_SIZES[brush] / view.scale());
                drawing.add(ix, iy);
                ops.add(drawing);
                changed();
            }
            case CROP -> {
                select(null);
                selecting = true;
                hasSelection = false;
                selX0 = selX1 = clampX(ix);
                selY0 = selY1 = clampY(iy);
            }
            default -> pressItemTool(mx, my, ix, iy);
        }
        return true;
    }

    private void pressItemTool(double mx, double my, float ix, float iy) {
        if (grabHandle(mx, my)) return;
        Item hit = itemAt(ix, iy);
        if (hit != null) {
            select(hit);
            beginDrag(Drag.MOVE);
            if (hit instanceof Text) focusTextField();
            return;
        }
        select(null);
        if (tool == Tool.SELECT || !view.imageContains(mx, my)) return;
        float u = unit();
        pushHistory();
        switch (tool) {
            case SHAPE -> {
                ShapeItem s = new ShapeItem();
                s.kind = shapeKind;
                s.rounded = rounded;
                s.fill = fill;
                s.fillColor = fillColor;
                s.outlineColor = color;
                s.outlineWidth = OUTLINE_SIZES[outlineSize] * u;
                s.cx = ix;
                s.cy = iy;
                addItem(s, Drag.CREATE_BOX);
            }
            case CENSOR -> {
                Censor c = new Censor();
                c.mode = censorMode;
                c.strength = censorStrength(censorMode, censorLevel);
                c.cx = ix;
                c.cy = iy;
                addItem(c, Drag.CREATE_BOX);
            }
            case ARROW -> {
                Arrow a = new Arrow();
                a.x0 = a.x1 = ix;
                a.y0 = a.y1 = iy;
                a.color = color;
                a.width = ARROW_SIZES[arrowSize] * u;
                addItem(a, Drag.CREATE_ARROW);
            }
            case TEXT -> {
                Text t = new Text();
                t.size = TEXT_SIZES[textSize] * u;
                t.color = color;
                t.x = ix;
                t.y = iy - t.size * 0.6F;
                addItem(t, Drag.NONE);
                createdText = t;
                focusTextField();
            }
            default -> history.remove(history.size() - 1);
        }
    }

    private void addItem(Item item, Drag mode) {
        ops.add(item);
        select(item);
        drag = mode;
        dragStart = item.copy();
        changed();
    }

    private void focusTextField() {
        syncTextField();
        UiTextField field = screen.editorTextField();
        screen.setFocused(field.box);
        field.box.setFocused(true);
    }

    private float clampX(float x) {
        return Math.max(rx, Math.min(rx + rw, x));
    }

    private float clampY(float y) {
        return Math.max(ry, Math.min(ry + rh, y));
    }

    boolean mouseDragged(double mx, double my, double dx, double dy, int button) {
        if (panning) {
            view.pan(dx, dy);
            return true;
        }
        if (drawing != null) {
            drawing.add(imageX(mx), imageY(my));
            if (drawing.highlighter) changed();
            return true;
        }
        if (selecting) {
            selX1 = clampX(imageX(mx));
            selY1 = clampY(imageY(my));
            int[] r = selectionRect();
            hasSelection = r[2] >= MIN_CROP && r[3] >= MIN_CROP;
            return true;
        }
        if (drag != Drag.NONE && selected != null) {
            dragItem(imageX(mx), imageY(my));
            changed();
            return true;
        }
        return false;
    }

    private void dragItem(float x, float y) {
        boolean shift = ClientCompat.shiftDown();
        switch (drag) {
            case MOVE -> {
                if (x != lastX || y != lastY) pushPending();
                selected.move(x - lastX, y - lastY);
                lastX = x;
                lastY = y;
            }
            case CREATE_BOX -> {
                Box b = (Box) selected;
                float x1 = clampX(x), y1 = clampY(y);
                float w = x1 - downX, h = y1 - downY;
                if (shift) {
                    float side = Math.max(Math.abs(w), Math.abs(h));
                    w = Math.copySign(side, w);
                    h = Math.copySign(side, h);
                }
                b.cx = downX + w / 2;
                b.cy = downY + h / 2;
                b.w = Math.abs(w);
                b.h = Math.abs(h);
            }
            case CREATE_ARROW, ARROW_END, ARROW_START -> {
                Arrow a = (Arrow) selected;
                boolean start = drag == Drag.ARROW_START;
                float ax = start ? a.x1 : a.x0, ay = start ? a.y1 : a.y0;
                float px = x, py = y;
                if (shift) {
                    // Snap to multiples of 45°.
                    double angle = Math.round(Math.atan2(y - ay, x - ax) / (Math.PI / 4)) * (Math.PI / 4);
                    float length = (float) Math.hypot(x - ax, y - ay);
                    px = ax + (float) Math.cos(angle) * length;
                    py = ay + (float) Math.sin(angle) * length;
                }
                if (drag != Drag.CREATE_ARROW) pushPending();
                if (start) {
                    a.x0 = px;
                    a.y0 = py;
                } else {
                    a.x1 = px;
                    a.y1 = py;
                }
            }
            case RESIZE -> {
                pushPending();
                resize((Box) selected, (Box) dragStart, x, y, shift);
            }
            case ROTATE -> {
                pushPending();
                Box b = (Box) selected;
                double angle = Math.atan2(y - b.cy, x - b.cx) + Math.PI / 2;
                if (shift) angle = Math.round(angle / (Math.PI / 12)) * (Math.PI / 12);
                b.rotation = (float) angle;
            }
            default -> {
            }
        }
    }

    /** Moves the dragged handle to the image point while the opposite side stays in place. */
    private void resize(Box b, Box start, float x, float y, boolean keepRatio) {
        float min = 3 / view.scale();
        float[] p = toLocal(start, x, y);
        float anchorX = -handleX * start.w / 2, anchorY = -handleY * start.h / 2;
        float w = handleX != 0 ? Math.max(min, handleX * (p[0] - anchorX)) : start.w;
        float h = handleY != 0 ? Math.max(min, handleY * (p[1] - anchorY)) : start.h;
        if (keepRatio && handleX != 0 && handleY != 0 && start.w > 0 && start.h > 0) {
            float s = Math.max(w / start.w, h / start.h);
            w = start.w * s;
            h = start.h * s;
        }
        float lx = handleX != 0 ? anchorX + handleX * w / 2 : 0;
        float ly = handleY != 0 ? anchorY + handleY * h / 2 : 0;
        float[] center = boxPoint(start, lx, ly);
        b.cx = center[0];
        b.cy = center[1];
        b.w = w;
        b.h = h;
    }

    void mouseReleased(double mx, double my, int button) {
        panning = false;
        if (drawing != null) changed();
        drawing = null;
        if (selecting) {
            selecting = false;
            int[] r = selectionRect();
            hasSelection = r[2] >= MIN_CROP && r[3] >= MIN_CROP;
        }
        if (drag != Drag.NONE && selected != null) finishDrag();
        drag = Drag.NONE;
        pending = null;
    }

    private void finishDrag() {
        float minGui = 4 / view.scale();
        if (drag == Drag.CREATE_BOX) {
            Box b = (Box) selected;
            if (b.w < minGui || b.h < minGui) {
                if (b instanceof ShapeItem) {
                    // A click places a shape of a default size.
                    float side = Math.min(rw, rh) * 0.2F;
                    b.w = side;
                    b.h = side;
                    b.cx = downX;
                    b.cy = downY;
                } else {
                    dropCreated();
                }
            }
            changed();
        } else if (drag == Drag.CREATE_ARROW) {
            Arrow a = (Arrow) selected;
            if (Math.hypot(a.x1 - a.x0, a.y1 - a.y0) < minGui * 2) dropCreated();
            changed();
        }
    }

    /** Removes the item that the running drag just placed, together with its undo step. */
    private void dropCreated() {
        ops.remove(selected);
        selected = null;
        if (!history.isEmpty()) history.remove(history.size() - 1);
    }

    boolean scroll(double mx, double my, double amount) {
        if (ready && amount != 0 && view.areaContains(mx, my)) view.zoomAt(mx, my, (float) Math.pow(1.25, amount));
        return true;
    }

    boolean key(int key) {
        if (screen.editorTextField().isFocused()) {
            // Typing goes to the field; Enter finishes the text.
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                screen.setFocused(null);
                return true;
            }
            return false;
        }
        boolean control = ClientCompat.controlDown();
        if (key == InputConstants.KEY_Z && control) {
            undo();
            return true;
        }
        if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) && hasSelection) {
            applyCrop();
            return true;
        }
        if ((key == InputConstants.KEY_DELETE || key == InputConstants.KEY_BACKSPACE) && selected != null) {
            deleteSelected();
            return true;
        }
        if (selected != null && drag == Drag.NONE && nudge(key)) return true;
        if (!control) {
            for (Tool t : Tool.values()) {
                if (key == t.shortcut) {
                    selectTool(t);
                    return true;
                }
            }
        }
        if (key == InputConstants.KEY_0 || key == InputConstants.KEY_NUMPAD0) {
            view.reset();
            return true;
        }
        return false;
    }

    /** Arrow keys move the selected item by one screen pixel, ten with Shift. */
    private boolean nudge(int key) {
        float step = (ClientCompat.shiftDown() ? 10 : 1) / view.scale();
        float dx = 0, dy = 0;
        if (key == InputConstants.KEY_LEFT) dx = -step;
        else if (key == InputConstants.KEY_RIGHT) dx = step;
        else if (key == InputConstants.KEY_UP) dy = -step;
        else if (key == InputConstants.KEY_DOWN) dy = step;
        else return false;
        pushHistory();
        selected.move(dx, dy);
        changed();
        return true;
    }
}
