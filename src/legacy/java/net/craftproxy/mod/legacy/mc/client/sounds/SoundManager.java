package net.craftproxy.mod.legacy.mc.client.sounds;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;

public final class SoundManager {
    public void play(ISound sound) {
        Minecraft.getMinecraft().getSoundHandler().playSound(sound);
    }
}
