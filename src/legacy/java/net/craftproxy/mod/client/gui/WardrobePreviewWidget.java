package net.craftproxy.mod.client.gui;

import net.craftproxy.mod.client.compat.SkinData;
import net.craftproxy.mod.legacy.mc.client.gui.GuiGraphics;
import net.craftproxy.mod.legacy.mc.client.gui.components.AbstractWidget;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.util.function.Supplier;

/** Player model with skin and cape that turns with the mouse, drawn with the model of this version. */
public class WardrobePreviewWidget extends AbstractWidget {
    private static final float PIXEL = 0.0625F;
    private static final FloatBuffer AMBIENT = BufferUtils.createFloatBuffer(4);

    static {
        AMBIENT.put(new float[]{0.7F, 0.7F, 0.7F, 1}).flip();
    }

    private final ModelPlayer wideModel = model(false);
    private final ModelPlayer slimModel = model(true);
    private final Supplier<SkinData> skin;
    private final Supplier<ResourceLocation> cape;
    private float rotationX = -5;
    private float rotationY = 30;

    public WardrobePreviewWidget(int width, int height, Object models, Supplier<SkinData> skin, Supplier<ResourceLocation> cape) {
        super(0, 0, width, height, Component.empty());
        this.skin = skin;
        this.cape = cape;
    }

    private static ModelPlayer model(boolean slim) {
        ModelPlayer model = new ModelPlayer(0, slim);
        // Minecraft only moves the outer layer to its limbs while drawing a player; until then a sleeve floats behind
        ModelBase.copyModelAngles(model.bipedHead, model.bipedHeadwear);
        ModelBase.copyModelAngles(model.bipedBody, model.bipedBodyWear);
        ModelBase.copyModelAngles(model.bipedRightArm, model.bipedRightArmwear);
        ModelBase.copyModelAngles(model.bipedLeftArm, model.bipedLeftArmwear);
        ModelBase.copyModelAngles(model.bipedRightLeg, model.bipedRightLegwear);
        ModelBase.copyModelAngles(model.bipedLeftLeg, model.bipedLeftLegwear);
        return model;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        SkinData data = skin.get();
        if (data == null || data.texture() == null) return;
        ModelPlayer model = data.slim() ? slimModel : wideModel;
        float scale = 0.97F * getHeight() / 2.125F;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.pushMatrix();
        // Only the model sorts by depth; menus are painted one over the other
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.enableDepth();
        GlStateManager.depthMask(true);
        GlStateManager.disableCull();
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableAlpha();
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.translate(getX() + getWidth() / 2F, getY() + getHeight() / 2F, 150);
        GlStateManager.scale(scale, scale, -scale);
        light();
        GlStateManager.rotate(-rotationX, 1, 0, 0);
        GlStateManager.rotate(-rotationY, 0, 1, 0);
        // The model spans y = -0.5 (top of the head) to 1.5 (feet)
        GlStateManager.translate(0, -0.5F, 0);

        Minecraft.getMinecraft().getTextureManager().bindTexture(data.texture());
        for (ModelRenderer part : new ModelRenderer[]{model.bipedHead, model.bipedBody, model.bipedRightArm, model.bipedLeftArm,
                model.bipedRightLeg, model.bipedLeftLeg, model.bipedHeadwear, model.bipedBodyWear, model.bipedRightArmwear,
                model.bipedLeftArmwear, model.bipedRightLegwear, model.bipedLeftLegwear}) {
            part.render(PIXEL);
        }
        ResourceLocation texture = cape.get();
        if (texture != null) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
            GlStateManager.translate(0, 0, 0.125F);
            GlStateManager.rotate(6, 1, 0, 0);
            GlStateManager.rotate(180, 0, 1, 0);
            model.renderCape(PIXEL);
        }

        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableRescaleNormal();
        GlStateManager.enableCull();
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.disableDepth();
        GlStateManager.popMatrix();
        GL11.glPopAttrib();
        GlStateManager.color(1, 1, 1, 1);
    }

    /** From the front and above, like the player in the inventory, but brighter so the skin keeps its colors. */
    private static void light() {
        GlStateManager.pushMatrix();
        GlStateManager.scale(1, -1, 1);
        GlStateManager.rotate(135, 0, 1, 0);
        RenderHelper.enableStandardItemLighting();
        // Set again by Minecraft each time it turns its lighting on
        GL11.glLightModel(GL11.GL_LIGHT_MODEL_AMBIENT, AMBIENT);
        GlStateManager.popMatrix();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return button == 0 && isMouseOver(mouseX, mouseY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        rotationX = Math.max(-50, Math.min(50, rotationX - (float) dy * 2.5F));
        rotationY += (float) dx * 2.5F;
        return true;
    }
}
