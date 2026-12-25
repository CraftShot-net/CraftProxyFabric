package net.craftproxy.mod.legacy.mc.network.chat.contents;

public final class TranslatableContents {
    private final String key;
    private final Object[] args;

    public TranslatableContents(String key, Object[] args) {
        this.key = key;
        this.args = args;
    }

    public String getKey() {
        return key;
    }

    public Object[] getArgs() {
        return args;
    }
}
