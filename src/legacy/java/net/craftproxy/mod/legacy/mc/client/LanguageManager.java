package net.craftproxy.mod.legacy.mc.client;

import net.minecraft.client.Minecraft;

import java.util.Locale;

public final class LanguageManager {
    public String getSelected() {
        String code = Minecraft.getMinecraft().gameSettings.language;
        return code == null ? "en_us" : code.toLowerCase(Locale.ROOT);
    }
}
