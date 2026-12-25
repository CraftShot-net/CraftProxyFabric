package net.craftproxy.mod.legacy.mc;

public enum ChatFormatting {
    BLACK('0', 0x000000), DARK_BLUE('1', 0x0000AA), DARK_GREEN('2', 0x00AA00), DARK_AQUA('3', 0x00AAAA),
    DARK_RED('4', 0xAA0000), DARK_PURPLE('5', 0xAA00AA), GOLD('6', 0xFFAA00), GRAY('7', 0xAAAAAA),
    DARK_GRAY('8', 0x555555), BLUE('9', 0x5555FF), GREEN('a', 0x55FF55), AQUA('b', 0x55FFFF),
    RED('c', 0xFF5555), LIGHT_PURPLE('d', 0xFF55FF), YELLOW('e', 0xFFFF55), WHITE('f', 0xFFFFFF),
    BOLD('l', -1), STRIKETHROUGH('m', -1), UNDERLINE('n', -1), ITALIC('o', -1), RESET('r', -1);

    public final char code;
    private final int color;

    ChatFormatting(char code, int color) {
        this.code = code;
        this.color = color;
    }

    /** RGB color, or {@code null} for a style such as bold. */
    public Integer getColor() {
        return color < 0 ? null : color;
    }

    public static ChatFormatting byCode(char code) {
        char lower = Character.toLowerCase(code);
        for (ChatFormatting value : values()) if (value.code == lower) return value;
        return null;
    }
}
