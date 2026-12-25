package net.craftproxy.mod.legacy.mc.client;

import net.craftproxy.mod.legacy.blaze3d.platform.InputConstants;
import net.minecraft.client.settings.KeyBinding;

public class KeyMapping extends KeyBinding {
    public KeyMapping(String name, InputConstants.Type type, int key, String category) {
        super(name, key, category);
    }

    public boolean consumeClick() {
        return isPressed();
    }

    public boolean isDown() {
        return isKeyDown();
    }

    public boolean matches(int keyCode, int scanCode) {
        return keyCode != 0 && getKeyCode() == keyCode;
    }
}
