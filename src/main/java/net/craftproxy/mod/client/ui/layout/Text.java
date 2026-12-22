package net.craftproxy.mod.client.ui.layout;

import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiFont;
import net.craftproxy.mod.client.ui.UiRender;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.function.UnaryOperator;

/** Text in one line, shortened with "…" where it does not fit, or wrapped over several lines. */
public final class Text extends Node {
    /** Height of a line without the space to the next one. */
    static final int LINE = 8;
    private static final int LINE_STEP = 10;

    private final MutableComponent text;
    private UnaryOperator<Style> style = s -> s;
    private int color = Theme.TEXT;
    private boolean wrap, centered;
    private int height = LINE;

    private int splitWidth = -1;
    private List<FormattedCharSequence> lines;

    Text(Component text) {
        this.text = text.copy();
    }

    public Text color(int color) {
        this.color = color;
        return this;
    }

    public Text secondary() {
        return color(Theme.TEXT_SECONDARY);
    }

    public Text muted() {
        return color(Theme.TEXT_MUTED);
    }

    public Text bold() {
        return style(UiFont::bold);
    }

    public Text small() {
        return style(UiFont::small);
    }

    /** Large heading of a window or page. */
    public Text title() {
        this.height = LINE + Space.XS;
        return style(UiFont::title);
    }

    private Text style(UnaryOperator<Style> style) {
        this.style = style;
        return this;
    }

    public Text wrap() {
        this.wrap = true;
        return this;
    }

    public Text centered() {
        this.centered = true;
        return this;
    }

    @Override
    public Text grow() {
        super.grow();
        return this;
    }

    private Component styled() {
        return text.copy().withStyle(style);
    }

    private List<FormattedCharSequence> lines(Ui ui, int w) {
        if (lines == null || splitWidth != w) {
            lines = ui.font.split(styled(), Math.max(1, w));
            splitWidth = w;
        }
        return lines;
    }

    @Override
    public int width(Ui ui) {
        return ui.font.width(styled());
    }

    @Override
    public int height(Ui ui, int w) {
        return wrap ? Math.max(1, lines(ui, w).size()) * LINE_STEP - (LINE_STEP - LINE) : height;
    }

    @Override
    protected void paint(Ui ui, int x, int y, int w, int h) {
        if (wrap) {
            for (FormattedCharSequence line : lines(ui, w)) {
                UiRender.text(ui.g, ui.font, line, centered ? x + (w - ui.font.width(line)) / 2 : x, y, color);
                y += LINE_STEP;
            }
            return;
        }
        // The letters of the large font start higher in their line
        if (height > LINE) y += Space.XS;
        Component line = styled();
        int lineW = ui.font.width(line);
        // Text of several differently styled parts is not shortened: that would lose the styles.
        if (lineW > w && text.getSiblings().isEmpty()) {
            String full = text.getString();
            int end = full.length();
            do {
                line = Component.literal(full.substring(0, end).trim() + "…").withStyle(style);
                lineW = ui.font.width(line);
            } while (lineW > w && --end > 0);
            if (lineW > w) return;
        }
        UiRender.text(ui.g, ui.font, line, centered ? x + (w - lineW) / 2 : x, y, color);
    }
}
