package net.craftproxy.mod.legacy.mc.client;

import org.lwjgl.input.Mouse;

public final class MouseHandler {
    public double xpos() {
        return Mouse.getX();
    }

    public double ypos() {
        return Mouse.getY();
    }
}
