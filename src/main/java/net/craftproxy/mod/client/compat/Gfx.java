package net.craftproxy.mod.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=26.1 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
//import net.minecraft.client.gui.GuiGraphics;
//?}
//? if >=26.4 {
import net.minecraft.client.gui.GuiPipeline;
//?} else if >=1.21.6 {
//import net.minecraft.client.renderer.RenderPipelines;
//?} else {
//import com.mojang.blaze3d.systems.RenderSystem;
//?}
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * Wraps the GUI drawing context so screens can use one drawing API on every version
 * (GuiGraphics before 26.1, GuiGraphicsExtractor since).
 */
public final class Gfx {
    //? if >=26.1 {
    public final GuiGraphicsExtractor raw;

    public Gfx(GuiGraphicsExtractor raw) {
        this.raw = raw;
    }
    //?} else {
    /*public final GuiGraphics raw;

    public Gfx(GuiGraphics raw) {
        this.raw = raw;
    }
    *///?}

    public void fill(int x0, int y0, int x1, int y1, int color) {
        raw.fill(x0, y0, x1, y1, color);
    }

    public void horizontalLine(int x0, int x1, int y, int color) {
        //? if >=26.1 {
        raw.horizontalLine(x0, x1, y, color);
        //?} else {
        //raw.hLine(x0, x1, y, color);
        //?}
    }

    public void text(Font font, String text, int x, int y, int color) {
        //? if >=26.1 {
        raw.text(font, text, x, y, color);
        //?} else {
        //raw.drawString(font, text, x, y, color);
        //?}
    }

    /** Draws text with or without the vanilla drop shadow. */
    public void text(Font font, String text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        raw.text(font, text, x, y, color, shadow);
        //?} else {
        //raw.drawString(font, text, x, y, color, shadow);
        //?}
    }

    public void text(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        raw.text(font, text, x, y, color, shadow);
        //?} else {
        //raw.drawString(font, text, x, y, color, shadow);
        //?}
    }

    public void text(Font font, Component text, int x, int y, int color, boolean shadow) {
        //? if >=26.1 {
        raw.text(font, text, x, y, color, shadow);
        //?} else {
        //raw.drawString(font, text, x, y, color, shadow);
        //?}
    }

    public void fillGradient(int x0, int y0, int x1, int y1, int colorTop, int colorBottom) {
        raw.fillGradient(x0, y0, x1, y1, colorTop, colorBottom);
    }

    public void centeredText(Font font, String text, int x, int y, int color) {
        //? if >=26.1 {
        raw.centeredText(font, text, x, y, color);
        //?} else {
        //raw.drawCenteredString(font, text, x, y, color);
        //?}
    }

    public void enableScissor(int x0, int y0, int x1, int y1) {
        raw.enableScissor(x0, y0, x1, y1);
    }

    public void disableScissor() {
        raw.disableScissor();
    }

    /**
     * Draws the region ({@code u}, {@code v}, {@code regionW} x {@code regionH}) of a
     * {@code texW} x {@code texH} texture scaled to {@code w} x {@code h} at ({@code x}, {@code y}).
     */
    public void blit(Identifier texture, int x, int y, float u, float v, int w, int h,
                     int regionW, int regionH, int texW, int texH) {
        //? if >=26.4 {
        raw.blit(GuiPipeline.TEXTURED, texture, x, y, u, v, w, h, regionW, regionH, texW, texH);
        //?} else if >=1.21.6 {
        //raw.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h, regionW, regionH, texW, texH);
        //?} else {
        /*RenderSystem.enableBlend();
        raw.blit(texture, x, y, w, h, u, v, regionW, regionH, texW, texH);
        *///?}
    }

    // --- Drawing in screen pixels ---

    /** Screen pixels per GUI unit. */
    public static int pixelScale() {
        return Math.max(1, (int) Math.round((double) Minecraft.getInstance().getWindow().getGuiScale()));
    }

    /** Until {@link #popPixels}, coordinates are screen pixels: GUI coordinates times {@code scale}. */
    public void pushPixels(int scale) {
        //? if >=1.21.6 {
        raw.pose().pushMatrix();
        raw.pose().scale(1.0F / scale, 1.0F / scale);
        //?} else {
        /*raw.pose().pushPose();
        raw.pose().scale(1.0F / scale, 1.0F / scale, 1.0F);
        *///?}
    }

    public void popPixels() {
        //? if >=1.21.6 {
        raw.pose().popMatrix();
        //?} else {
        //raw.pose().popPose();
        //?}
    }

    /** Draws a region of a square texture unscaled, multiplied with {@code color}. */
    public void blitTinted(Identifier texture, int x, int y, int u, int v, int w, int h, int texSize, int color) {
        //? if >=26.4 {
        raw.blit(GuiPipeline.TEXTURED, texture, x, y, u, v, w, h, w, h, texSize, texSize, color);
        //?} else if >=1.21.6 {
        //raw.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h, w, h, texSize, texSize, color);
        //?} else {
        /*RenderSystem.enableBlend();
        raw.setColor(((color >> 16) & 0xFF) / 255.0F, ((color >> 8) & 0xFF) / 255.0F, (color & 0xFF) / 255.0F, (color >>> 24) / 255.0F);
        raw.blit(texture, x, y, w, h, u, v, w, h, texSize, texSize);
        raw.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        *///?}
    }
}
