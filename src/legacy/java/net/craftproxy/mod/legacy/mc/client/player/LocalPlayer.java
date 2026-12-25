package net.craftproxy.mod.legacy.mc.client.player;

import net.craftproxy.mod.legacy.ChatText;
import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;
import net.craftproxy.mod.legacy.mc.sounds.SoundEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;

public record LocalPlayer(EntityPlayerSP entity) {
    public void displayClientMessage(Component message, boolean overlay) {
        if (overlay) Minecraft.getMinecraft().ingameGUI.setRecordPlaying(ChatText.convert(message), false);
        else entity.addChatMessage(ChatText.convert(message));
    }

    public java.util.UUID getUUID() {
        return entity.getUniqueID();
    }

    public void playSound(SoundEvent sound, float volume, float pitch) {
        entity.playSound(sound.name, volume, pitch);
    }

    public ResourceLocation getSkinTextureLocation() {
        return ResourceLocation.of(entity.getLocationSkin());
    }

    public String getModelName() {
        return entity.getSkinType();
    }

    public float getYRot() {
        return entity.rotationYaw;
    }

    public float getXRot() {
        return entity.rotationPitch;
    }
}
