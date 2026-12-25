package net.craftproxy.mod.legacy.mc.network.chat;

import net.craftproxy.mod.legacy.mc.ChatFormatting;
import net.craftproxy.mod.legacy.mc.resources.ResourceLocation;

/** Immutable text style; {@code null} values are inherited from the parent text. */
public final class Style {
    public static final ResourceLocation DEFAULT_FONT = new ResourceLocation("minecraft", "default");
    public static final Style EMPTY = new Style(null, null, null, null, null, null, null, null);

    private final TextColor color;
    private final Boolean bold, italic, underlined, strikethrough;
    private final ClickEvent click;
    private final HoverEvent hover;
    private final ResourceLocation font;

    private Style(TextColor color, Boolean bold, Boolean italic, Boolean underlined, Boolean strikethrough,
                  ClickEvent click, HoverEvent hover, ResourceLocation font) {
        this.color = color;
        this.bold = bold;
        this.italic = italic;
        this.underlined = underlined;
        this.strikethrough = strikethrough;
        this.click = click;
        this.hover = hover;
        this.font = font;
    }

    public Style withColor(TextColor color) {
        return new Style(color, bold, italic, underlined, strikethrough, click, hover, font);
    }

    public Style withColor(int rgb) {
        return withColor(TextColor.fromRgb(rgb));
    }

    public Style withColor(ChatFormatting format) {
        return applyFormat(format);
    }

    public Style withBold(Boolean value) {
        return new Style(color, value, italic, underlined, strikethrough, click, hover, font);
    }

    public Style withItalic(Boolean value) {
        return new Style(color, bold, value, underlined, strikethrough, click, hover, font);
    }

    public Style withUnderlined(Boolean value) {
        return new Style(color, bold, italic, value, strikethrough, click, hover, font);
    }

    public Style withStrikethrough(Boolean value) {
        return new Style(color, bold, italic, underlined, value, click, hover, font);
    }

    public Style withClickEvent(ClickEvent value) {
        return new Style(color, bold, italic, underlined, strikethrough, value, hover, font);
    }

    public Style withHoverEvent(HoverEvent value) {
        return new Style(color, bold, italic, underlined, strikethrough, click, value, font);
    }

    public Style withFont(ResourceLocation value) {
        return new Style(color, bold, italic, underlined, strikethrough, click, hover, value);
    }

    public Style applyFormat(ChatFormatting format) {
        return switch (format) {
            case BOLD -> withBold(true);
            case ITALIC -> withItalic(true);
            case UNDERLINE -> withUnderlined(true);
            case STRIKETHROUGH -> withStrikethrough(true);
            case RESET -> EMPTY.withFont(font);
            default -> withColor(TextColor.fromRgb(format.getColor()));
        };
    }

    /** This style, with everything it leaves open taken from {@code parent}. */
    public Style applyTo(Style parent) {
        return new Style(color != null ? color : parent.color, bold != null ? bold : parent.bold,
                italic != null ? italic : parent.italic, underlined != null ? underlined : parent.underlined,
                strikethrough != null ? strikethrough : parent.strikethrough, click != null ? click : parent.click,
                hover != null ? hover : parent.hover, font != null ? font : parent.font);
    }

    public TextColor getColor() {
        return color;
    }

    public boolean isBold() {
        return Boolean.TRUE.equals(bold);
    }

    public boolean isItalic() {
        return Boolean.TRUE.equals(italic);
    }

    public boolean isUnderlined() {
        return Boolean.TRUE.equals(underlined);
    }

    public boolean isStrikethrough() {
        return Boolean.TRUE.equals(strikethrough);
    }

    public ClickEvent getClickEvent() {
        return click;
    }

    public HoverEvent getHoverEvent() {
        return hover;
    }

    public ResourceLocation getFont() {
        return font != null ? font : DEFAULT_FONT;
    }
}
