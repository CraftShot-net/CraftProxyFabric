package net.craftproxy.mod.legacy.mc.client;

import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.sounds.SoundSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundCategory;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

public final class Options {
    /** Only read to see whether a key is held. */
    public final KeyMapping[] keyMappings = new KeyMapping[0];

    /** Name of the screenshot key, in the shape newer versions have. */
    public final ScreenshotKey keyScreenshot = new ScreenshotKey();

    public static final class ScreenshotKey {
        public Component getTranslatedKeyMessage() {
            return Component.literal(GameSettings.getKeyDisplayString(Minecraft.getMinecraft().gameSettings.keyBindScreenshot.getKeyCode()));
        }
    }

    /** This version has no slider for voices, so only the master volume counts. */
    public float getSoundSourceVolume(SoundSource source) {
        return source == SoundSource.MASTER ? Minecraft.getMinecraft().gameSettings.getSoundLevel(SoundCategory.MASTER) : 1.0F;
    }

    public static boolean anyKeyDown() {
        for (KeyBinding key : Minecraft.getMinecraft().gameSettings.keyBindings) if (key.isKeyDown()) return true;
        return false;
    }
}
