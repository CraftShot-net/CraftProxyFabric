package net.craftproxy.mod.legacy.mc.network.chat;

public final class HoverEvent {
    public static final class Action<T> {
        public static final Action<Component> SHOW_TEXT = new Action<>();
    }

    private final Component text;

    public HoverEvent(Action<Component> action, Component text) {
        this.text = text;
    }

    public Component getText() {
        return text;
    }
}
