package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.config.Endpoints;
import net.craftproxy.mod.client.social.AccountBan;
import net.craftproxy.mod.client.social.AccountBan.Ban;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiRender;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Space;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/**
 * Tells a banned player why and until when. Covers the title screen until it is confirmed, and is shown in place of
 * everything that needs CraftShot.
 */
public class BanScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.ban.";
    private static final int BUTTON_H = 20;
    private static final int CHECK_H = 16;

    private final Screen parent;
    /** Kept for the case that the ban ends while the screen is open. */
    private Ban ban;
    /** The player ticked that they have read the notice; only then it can be closed. */
    private boolean confirmed;
    private final UiButton continueButton = new UiButton(tr("continue"), null, UiButton.Style.PRIMARY, this::acknowledge)
            .enabledWhen(() -> confirmed);
    private int wx, wy, ww, wh;
    private final ScrollArea scroll = new ScrollArea();

    public BanScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
        this.ban = AccountBan.current();
        this.confirmed = AccountBan.isAcknowledged(ban);
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    /** The ban in one line for the chat. */
    public static MutableComponent summary(Ban ban) {
        MutableComponent line = tr("title").append(". ").append(duration(ban));
        return ban.reason() == null ? line : line.append(" ").append(tr("reason")).append(": " + ban.reason());
    }

    private static Component duration(Ban ban) {
        if (ban.until() != null) {
            return tr("until", LocalDateTime.ofInstant(ban.until(), ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)).replace('\u202f', ' '));
        }
        return tr(ban.permanent() ? "permanent" : "blocked");
    }

    @Override
    protected void init() {
        super.init();
        this.ww = Math.min(340, this.width - 16);
        this.wh = Math.min(240, this.height - 16);
        this.wx = (this.width - ww) / 2;
        this.wy = (this.height - wh) / 2;
    }

    @Override
    public void onClose() {
        ClientCompat.setScreen(parent);
    }

    @Override
    protected boolean onEscape() {
        if (confirmed) acknowledge();
        return true;
    }

    @Override
    protected boolean onMouseClicked(double mx, double my, int button) {
        return button == 0 && scroll.mouseClicked(mx, my) || super.onMouseClicked(mx, my, button);
    }

    @Override
    protected boolean onMouseDragged(double mx, double my, int button) {
        return scroll.mouseDragged(my);
    }

    @Override
    protected void onMouseReleased(double mx, double my, int button) {
        scroll.mouseReleased();
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        return scroll.scroll(mx, my, amount);
    }

    private void acknowledge() {
        AccountBan.acknowledge(ban);
        onClose();
    }

    @Override
    protected void drawBackdrop(Gfx g, int mx, int my) {
        Ban latest = AccountBan.current();
        if (latest != null && !latest.equals(ban)) {
            ban = latest;
            confirmed = AccountBan.isAcknowledged(ban);
        }
        UiRender.fill(g, 0, 0, this.width, this.height, 0x90000000);
        UiRender.shadow(g, wx, wy, ww, wh, Space.RADIUS_XL, 6);
        UiRender.card(g, wx, wy, ww, wh, Space.RADIUS_XL, Theme.WINDOW, Theme.DANGER);
        if (ban == null) return;
        int x = wx + Space.L;
        int w = ww - Space.L * 2;
        ui.draw(row(iconTile(Icon.LOCK, 30, Theme.DANGER, Theme.TEXT),
                column(text(tr("title")).title().color(Theme.DANGER_HOVER), text(duration(ban)).bold().wrap()).gap(Space.S).grow())
                .gap(Space.M), x, wy + Space.L, w);

        Box page = column().gap(Space.L);
        if (ban.reason() != null) {
            page.add(column(heading(text(tr("reason"))), card(text(ban.reason()).wrap()).pad(Space.L, Space.M)));
        }
        page.add(text(tr("effects")).small().secondary().wrap());
        page.add(text(tr("contact")).small().secondary().wrap());
        int top = wy + 54;
        int buttons = wy + wh - Space.L - BUTTON_H;
        int check = buttons - Space.M - CHECK_H;
        ui.scroll(scroll, x, top, w + Space.M, check - top - Space.M, page);
        ui.draw(row(checkbox(confirmed), text(tr("acknowledge")).bold().grow()).gap(Space.M).minHeight(CHECK_H)
                .onPress(() -> confirmed = !confirmed), x, check, w);

        ui.draw(row(spacer(),
                button("contact", tr("contact_button"), null, UiButton.Style.SECONDARY, false, null, BUTTON_H,
                        () -> ClientCompat.openUri(URI.create(Endpoints.discord()))),
                button(continueButton, BUTTON_H))
                .gap(Space.M), x, buttons, w);
    }
}
