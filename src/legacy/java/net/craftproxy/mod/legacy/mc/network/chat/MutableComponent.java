package net.craftproxy.mod.legacy.mc.network.chat;

import net.craftproxy.mod.legacy.mc.ChatFormatting;
import net.craftproxy.mod.legacy.mc.client.resources.language.I18n;
import net.craftproxy.mod.legacy.mc.network.chat.contents.TranslatableContents;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;

public final class MutableComponent implements Component {
    enum Kind {
        LITERAL, TRANSLATABLE, KEYBIND
    }

    private final Kind kind;
    private final String value;
    private final Object[] args;
    private final List<Component> siblings = new ArrayList<>();
    private Style style = Style.EMPTY;

    MutableComponent(Kind kind, String value, Object... args) {
        this.kind = kind;
        this.value = value;
        this.args = args;
    }

    /** Text of this part alone, without its siblings. */
    private String content() {
        switch (kind) {
            case TRANSLATABLE:
                Object[] texts = new Object[args.length];
                for (int i = 0; i < args.length; i++) {
                    texts[i] = args[i] instanceof Component component ? component.getString() : args[i];
                }
                return I18n.get(value, texts);
            case KEYBIND:
                for (KeyBinding key : net.minecraft.client.Minecraft.getMinecraft().gameSettings.keyBindings) {
                    if (key.getKeyDescription().equals(value)) return GameSettings.getKeyDisplayString(key.getKeyCode());
                }
                return value;
            default:
                return value;
        }
    }

    /** {@link TranslatableContents} of a translated text, otherwise the plain value. */
    @Override
    public Object getContents() {
        return kind == Kind.TRANSLATABLE ? new TranslatableContents(value, args) : value;
    }

    public MutableComponent append(Component sibling) {
        siblings.add(sibling);
        return this;
    }

    public MutableComponent append(String text) {
        return append(Component.literal(text));
    }

    public MutableComponent setStyle(Style style) {
        this.style = style;
        return this;
    }

    public MutableComponent withStyle(Style style) {
        this.style = style.applyTo(this.style);
        return this;
    }

    public MutableComponent withStyle(UnaryOperator<Style> change) {
        this.style = change.apply(this.style);
        return this;
    }

    public MutableComponent withStyle(ChatFormatting... formats) {
        for (ChatFormatting format : formats) style = style.applyFormat(format);
        return this;
    }

    @Override
    public String getString() {
        StringBuilder out = new StringBuilder(content());
        for (Component sibling : siblings) out.append(sibling.getString());
        return out.toString();
    }

    @Override
    public Style getStyle() {
        return style;
    }

    @Override
    public List<Component> getSiblings() {
        return siblings;
    }

    @Override
    public MutableComponent copy() {
        MutableComponent copy = new MutableComponent(kind, value, args);
        copy.style = style;
        copy.siblings.addAll(siblings);
        return copy;
    }

    @Override
    public void visit(BiConsumer<Style, String> visitor, Style parent) {
        Style own = style.applyTo(parent);
        String text = content();
        if (!text.isEmpty()) visitor.accept(own, text);
        for (Component sibling : siblings) sibling.visit(visitor, own);
    }
}
