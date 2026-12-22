package net.craftproxy.mod.client.ui.layout;

import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiTextField;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

/** Creates the building blocks of the CraftProxy screens. */
public final class Nodes {
    private static final int SWITCH_W = 22;
    private static final int SWITCH_H = 12;
    private static final int CHECKBOX = 12;
    /** Side length icons are drawn at, see {@link Icon}. */
    private static final int ICON = 9;
    /** Square buttons in list rows. */
    private static final int SMALL_BUTTON = 14;

    private Nodes() {
    }

    /** Free drawing inside the layout. */
    public interface Painter {
        void paint(Ui ui, int x, int y, int w, int h);
    }

    // --- Layout ---

    public static Box row(Node... children) {
        return new Box(true, children).gap(Space.M);
    }

    public static Box column(Node... children) {
        return new Box(false, children);
    }

    /** Empty space that pushes its neighbors apart. */
    public static Node spacer() {
        return custom(0, 0, (ui, x, y, w, h) -> {
        }).grow();
    }

    /** A node of fixed size (width 0: as wide as the column) with its own drawing code. */
    public static Node custom(int width, int height, Painter painter) {
        return new Node() {
            @Override
            public int width(Ui ui) {
                return width;
            }

            @Override
            public int height(Ui ui, int w) {
                return height;
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                painter.paint(ui, x, y, w, h);
            }
        };
    }

    // --- Content ---

    public static Text text(String text) {
        return new Text(Component.literal(text));
    }

    public static Text text(Component text) {
        return new Text(text);
    }

    public static Node icon(Icon icon, int color) {
        return custom(ICON, ICON, (ui, x, y, w, h) -> icon.drawCentered(ui.g, x + w / 2, y + h / 2, 1, color));
    }

    /** What an empty page shows in its middle; {@code subtitle} and {@code action} may be {@code null}. */
    public static Box emptyState(Icon icon, String title, String subtitle, Node action) {
        int size = ICON * 3;
        return column(
                spacer(),
                custom(size, size + Space.S, (ui, x, y, w, h) -> icon.drawCentered(ui.g, x + size / 2, y + size / 2, 3, Theme.TEXT_MUTED)),
                text(title).bold().color(Theme.TEXT_SECONDARY).wrap().centered(),
                subtitle == null ? null : text(subtitle).muted().wrap().centered(),
                action == null ? null : column(action).pad(0, Space.S, 0, 0),
                spacer()).gap(Space.S).centered();
    }

    /** Player head. */
    public static Node head(Identifier skin, int size) {
        return custom(size, size, (ui, x, y, w, h) -> UiRender.head(ui.g, skin, x, y, size, ui.surface));
    }

    /** Player head with a status dot on its corner. */
    public static Node head(Identifier skin, int size, int statusColor) {
        return custom(size, size, (ui, x, y, w, h) -> {
            UiRender.head(ui.g, skin, x, y, size, ui.surface);
            UiRender.statusDot(ui.g, x + size - 1, y + size - 1, size >= 20 ? 6 : 5, statusColor, ui.surface);
        });
    }

    public static Node dot(int color) {
        return custom(4, 4, (ui, x, y, w, h) -> UiRender.roundRect(ui.g, x, y, 4, 4, 2, color));
    }

    public static Node divider() {
        return custom(0, 0, (ui, x, y, w, h) -> UiRender.divider(ui.g, x, x + w, y, Theme.BORDER));
    }

    /** Red counter; {@code null} (nothing) for 0. */
    public static Node badge(int count) {
        if (count <= 0) return null;
        return new Node() {
            @Override
            public int width(Ui ui) {
                return UiRender.countBadgeWidth(ui.font, count);
            }

            @Override
            public int height(Ui ui, int w) {
                return 9;
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                UiRender.countBadge(ui.g, ui.font, count, x + w, y);
            }
        };
    }

    /** {@code node} with a red counter over its top right corner; without one for 0. */
    public static Node badged(Node node, int count) {
        if (count <= 0) return node;
        return new Node() {
            @Override
            public int width(Ui ui) {
                return node.width(ui);
            }

            @Override
            public int height(Ui ui, int w) {
                return node.height(ui, w);
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                node.draw(ui, x, y, w, h);
                UiRender.countBadge(ui.g, ui.font, count, x + w + Space.S, y - Space.XS);
            }
        };
    }

    public static Node spinner(int size, int color) {
        return custom(size, ICON, (ui, x, y, w, h) -> UiRender.spinner(ui.g, x + w / 2, y + h / 2, color));
    }

    /** Icon on a colored square, in place of an avatar. */
    public static Node iconTile(Icon icon, int size, int background, int color) {
        return custom(size, size, (ui, x, y, w, h) -> {
            UiRender.roundRect(ui.g, x, y, w, h, Space.RADIUS_M, background);
            icon.drawCentered(ui.g, x + w / 2, y + h / 2, size >= 20 ? 2 : 1, color);
        });
    }

    /** Small colored label. */
    public static Box tag(String text, int color) {
        return row(text(text).color(Theme.shade(color, 0.35F))).pad(Space.S, Space.XS).background(Theme.withAlpha(color, 0x40), Space.RADIUS_L);
    }

    // --- Cards ---

    public static Box card(Node... children) {
        return column(children).background(Theme.SURFACE, Space.RADIUS_L).border(Theme.BORDER);
    }

    /** Heading above a card. */
    public static Box heading(Text text) {
        return column(text.bold().secondary()).pad(Space.XS, 0, 0, Space.S);
    }

    // --- Rows ---

    /**
     * A list entry: avatar or icon, title with an optional line below, then whatever belongs on the right.
     * Without a {@code subtitle} the title is centered.
     */
    public static Box listRow(String key, boolean selected, Node leading, Text title, Text subtitle, Node... trailing) {
        Box row = row(leading, column(title, subtitle).gap(Space.XS).grow());
        for (Node node : trailing) row.add(node);
        return row.gap(Space.S + Space.XS).pad(Space.S + Space.XS, Space.S).inset(1)
                .background(0, Space.RADIUS_M).hover(key, Theme.SURFACE_HOVER).selected(selected);
    }

    // --- Controls ---

    /** Switch that shows {@code on}; the row around it handles the click. */
    public static Node toggle(String key, boolean on, boolean available) {
        return custom(SWITCH_W, SWITCH_H, (ui, x, y, w, h) -> {
            float s = ui.ease("switch:" + key, on);
            int off = available ? Theme.OFFLINE : Theme.BORDER_STRONG;
            int track = Theme.mix(off, available ? Theme.ACCENT : Theme.OFFLINE, s);
            UiRender.roundRect(ui.g, x, y, w, h, h / 2, track);
            int knob = h - Space.S;
            int knobX = x + Space.XS + Math.round(s * (w - Space.S - knob));
            UiRender.roundRect(ui.g, knobX, y + Space.XS, knob, knob, knob / 2,
                    Theme.mix(available ? Theme.TEXT : Theme.TEXT_MUTED, Theme.TEXT_ON_ACCENT, s));
        });
    }

    public static Node checkbox(boolean checked) {
        return custom(CHECKBOX, CHECKBOX, (ui, x, y, w, h) -> {
            UiRender.card(ui.g, x, y, w, h, Space.RADIUS_S, checked ? Theme.ACCENT : Theme.INPUT, checked ? Theme.ACCENT : Theme.BORDER_STRONG);
            if (checked) Icon.CHECK.drawCentered(ui.g, x + w / 2, y + h / 2, 1, Theme.TEXT_ON_ACCENT);
        });
    }

    public static Node radio(boolean picked) {
        return custom(Space.M, Space.M, (ui, x, y, w, h) -> {
            UiRender.roundRect(ui.g, x, y, w, h, w / 2, picked ? Theme.ACCENT : Theme.BORDER_STRONG);
            if (picked) UiRender.roundRect(ui.g, x + Space.XS, y + Space.XS, w - Space.S, h - Space.S, w / 4, Theme.TEXT_ON_ACCENT);
        });
    }

    /** Small square button of a list row. */
    public static Node smallButton(String key, Icon icon, UiButton.Style style, String tooltip, Runnable action) {
        return button(key, null, icon, style, false, tooltip, SMALL_BUTTON, action);
    }

    /** Button without a field of its own; {@code key} identifies it across frames. */
    public static Node button(String key, Component label, Icon icon, UiButton.Style style, boolean loading, String tooltip,
                              int height, Runnable action) {
        return new Node() {
            @Override
            public int width(Ui ui) {
                return label == null ? height : UiButton.widthFor(ui.font, label, icon);
            }

            @Override
            public int height(Ui ui, int w) {
                return height;
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                boolean hovered = ui.hovered(x, y, w, h);
                UiButton.paint(ui.g, ui.font, x, y, w, h, label, icon, style, !loading, loading, ui.ease(key, hovered && !loading));
                if (hovered && tooltip != null) ui.tooltip(tooltip);
                ui.hits.add(x, y, w, h, () -> {
                    if (loading) return;
                    UiButton.playClick();
                    action.run();
                });
            }
        };
    }

    /** Places a button the screen keeps in a field. */
    public static Node button(UiButton button, int height) {
        return new Node() {
            @Override
            public int width(Ui ui) {
                return button.naturalWidth(ui.font, height);
            }

            @Override
            public int height(Ui ui, int w) {
                return height;
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                button.bounds(x, y, w, h).draw(ui.g, ui.font, ui.mouseX, ui.mouseY);
                String tip = button.hoveredTooltip(ui.mouseX, ui.mouseY);
                if (tip != null) ui.tooltip(tip);
                ui.hits.add(x, y, w, h, (mouseX, mouseY) -> button.click(mouseX, mouseY), null);
            }
        };
    }

    /** Places a text field; {@code trailing} (or {@code null}) sits inside its right end while the field has text. */
    public static Node field(UiTextField field, int height, UiButton trailing) {
        return custom(0, height, (ui, x, y, w, h) -> {
            field.setBounds(x, y, w, h);
            if (trailing != null) field.box.setWidth(Math.max(10, field.box.getWidth() - SMALL_BUTTON));
            field.draw(ui.g, ui.mouseX, ui.mouseY);
            if (trailing == null) return;
            trailing.visible = !field.getValue().isEmpty();
            if (trailing.visible) {
                button(trailing, SMALL_BUTTON).draw(ui, x + w - SMALL_BUTTON - Space.S, y + (h - SMALL_BUTTON) / 2, SMALL_BUTTON, SMALL_BUTTON);
            }
        });
    }

    /** Underlined link. */
    public static Node link(String key, Text text, String tooltip, Consumer<Ui> action) {
        return new Node() {
            @Override
            public int width(Ui ui) {
                return text.width(ui);
            }

            @Override
            public int height(Ui ui, int w) {
                return text.height(ui, w);
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                int textW = Math.min(w, text.width(ui));
                boolean hovered = ui.hovered(x, y - 1, textW, h + 3);
                text.color(Theme.mix(Theme.TEXT_MUTED, Theme.TEXT, ui.ease(key, hovered))).draw(ui, x, y, w, h);
                if (hovered) {
                    UiRender.divider(ui.g, x, x + textW, y + h + 1, Theme.TEXT);
                    if (tooltip != null) ui.tooltip(tooltip);
                }
                ui.hits.add(x, y - 1, textW, h + 3, () -> {
                    UiButton.playClick();
                    action.accept(ui);
                });
            }
        };
    }
}
