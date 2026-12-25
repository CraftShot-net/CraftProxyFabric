package net.craftproxy.mod.legacy.mc.util;

import net.craftproxy.mod.legacy.mc.network.chat.Style;

@FunctionalInterface
public interface FormattedCharSink {
    /** @return false to stop */
    boolean accept(int index, Style style, int codePoint);
}
