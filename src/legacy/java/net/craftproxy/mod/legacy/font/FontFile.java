package net.craftproxy.mod.legacy.font;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reads the same {@code assets/craftproxy/font/*.json} files as newer Minecraft versions: "ttf" and "bitmap" providers. */
final class FontFile {
    private interface Provider {
        /** {@code null} when the provider has no such character. */
        Glyph create(int codePoint);
    }

    private static final Map<String, Font> TTF = new HashMap<>();

    private final List<Provider> providers = new ArrayList<>();
    private final Map<Integer, Optional<Glyph>> glyphs = new HashMap<>();

    static FontFile load(String name) {
        FontFile font = new FontFile();
        try (InputStream in = open("font/" + name + ".json")) {
            JsonObject json = new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            for (JsonElement element : json.getAsJsonArray("providers")) {
                JsonObject provider = element.getAsJsonObject();
                switch (provider.get("type").getAsString()) {
                    case "ttf" -> font.providers.add(new Ttf(provider));
                    case "bitmap" -> font.providers.add(new Bitmap(provider));
                    default -> {
                        // "reference" to Minecraft's font: Glyphs falls back to it anyway
                    }
                }
            }
        } catch (IOException | FontFormatException | RuntimeException e) {
            System.err.println("[CraftProxy] Could not load the font " + name + ": " + e);
        }
        return font;
    }

    private static InputStream open(String path) throws IOException {
        InputStream in = FontFile.class.getResourceAsStream("/assets/craftproxy/" + path);
        if (in == null) throw new FileNotFoundException(path);
        return in;
    }

    private static String path(JsonObject provider) {
        String file = provider.get("file").getAsString();
        return file.substring(file.indexOf(':') + 1);
    }

    Glyph glyph(int codePoint) {
        return glyphs.computeIfAbsent(codePoint, c -> {
            for (Provider provider : providers) {
                Glyph glyph = provider.create(c);
                if (glyph != null) return Optional.of(glyph);
            }
            return Optional.empty();
        }).orElse(null);
    }

    /** A part of a texture; {@code left}, {@code top}, {@code w} and {@code h} are GUI units. */
    private record TextureGlyph(int texture, float advance, float left, float top, float w, float h,
                                float u0, float v0, float u1, float v1) implements Glyph {
        @Override
        public void draw(float x, float y, int color, boolean italic) {
            if (w == 0) return;
            // On a whole screen pixel, otherwise the letter gets blurry or loses a row
            float scale = GuiGraphics.scale();
            float x0 = Math.round((x + left) * scale) / scale;
            GuiGraphics.texturedQuad(texture, x0, y + top, w, h, u0, v0, u1, v1, color, italic ? 1.5F : 0);
        }
    }

    /** Smooth letters, painted with Java's font renderer into shared textures when they are first used. */
    private static final class Ttf implements Provider {
        private static final int PAGE = 512;

        private final Font font;
        private final float oversample;
        private final float shiftX, shiftY;
        private final FontRenderContext context = new FontRenderContext(null, true, true);
        private DynamicTexture page;
        private int nextX, nextY, rowHeight;

        Ttf(JsonObject json) throws IOException, FontFormatException {
            this.oversample = json.has("oversample") ? json.get("oversample").getAsFloat() : 1;
            JsonArray shift = json.getAsJsonArray("shift");
            this.shiftX = shift == null ? 0 : shift.get(0).getAsFloat();
            this.shiftY = shift == null ? 0 : shift.get(1).getAsFloat();
            String path = path(json);
            Font base = TTF.get(path);
            if (base == null) {
                // The file is assets/<ns>/font/<path>
                try (InputStream in = open("font/" + path)) {
                    base = Font.createFont(Font.TRUETYPE_FONT, in);
                }
                TTF.put(path, base);
            }
            this.font = base.deriveFont(json.get("size").getAsFloat() * oversample);
        }

        @Override
        public Glyph create(int codePoint) {
            if (!font.canDisplay(codePoint) || Character.isISOControl(codePoint)) return null;
            GlyphVector vector = font.createGlyphVector(context, Character.toChars(codePoint));
            float advance = vector.getGlyphMetrics(0).getAdvanceX() / oversample;
            Rectangle2D bounds = vector.getVisualBounds();
            if (bounds.isEmpty()) return new TextureGlyph(0, advance, 0, 0, 0, 0, 0, 0, 0, 0);

            int x = (int) Math.floor(bounds.getMinX()) - 1;
            int y = (int) Math.floor(bounds.getMinY()) - 1;
            int w = (int) Math.ceil(bounds.getMaxX()) + 1 - x;
            int h = (int) Math.ceil(bounds.getMaxY()) + 1 - y;
            BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(Color.WHITE);
            g.translate(-x, -y);
            g.fill(vector.getOutline());
            g.dispose();

            place(image);
            float u = nextX / (float) PAGE, v = nextY / (float) PAGE;
            Glyph glyph = new TextureGlyph(page.getGlTextureId(), advance, x / oversample + shiftX, 7 + y / oversample + shiftY,
                    w / oversample, h / oversample, u, v, u + w / (float) PAGE, v + h / (float) PAGE);
            nextX += w + 1;
            return glyph;
        }

        /** Copies the letter to the next free spot, on a new page when this one is full. */
        private void place(BufferedImage image) {
            int w = image.getWidth(), h = image.getHeight();
            if (nextX + w > PAGE) {
                nextX = 0;
                nextY += rowHeight + 1;
                rowHeight = 0;
            }
            if (page == null || nextY + h > PAGE) {
                page = new DynamicTexture(PAGE, PAGE);
                nextX = nextY = rowHeight = 0;
            }
            rowHeight = Math.max(rowHeight, h);
            int[] pixels = page.getTextureData();
            for (int row = 0; row < h; row++) image.getRGB(0, row, w, 1, pixels, (nextY + row) * PAGE + nextX, PAGE);
            page.updateDynamicTexture();
        }
    }

    /** Pictures in a grid, one per character (emoji, badges). */
    private static final class Bitmap implements Provider {
        private final BufferedImage image;
        private final float height, ascent;
        private final int cellW, cellH;
        private final Map<Integer, int[]> cells = new HashMap<>();
        private DynamicTexture texture;

        Bitmap(JsonObject json) throws IOException {
            try (InputStream in = open("textures/" + path(json))) {
                this.image = ImageIO.read(in);
            }
            this.height = json.has("height") ? json.get("height").getAsFloat() : 8;
            this.ascent = json.get("ascent").getAsFloat();
            JsonArray rows = json.getAsJsonArray("chars");
            int columns = 1;
            for (int row = 0; row < rows.size(); row++) {
                int[] codePoints = rows.get(row).getAsString().codePoints().toArray();
                columns = Math.max(columns, codePoints.length);
                for (int column = 0; column < codePoints.length; column++) {
                    if (codePoints[column] != 0) cells.put(codePoints[column], new int[]{column, row});
                }
            }
            this.cellW = image.getWidth() / columns;
            this.cellH = image.getHeight() / rows.size();
        }

        @Override
        public Glyph create(int codePoint) {
            int[] cell = cells.get(codePoint);
            if (cell == null) return null;
            if (texture == null) texture = new DynamicTexture(image);
            int x = cell[0] * cellW, y = cell[1] * cellH;
            float scale = height / cellH;
            int used = usedWidth(x, y);
            float advance = (int) (0.5F + used * scale) + 1;
            return new TextureGlyph(texture.getGlTextureId(), advance, 0, 7 - ascent, cellW * scale, height,
                    x / (float) image.getWidth(), y / (float) image.getHeight(),
                    (x + cellW) / (float) image.getWidth(), (y + cellH) / (float) image.getHeight());
        }

        private int usedWidth(int x, int y) {
            for (int column = cellW - 1; column >= 0; column--) {
                for (int row = 0; row < cellH; row++) {
                    if (image.getRGB(x + column, y + row) >>> 24 != 0) return column + 1;
                }
            }
            return 0;
        }
    }
}
