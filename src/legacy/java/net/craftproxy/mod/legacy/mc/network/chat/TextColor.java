package net.craftproxy.mod.legacy.mc.network.chat;

public final class TextColor {
    private final int value;

    private TextColor(int value) {
        this.value = value;
    }

    public static TextColor fromRgb(int rgb) {
        return new TextColor(rgb & 0xFFFFFF);
    }

    public int getValue() {
        return value;
    }
}
