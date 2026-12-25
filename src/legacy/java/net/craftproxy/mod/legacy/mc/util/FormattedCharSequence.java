package net.craftproxy.mod.legacy.mc.util;

import net.craftproxy.mod.legacy.mc.network.chat.Style;

import java.util.List;

/** One line of styled characters. */
@FunctionalInterface
public interface FormattedCharSequence {
    FormattedCharSequence EMPTY = sink -> true;

    boolean accept(FormattedCharSink sink);

    static FormattedCharSequence forward(String text, Style style) {
        return text.isEmpty() ? EMPTY : sink -> {
            for (int i = 0; i < text.length(); ) {
                int codePoint = text.codePointAt(i);
                if (!sink.accept(i, style, codePoint)) return false;
                i += Character.charCount(codePoint);
            }
            return true;
        };
    }

    static FormattedCharSequence composite(FormattedCharSequence... parts) {
        return composite(List.of(parts));
    }

    static FormattedCharSequence composite(List<FormattedCharSequence> parts) {
        return sink -> {
            for (FormattedCharSequence part : parts) if (!part.accept(sink)) return false;
            return true;
        };
    }
}
