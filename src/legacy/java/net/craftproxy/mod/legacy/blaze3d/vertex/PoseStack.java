package net.craftproxy.mod.legacy.blaze3d.vertex;

import net.minecraft.client.renderer.GlStateManager;

public final class PoseStack {
    public void pushPose() {
        GlStateManager.pushMatrix();
    }

    public void popPose() {
        GlStateManager.popMatrix();
    }

    public void translate(double x, double y, double z) {
        GlStateManager.translate(x, y, z);
    }

    public void scale(float x, float y, float z) {
        GlStateManager.scale(x, y, z);
    }
}
