package net.craftproxy.mod.legacy.mc.network.chat;

import net.craftproxy.mod.legacy.mc.client.gui.Font;
import net.craftproxy.mod.legacy.mc.util.FormattedCharSequence;

import java.util.List;
import java.util.function.BiConsumer;

/** Text with styles. Only {@link MutableComponent} implements it. */
public interface Component {
    static MutableComponent literal(String text) {
        return new MutableComponent(MutableComponent.Kind.LITERAL, text);
    }

    static MutableComponent translatable(String key, Object... args) {
        return new MutableComponent(MutableComponent.Kind.TRANSLATABLE, key, args);
    }

    static MutableComponent keybind(String name) {
        return new MutableComponent(MutableComponent.Kind.KEYBIND, name);
    }

    static MutableComponent empty() {
        return literal("");
    }

    String getString();

    Style getStyle();

    Object getContents();

    List<Component> getSiblings();

    MutableComponent copy();

    default FormattedCharSequence getVisualOrderText() {
        return Font.sequence(this);
    }

    /** Every part of the text with its complete style, in order. */
    void visit(BiConsumer<Style, String> visitor, Style parent);
}
