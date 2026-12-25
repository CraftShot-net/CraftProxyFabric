package net.craftproxy.mod.legacy;

import net.craftproxy.mod.legacy.mc.network.chat.Component;
import net.craftproxy.mod.legacy.mc.network.chat.Style;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

/** Converts text of the mod to Minecraft's own chat text. */
public final class ChatText {
    /** Client command that copies its argument: this version has no click action for the clipboard. */
    public static final String COPY_COMMAND = "/craftproxy copy ";

    private ChatText() {
    }

    public static IChatComponent convert(Component text) {
        ChatComponentText out = new ChatComponentText("");
        text.visit((style, part) -> out.appendSibling(new ChatComponentText(part).setChatStyle(convert(style))), Style.EMPTY);
        return out;
    }

    private static ChatStyle convert(Style style) {
        ChatStyle out = new ChatStyle();
        if (style.getColor() != null) out.setColor(nearest(style.getColor().getValue()));
        if (style.isBold()) out.setBold(true);
        if (style.isItalic()) out.setItalic(true);
        if (style.isUnderlined()) out.setUnderlined(true);
        if (style.isStrikethrough()) out.setStrikethrough(true);
        if (style.getClickEvent() != null) {
            String value = style.getClickEvent().getValue();
            out.setChatClickEvent(switch (style.getClickEvent().getAction()) {
                case OPEN_URL -> new ClickEvent(ClickEvent.Action.OPEN_URL, value);
                case RUN_COMMAND -> new ClickEvent(ClickEvent.Action.RUN_COMMAND, value);
                case SUGGEST_COMMAND -> new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, value);
                case COPY_TO_CLIPBOARD -> new ClickEvent(ClickEvent.Action.RUN_COMMAND, COPY_COMMAND + value);
            });
        }
        if (style.getHoverEvent() != null) {
            out.setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, convert(style.getHoverEvent().getText())));
        }
        return out;
    }

    /** Chat only knows the 16 named colors. */
    private static EnumChatFormatting nearest(int rgb) {
        net.craftproxy.mod.legacy.mc.ChatFormatting best = net.craftproxy.mod.legacy.mc.ChatFormatting.WHITE;
        int bestDistance = Integer.MAX_VALUE;
        for (net.craftproxy.mod.legacy.mc.ChatFormatting format : net.craftproxy.mod.legacy.mc.ChatFormatting.values()) {
            if (format.getColor() == null) continue;
            int r = (format.getColor() >> 16 & 0xFF) - (rgb >> 16 & 0xFF);
            int g = (format.getColor() >> 8 & 0xFF) - (rgb >> 8 & 0xFF);
            int b = (format.getColor() & 0xFF) - (rgb & 0xFF);
            int distance = r * r + g * g + b * b;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = format;
            }
        }
        return EnumChatFormatting.valueOf(best.name());
    }
}
