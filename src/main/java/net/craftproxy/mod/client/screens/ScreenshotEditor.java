package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Crop;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Op;
import net.craftproxy.mod.client.screenshots.ScreenshotEdits.Stroke;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles;
import net.craftproxy.mod.client.screenshots.ScreenshotFiles.Shot;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.ZoomView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
//? if <1.21.9 {
/*import net.minecraft.client.gui.screens.Screen;
*///?}

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Editor mode of the {@link ScreenshotsScreen}: crop with a selection rectangle and free drawing
 * with a few colors and brush sizes, undo, reset and save. Edits stay a list of
 * {@link ScreenshotEdits.Op}s until saving bakes them into the full-size image; saving writes a new
 * file next to the original unless the player confirms overwriting it.
 * <p>
 * Left mouse paints or selects, right or middle mouse pans, the wheel zooms.
 */
final class ScreenshotEditor {
    private static final int SIDE = 12;
    private static final int[] COLORS = {
            0xFFFFFFFF, 0xFF15171C, 0xFFEF4F5A, 0xFFF5A524, 0xFFFFE14D, 0xFF34C47C, 0xFF4FA8FA, 0xFFB36BFF};
    /** Brush diameters in GUI pixels at the moment the stroke starts. */
    private static final int[] BRUSH_SIZES = {2, 5, 10};
    private static final int MIN_CROP = 4;

    private enum Tool {BRUSH, CROP}

    private final ScreenshotsScreen screen;
    private final Shot shot;
    private final ZoomView view = new ZoomView();
    private final List<Op> ops = new ArrayList<>();
    private final Hits hits = new Hits();

    private Tool tool = Tool.BRUSH;
    private int color = COLORS[2];
    private int brush = 1;
    private Stroke drawing;
    private boolean panning;
    private boolean selecting;
    private boolean hasSelection;
    /** Selection corners in source pixels. */
    private float selX0, selY0, selX1, selY1;
    private boolean saving;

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
                .enabledWhen(() -> !saving && !ops.isEmpty());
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

    // =====================================================================================
    // Edits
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

    private void undo() {
        if (ops.isEmpty() || drawing != null) return;
        Op removed = ops.remove(ops.size() - 1);
        if (removed instanceof Crop) {
            clearSelection();
            view.reset();
        }
    }

    private void confirmReset() {
        if (ops.isEmpty()) return;
        screen.dialog(new UiDialog(ScreenshotsScreen.tr("editor.reset.title"), ScreenshotsScreen.tr("editor.reset.message"),
                ScreenshotsScreen.tr("editor.reset.confirm"), true, () -> {
            ops.clear();
            clearSelection();
            view.reset();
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
        ops.add(new Crop(r[0], r[1], r[2], r[3]));
        clearSelection();
        view.reset();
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
        saving = true;
        List<Op> snapshot = List.copyOf(ops);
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
        if (ops.isEmpty()) {
            screen.closeEditor(null);
            return;
        }
        screen.dialog(new UiDialog(ScreenshotsScreen.tr("editor.discard.title"), ScreenshotsScreen.tr("editor.discard.message"),
                ScreenshotsScreen.tr("editor.discard.confirm"), true, () -> screen.closeEditor(null)));
    }

    void escape() {
        if (hasSelection || selecting) {
            clearSelection();
            return;
        }
        escapeToViewer();
    }

    // =====================================================================================
    // Rendering
    // =====================================================================================

    void draw(Gfx g, int mx, int my, int width, int height) {
        hits.clear();
        UiRender.fill(g, 0, 0, width, height, 0xF0050608);
        int areaX = SIDE, areaY = ScreenshotsScreen.VIEW_TOP;
        int areaW = width - SIDE * 2, areaH = height - ScreenshotsScreen.VIEW_TOP - ScreenshotsScreen.VIEW_BOTTOM;

        int[] size = screen.sourceSize(shot, areaW, areaH);
        ready = size != null;
        if (ready) {
            sourceW = size[0];
            sourceH = size[1];
            updateRegion();
            screen.layoutView(view, areaX, areaY, areaW, areaH, rw, rh);
            screen.drawShot(g, shot, view, areaX, areaY, areaW, areaH, rx, ry, rw, rh, sourceW, sourceH);
            drawStrokes(g, areaX, areaY, areaW, areaH);
            if (tool == Tool.CROP) drawSelection(g);
            if (tool == Tool.BRUSH && view.imageContains(mx, my) && !panning) {
                int d = Math.max(2, BRUSH_SIZES[brush]);
                UiRender.roundBorder(g, mx - d / 2 - 1, my - d / 2 - 1, d + 2, d + 2, Math.min(6, d / 2 + 1), 0xC0FFFFFF);
            }
        } else if (screen.loadFailed(shot, areaW, areaH)) {
            Icon.IMAGE.drawCentered(g, width / 2, areaY + areaH / 2 - 8, 3, Theme.TEXT_MUTED);
            UiRender.textCentered(g, font(), ScreenshotsScreen.trs("load_failed"), width / 2, areaY + areaH / 2 + 10, Theme.TEXT_MUTED);
        } else {
            UiRender.spinner(g, width / 2, areaY + areaH / 2, Theme.TEXT_SECONDARY);
        }

        drawTopBar(g, mx, my, width);
        drawBottomBar(g, mx, my, width, height);
    }

    private void drawTopBar(Gfx g, int mx, int my, int width) {
        int cancelW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.cancel"), Icon.CLOSE);
        cancelButton.bounds(6, 6, cancelW, 18);
        screen.button(g, cancelButton, mx, my);

        int saveW = Math.max(70, UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.save"), Icon.SAVE));
        int overwriteW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.overwrite"), null);
        saveButton.loading = saving;
        saveButton.bounds(width - 8 - saveW, 6, saveW, 18);
        overwriteButton.bounds(saveButton.x - 6 - overwriteW, 6, overwriteW, 18);
        resetButton.bounds(overwriteButton.x - 14 - 18, 6, 18, 18);
        undoButton.bounds(resetButton.x - 4 - 18, 6, 18, 18);
        screen.button(g, saveButton, mx, my);
        screen.button(g, overwriteButton, mx, my);
        screen.button(g, resetButton, mx, my);
        screen.button(g, undoButton, mx, my);

        int titleX = cancelButton.x + cancelW + 8;
        Component title = ScreenshotsScreen.tr("editor.title").withStyle(s -> s.withBold(true));
        UiRender.text(g, font(), title, titleX, 11, Theme.TEXT);
        int nameX = titleX + font().width(title) + 6;
        UiRender.text(g, font(), UiRender.ellipsize(font(), shot.name(), undoButton.x - nameX - 10), nameX, 11, Theme.TEXT_MUTED);
    }

    private void drawBottomBar(Gfx g, int mx, int my, int width, int height) {
        int y = height - ScreenshotsScreen.VIEW_BOTTOM + 11;
        int toolW = 24;

        // Width of the whole group, so it can be centered.
        int groupW = toolW * 2 + 4 + 14;
        String hint = null;
        String selectionSize = null;
        int applyW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.apply_crop"), Icon.CHECK);
        int clearW = UiButton.widthFor(font(), ScreenshotsScreen.tr("editor.clear_selection"), null);
        if (tool == Tool.BRUSH) {
            groupW += COLORS.length * 17 - 3 + 14 + BRUSH_SIZES.length * 21 - 3;
        } else if (hasSelection) {
            int[] r = selectionRect();
            selectionSize = r[2] + " × " + r[3];
            groupW += font().width(selectionSize) + 8 + applyW + 4 + clearW;
        } else {
            hint = ScreenshotsScreen.trs("editor.crop_hint");
            groupW += font().width(hint);
        }
        int x = (width - groupW) / 2;

        drawToolTile(g, Tool.BRUSH, Icon.PENCIL, x, y, toolW, mx, my, ScreenshotsScreen.trs("editor.tool.brush"));
        drawToolTile(g, Tool.CROP, Icon.CROP, x + toolW + 4, y, toolW, mx, my, ScreenshotsScreen.trs("editor.tool.crop"));
        x += toolW * 2 + 4 + 7;
        UiRender.fill(g, x, y + 2, x + 1, y + 16, Theme.BORDER_STRONG);
        x += 7;

        if (tool == Tool.BRUSH) {
            for (int c : COLORS) {
                boolean selected = c == color;
                boolean hovered = UiRender.inside(mx, my, x, y + 2, 14, 14);
                if (selected) UiRender.roundBorder(g, x - 2, y, 18, 18, 3, Theme.ACCENT_HOVER);
                UiRender.card(g, x, y + 2, 14, 14, 2, c, hovered ? Theme.TEXT : Theme.BORDER_STRONG);
                int pick = c;
                hits.add(x, y + 2, 14, 14, () -> {
                    UiButton.playClick();
                    color = pick;
                });
                x += 17;
            }
            x += 11;
            for (int i = 0; i < BRUSH_SIZES.length; i++) {
                boolean selected = i == brush;
                boolean hovered = UiRender.inside(mx, my, x, y, 18, 18);
                UiRender.card(g, x, y, 18, 18, 3, selected ? Theme.SURFACE_ACTIVE : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
                        selected ? Theme.ACCENT : Theme.BORDER);
                int d = BRUSH_SIZES[i] + 1;
                UiRender.roundRect(g, x + 9 - d / 2, y + 9 - d / 2, d, d, d / 2, selected ? Theme.TEXT : Theme.TEXT_SECONDARY);
                int pick = i;
                hits.add(x, y, 18, 18, () -> {
                    UiButton.playClick();
                    brush = pick;
                });
                if (hovered) screen.tip(ScreenshotsScreen.trs("editor.size." + i));
                x += 21;
            }
        } else if (selectionSize != null) {
            UiRender.text(g, font(), selectionSize, x, y + 5, Theme.TEXT_SECONDARY);
            x += font().width(selectionSize) + 8;
            applyCropButton.bounds(x, y, applyW, 18);
            screen.button(g, applyCropButton, mx, my);
            x += applyW + 4;
            clearSelectionButton.bounds(x, y, clearW, 18);
            screen.button(g, clearSelectionButton, mx, my);
        } else {
            UiRender.text(g, font(), hint, x, y + 5, Theme.TEXT_MUTED);
        }

        if (ready) {
            String zoom = view.isZoomed() ? Math.round(view.scale() * ScreenshotsScreen.guiScale() * 100) + "%" : ScreenshotsScreen.trs("zoom.fit");
            int zw = font().width(zoom) + 10;
            int zx = 10, zy = y + 2;
            boolean zoomHovered = UiRender.inside(mx, my, zx, zy, zw, 14);
            UiRender.card(g, zx, zy, zw, 14, 3, zoomHovered && view.isZoomed() ? Theme.SURFACE_HOVER : Theme.SURFACE, Theme.BORDER);
            UiRender.text(g, font(), zoom, zx + 5, zy + 3, Theme.TEXT_SECONDARY);
            if (view.isZoomed()) hits.add(zx, zy, zw, 14, view::reset);
            if (zoomHovered) screen.tip(ScreenshotsScreen.trs(view.isZoomed() ? "zoom.reset" : "editor.zoom_hint"));
        }
    }

    private void drawToolTile(Gfx g, Tool tile, Icon icon, int x, int y, int w, int mx, int my, String tooltip) {
        boolean selected = tool == tile;
        boolean hovered = UiRender.inside(mx, my, x, y, w, 18);
        UiRender.card(g, x, y, w, 18, 3, selected ? Theme.ACCENT_DIM : hovered ? Theme.SURFACE_HOVER : Theme.SURFACE,
                selected ? Theme.ACCENT : Theme.BORDER);
        icon.drawCentered(g, x + w / 2, y + 9, 1, selected ? Theme.TEXT : Theme.TEXT_SECONDARY);
        hits.add(x, y, w, 18, () -> {
            UiButton.playClick();
            selectTool(tile);
        });
        if (hovered) screen.tip(tooltip);
    }

    private void selectTool(Tool next) {
        tool = next;
        drawing = null;
        clearSelection();
    }

    private void drawStrokes(Gfx g, int areaX, int areaY, int areaW, int areaH) {
        int x0 = Math.max(areaX, (int) Math.floor(view.left()));
        int y0 = Math.max(areaY, (int) Math.floor(view.top()));
        int x1 = Math.min(areaX + areaW, (int) Math.ceil(view.left() + view.width()));
        int y1 = Math.min(areaY + areaH, (int) Math.ceil(view.top() + view.height()));
        if (x1 <= x0 || y1 <= y0) return;
        g.enableScissor(x0, y0, x1, y1);
        for (Op op : ops) {
            if (op instanceof Stroke stroke) drawStroke(g, stroke, x0, y0, x1, y1);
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
        if (button == 0 && clickButtons(mx, my)) return true;
        if (!ready || saving || !view.areaContains(mx, my)) return false;
        if (button != 0) {
            panning = true;
            return true;
        }
        if (tool == Tool.BRUSH) {
            if (!view.imageContains(mx, my)) return true;
            drawing = new Stroke(color, BRUSH_SIZES[brush] / view.scale());
            drawing.add(imageX(mx), imageY(my));
            ops.add(drawing);
        } else {
            selecting = true;
            hasSelection = false;
            selX0 = selX1 = clampX(imageX(mx));
            selY0 = selY1 = clampY(imageY(my));
        }
        return true;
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
            return true;
        }
        if (selecting) {
            selX1 = clampX(imageX(mx));
            selY1 = clampY(imageY(my));
            int[] r = selectionRect();
            hasSelection = r[2] >= MIN_CROP && r[3] >= MIN_CROP;
            return true;
        }
        return false;
    }

    void mouseReleased(double mx, double my, int button) {
        panning = false;
        drawing = null;
        if (selecting) {
            selecting = false;
            int[] r = selectionRect();
            hasSelection = r[2] >= MIN_CROP && r[3] >= MIN_CROP;
        }
    }

    boolean scroll(double mx, double my, double amount) {
        if (ready && amount != 0 && view.areaContains(mx, my)) view.zoomAt(mx, my, (float) Math.pow(1.25, amount));
        return true;
    }

    private static boolean controlDown() {
        //? if >=1.21.9 {
        return Minecraft.getInstance().hasControlDown();
        //?} else {
        /*return Screen.hasControlDown();
        *///?}
    }

    boolean key(int key) {
        if (key == InputConstants.KEY_Z && controlDown()) {
            undo();
            return true;
        }
        if ((key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) && hasSelection) {
            applyCrop();
            return true;
        }
        if (key == InputConstants.KEY_B) {
            selectTool(Tool.BRUSH);
            return true;
        }
        if (key == InputConstants.KEY_C && !controlDown()) {
            selectTool(Tool.CROP);
            return true;
        }
        if (key == InputConstants.KEY_0 || key == InputConstants.KEY_NUMPAD0) {
            view.reset();
            return true;
        }
        return false;
    }
}
