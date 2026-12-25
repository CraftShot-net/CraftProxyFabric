package net.craftproxy.mod.legacy.mc.client.resources.sounds;

import net.craftproxy.mod.legacy.mc.sounds.SoundEvent;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.PositionedSound;
import net.minecraft.util.ResourceLocation;

public final class SimpleSoundInstance extends PositionedSound {
    private SimpleSoundInstance(SoundEvent sound, float pitch, float volume) {
        super(new ResourceLocation(sound.name));
        this.pitch = pitch;
        this.volume = volume;
        this.attenuationType = ISound.AttenuationType.NONE;
    }

    public static SimpleSoundInstance forUI(SoundEvent sound, float pitch, float volume) {
        return new SimpleSoundInstance(sound, pitch, volume);
    }
}
