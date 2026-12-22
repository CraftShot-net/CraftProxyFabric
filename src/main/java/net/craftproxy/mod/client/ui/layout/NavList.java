package net.craftproxy.mod.client.ui.layout;

import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;

import java.util.List;
import java.util.function.Consumer;

/**
 * Navigation in a sidebar: entries with icon and label, the active one marked by a highlight that slides along.
 * The entries move closer together when the sidebar is too low for them.
 */
public final class NavList<T> {
    private static final int STEP = 22;
    private static final int MIN_STEP = 12;
    /** Narrower than this only the icons are shown. */
    private static final int MIN_LABEL_WIDTH = 40;

    /**
     * @param count   number on the right, or {@code null}
     * @param badge   red counter on the right, 0 for none
     * @param dimmed  shown darker because there is nothing behind it right now; {@code hint} says why
     */
    public record Item<T>(T value, Icon icon, String label, String count, int badge, boolean dimmed, String hint) {
        public Item(T value, Icon icon, String label) {
            this(value, icon, label, null, 0, false, null);
        }
    }

    private final Anim highlight = new Anim();

    /**
     * @param active   the selected value, or {@code null} for none
     * @param onSelect called for every click, also on the active entry
     */
    public Node node(List<Item<T>> items, T active, Consumer<T> onSelect) {
        return new Node() {
            @Override
            public int width(Ui ui) {
                return 0;
            }

            @Override
            public int height(Ui ui, int w) {
                return items.size() * STEP;
            }

            @Override
            protected void paint(Ui ui, int x, int y, int w, int h) {
                int step = Math.max(MIN_STEP, Math.min(STEP, h / Math.max(1, items.size())));
                int rowH = step - (step < STEP ? 1 : Space.XS);
                for (int i = 0; i < items.size(); i++) {
                    if (!items.get(i).value().equals(active)) continue;
                    int top = y + Math.round(highlight.update(i, 18.0F) * step);
                    UiRender.roundRect(ui.g, x, top, w, rowH, Space.RADIUS_M, Theme.SURFACE_ACTIVE);
                }
                for (int i = 0; i < items.size(); i++) {
                    row(items.get(i), w).draw(ui, x, y + i * step, w, rowH);
                }
            }

            /** Without room for the counter a red dot says that there is something new. */
            private Node dottedIcon(Icon icon, int color) {
                Node plain = Nodes.icon(icon, color);
                return Nodes.custom(9, 9, (ui, x, y, w, h) -> {
                    plain.draw(ui, x, y, w, h);
                    UiRender.roundRect(ui.g, x + w - Space.XS, y - Space.XS, 5, 5, 2, Theme.DANGER);
                });
            }

            private Node row(Item<T> item, int w) {
                boolean selected = item.value().equals(active);
                boolean labels = w >= MIN_LABEL_WIDTH;
                int color = selected ? Theme.TEXT : item.dimmed() ? Theme.TEXT_MUTED : Theme.TEXT_SECONDARY;
                Text label = Nodes.text(item.label()).color(color).grow();
                if (selected) label.bold();
                Box row = Nodes.row(
                        labels ? null : Nodes.spacer(),
                        labels || item.badge() == 0 ? Nodes.icon(item.icon(), color) : dottedIcon(item.icon(), color),
                        labels ? label : Nodes.spacer(),
                        labels && item.count() != null ? Nodes.text(item.count()).muted() : null,
                        labels ? Nodes.badge(item.badge()) : null);
                row.gap(labels ? Space.S + Space.XS : 0).pad(labels ? Space.S + Space.XS : 0, 0);
                if (!selected) row.hover("nav:" + item.value(), Theme.SURFACE_HOVER);
                String hint = labels ? item.hint() : item.hint() == null ? item.label() : item.label() + ": " + item.hint();
                return row.tooltip(hint).onClick(() -> {
                    UiButton.playClick();
                    onSelect.accept(item.value());
                });
            }
        };
    }
}
