package net.craftproxy.mod.legacy.mc.client.gui.components;

import net.craftproxy.mod.legacy.mc.network.chat.Component;

public record Tooltip(Component text) {
    public static Tooltip create(Component text) {
        return new Tooltip(text);
    }
}
