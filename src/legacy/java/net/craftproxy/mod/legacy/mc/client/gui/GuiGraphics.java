package net.craftproxy.mod.legacy.mc.client.gui;

import net.craftproxy.mod.legacy.blaze3d.vertex.PoseStack;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;
import net.craftproxy.mod.legacy.mc.util.FormattedCharSequence;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

import java.util.ArrayDeque;
import java.util.Deque;

/** 2D drawing with the methods of newer versions. Coordinates are GUI units. */
public final class GuiGraphics {
    private static int scale = 2;

    private final PoseStack pose = new PoseStack();
    private final Deque<int[]> scissors = new ArrayDeque<>();
    private float red = 1, green = 1, blue = 1, alpha = 1;

    public GuiGraphics() {
        updateScale();
    }

    /** Screen pixels per GUI unit. */
    public static int scale() {
        return scale;
    }

    public static void updateScale() {
        scale = Math.max(1, new ScaledResolution(Minecraft.getMinecraft()).getScaleFactor());
    }

    // --- State ---

    /** Blending on, and no alpha test: it would cut off the soft edges of letters and rounded corners. */
    private static void begin() {
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.disableAlpha();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(1, 1, 1, 1);
    }

    /** Back to what Minecraft's own GUI code expects. */
    private static void end() {
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();
        GlStateManager.enableCull();
        GlStateManager.enableDepth();
        GlStateManager.color(1, 1, 1, 1);
    }

    private static WorldRenderer vertex(WorldRenderer out, double x, double y) {
        return out.pos(x, y, 0);
    }

    private static void color(WorldRenderer out, int argb) {
        out.color(argb >> 16 & 0xFF, argb >> 8 & 0xFF, argb & 0xFF, argb >>> 24).endVertex();
    }

    static void quad(float x0, float y0, float x1, float y1, int color) {
        gradient(x0, y0, x1, y1, color, color);
    }

    private static void gradient(float x0, float y0, float x1, float y1, int top, int bottom) {
        begin();
        GlStateManager.disableTexture2D();
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        WorldRenderer out = Tessellator.getInstance().getWorldRenderer();
        out.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        color(vertex(out, x0, y1), bottom);
        color(vertex(out, x1, y1), bottom);
        color(vertex(out, x1, y0), top);
        color(vertex(out, x0, y0), top);
        Tessellator.getInstance().draw();
        GlStateManager.shadeModel(GL11.GL_FLAT);
        end();
    }

    /** @param slant how far the top is moved right, for italic text */
    public static void texturedQuad(int texture, float x, float y, float w, float h,
                                    float u0, float v0, float u1, float v1, int color, float slant) {
        begin();
        GlStateManager.enableTexture2D();
        GlStateManager.bindTexture(texture);
        WorldRenderer out = Tessellator.getInstance().getWorldRenderer();
        out.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX_COLOR);
        color(vertex(out, x, y + h).tex(u0, v1), color);
        color(vertex(out, x + w, y + h).tex(u1, v1), color);
        color(vertex(out, x + w + slant, y).tex(u1, v0), color);
        color(vertex(out, x + slant, y).tex(u0, v0), color);
        Tessellator.getInstance().draw();
        end();
    }

    // --- Shapes ---

    public PoseStack pose() {
        return pose;
    }

    public void fill(int x0, int y0, int x1, int y1, int color) {
        quad(Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), color);
    }

    public void fillGradient(int x0, int y0, int x1, int y1, int top, int bottom) {
        gradient(x0, y0, x1, y1, top, bottom);
    }

    public void hLine(int x0, int x1, int y, int color) {
        fill(Math.min(x0, x1), y, Math.max(x0, x1) + 1, y + 1, color);
    }

    public void setColor(float red, float green, float blue, float alpha) {
        this.red = red;
        this.green = green;
        this.blue = blue;
        this.alpha = alpha;
    }

    public void blit(ResourceLocation texture, int x, int y, int w, int h, float u, float v,
                     int regionW, int regionH, int texW, int texH) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        int id = Minecraft.getMinecraft().getTextureManager().getTexture(texture).getGlTextureId();
        int color = Math.round(alpha * 255) << 24 | Math.round(red * 255) << 16 | Math.round(green * 255) << 8 | Math.round(blue * 255);
        texturedQuad(id, x, y, w, h, u / texW, v / texH, (u + regionW) / texW, (v + regionH) / texH, color, 0);
    }

    // --- Text ---

    public int drawString(Font font, String text, int x, int y, int color) {
        return drawString(font, text, x, y, color, true);
    }

    public int drawString(Font font, String text, int x, int y, int color, boolean shadow) {
        if (text == null) return x;
        font.draw(text, x, y, color, shadow);
        return x + font.width(text);
    }

    public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        font.draw(text, x, y, color, shadow);
        return x + font.width(text);
    }

    public int drawString(Font font, Component text, int x, int y, int color, boolean shadow) {
        return drawString(font, Font.sequence(text), x, y, color, shadow);
    }

    public void drawCenteredString(Font font, String text, int x, int y, int color) {
        drawString(font, text, x - font.width(text) / 2, y, color);
    }

    // --- Clipping ---

    /** Clips to the area and to every area that is still active. */
    public void enableScissor(int x0, int y0, int x1, int y1) {
        int[] area = {x0, y0, x1, y1};
        int[] outer = scissors.peek();
        if (outer != null) {
            area = new int[]{Math.max(x0, outer[0]), Math.max(y0, outer[1]), Math.min(x1, outer[2]), Math.min(y1, outer[3])};
        }
        scissors.push(area);
        apply(area);
    }

    public void disableScissor() {
        scissors.pop();
        int[] outer = scissors.peek();
        if (outer != null) apply(outer);
        else GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    private static void apply(int[] area) {
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(area[0] * scale, Minecraft.getMinecraft().displayHeight - area[3] * scale,
                Math.max(0, area[2] - area[0]) * scale, Math.max(0, area[3] - area[1]) * scale);
    }
}
