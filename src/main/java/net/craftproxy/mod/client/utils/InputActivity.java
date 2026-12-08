package net.craftproxy.mod.client.utils;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * When the player last did something in the focused game window: moved the mouse, turned or
 * walked, held a key binding or switched screens. CraftShot uses it (through the presence
 * heartbeat) to skip phone pushes while the player is actively playing and sees the toasts anyway,
 * and to send them again once the player is AFK.
 */
public final class InputActivity {
    private static volatile long lastInputAt = System.currentTimeMillis();
    private static double lastMouseX = Double.NaN;
    private static double lastMouseY = Double.NaN;
    private static float lastYaw = Float.NaN;
    private static float lastPitch = Float.NaN;
    private static Object lastScreen;

    private InputActivity() {
    }

    /** Called every client tick. */
    public static void tick(Minecraft mc) {
        //? if >=26.4 {
        double mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
        //?} else {
        /*double mouseX = mc.mouseHandler.xpos();
        double mouseY = mc.mouseHandler.ypos();
        *///?}
        Object screen = ClientCompat.currentScreen();
        float yaw = mc.player != null ? mc.player.getYRot() : 0.0F;
        float pitch = mc.player != null ? mc.player.getXRot() : 0.0F;

        boolean active = mouseX != lastMouseX || mouseY != lastMouseY || screen != lastScreen
                || yaw != lastYaw || pitch != lastPitch;
        if (!active) {
            for (KeyMapping key : mc.options.keyMappings) {
                if (key.isDown()) {
                    active = true;
                    break;
                }
            }
        }
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        lastScreen = screen;
        lastYaw = yaw;
        lastPitch = pitch;

        // Changes while the window is in the background (e.g. a mob turning the player) are not the player.
        if (active && mc.isWindowActive()) touch();
    }

    /** Marks the player active now, e.g. on typing in one of the mod's screens. */
    public static void touch() {
        lastInputAt = System.currentTimeMillis();
    }

    /** Seconds since the last input. */
    public static long idleSeconds() {
        return Math.max(0L, (System.currentTimeMillis() - lastInputAt) / 1000L);
    }
}
