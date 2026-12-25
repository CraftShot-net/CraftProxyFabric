package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.MCTunnelClient;
import net.craftproxy.mod.client.TunnelClient;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.HostControls;
import net.craftproxy.mod.client.managers.TunnelManager;
import net.craftproxy.mod.client.social.AccountBan;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ScrollArea;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiButton;
import net.craftproxy.mod.client.ui.UiDialog;
import net.craftproxy.mod.client.ui.UiScreen;
import net.craftproxy.mod.client.ui.layout.Box;
import net.craftproxy.mod.client.ui.layout.Node;
import net.craftproxy.mod.client.ui.layout.Space;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.GameType;
//? if >=26.3 {
import net.minecraft.client.gui.screens.WorldOptionsScreen;
//?}

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static net.craftproxy.mod.client.ui.layout.Nodes.*;

/**
 * Everything the host of a world needs in one place, opened by the pause menu instead of Minecraft's LAN screen:
 * start and stop hosting, the address, commands, the default game mode and the players.
 */
public class HostScreen extends UiScreen {
    private static final String TRANSLATION_PREFIX = "screen.craftproxy.host.";
    private static final int BUTTON_H = 20;
    private static final int LIST_TOP = 34;

    private record Guest(UUID id, String name, int latency, GameType mode) {
    }

    private final Screen parent;
    private int wx, wy, ww, wh;
    private UiButton closeButton;
    private final ScrollArea scroll = new ScrollArea();

    public HostScreen(Screen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    private static String trs(String key, Object... args) {
        return tr(key, args).getString();
    }

    private static IntegratedServer server() {
        return Minecraft.getInstance().getSingleplayerServer();
    }

    private static TunnelClient tunnel() {
        return MCTunnelClient.getInstance().getTunnelClient();
    }

    @Override
    protected void init() {
        super.init();
        this.ww = Math.min(380, this.width - 16);
        this.wh = Math.min(320, this.height - 16);
        this.wx = (this.width - ww) / 2;
        this.wy = (this.height - wh) / 2;
        closeButton = UiButton.icon(Icon.CLOSE, UiButton.Style.GHOST, null, this::onClose);
    }

    @Override
    public void onClose() {
        ClientCompat.setScreen(parent);
    }

    @Override
    protected boolean onEscape() {
        onClose();
        return true;
    }

    // --- Rendering ---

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

    @Override
    protected void drawBackdrop(Gfx g, int mx, int my) {
        drawWindow(g, wx, wy, ww, wh);
        IntegratedServer server = server();
        if (server == null) return;
        int x = wx + Space.L;
        int w = ww - Space.L * 2;
        ui.draw(row(text(tr("title")).title().grow(), button(closeButton, HEADER_BUTTON)).pad(Space.XS, 0, 0, 0), x, wy + Space.M, w);

        List<Guest> guests = guests();
        Box page = column(
                hostingCard(server, guests),
                column(heading(text(tr("players", guests.size()))), playersCard(guests)),
                column(heading(text(tr("rules"))), rulesCard(server))).gap(Space.L);
        //? if >=26.3 {
        page.add(row(spacer(), link("world-options", text(Component.translatable("options.worldOptions.button")).small(), null,
                u -> ClientCompat.setScreen(new WorldOptionsScreen(this, Minecraft.getInstance().level))), spacer()));
        //?}
        ui.scroll(scroll, x, wy + LIST_TOP, w + Space.M, wh - LIST_TOP - Space.M, page);
    }

    /** Whether friends can join and at which address, with the button to change that. */
    private Node hostingCard(IntegratedServer server, List<Guest> guests) {
        TunnelClient tunnel = tunnel();
        boolean ready = tunnel.isReady();
        boolean starting = !ready && tunnel.isStarting();
        String address = tunnel.getHostname();
        Node state;
        Node action;
        if (ready && address != null) {
            state = column(text(address).bold(), text(tr("online.description")).small().secondary().wrap()).gap(Space.S).grow();
            action = row(button("copy", tr("copy"), Icon.COPY, UiButton.Style.PRIMARY, false, null, BUTTON_H, () -> copy(address)),
                    button("stop", tr("stop"), null, UiButton.Style.SECONDARY, false, null, BUTTON_H, () -> askStop(server, guests))).gap(Space.S);
        } else if (AccountBan.current() != null) {
            state = column(text(tr("banned")).bold().color(Theme.DANGER_HOVER), text(tr("banned.description")).small().secondary().wrap())
                    .gap(Space.S).grow();
            action = button("ban", tr("banned.details"), null, UiButton.Style.SECONDARY, false, null, BUTTON_H,
                    () -> ClientCompat.setScreen(new BanScreen(this)));
        } else {
            state = column(text(tr(starting ? "starting" : "offline")).bold(),
                    text(tr("offline.description")).small().secondary().wrap()).gap(Space.S).grow();
            action = button("start", tr("start"), Icon.WORLD, UiButton.Style.PRIMARY, starting, null, BUTTON_H, this::start);
        }
        return card(row(dot(ready ? Theme.ONLINE : Theme.OFFLINE), state, action).gap(Space.M).pad(Space.L, Space.M));
    }

    private Node playersCard(List<Guest> guests) {
        Box card = card();
        if (guests.isEmpty()) {
            boolean ready = tunnel().isReady();
            Node invite = !ready || MCTunnelClient.apiToken == null ? null
                    : button("invite", tr("invite"), Icon.USER_ADD, UiButton.Style.SECONDARY, false, null, BUTTON_H,
                    () -> ClientCompat.setScreen(SocialScreen.getInstance()));
            return card.add(row(text(tr(ready ? "players.none" : "players.not_hosting")).small().secondary().wrap().grow(), invite)
                    .gap(Space.M).pad(Space.L, Space.M));
        }
        for (Guest guest : guests) {
            if (guest != guests.get(0)) card.add(divider());
            String mode = guest.mode() == null ? "" : HostControls.name(guest.mode()).getString() + " · ";
            card.add(listRow("player:" + guest.id(), false,
                    head(SkinManager.getSkin(guest.name(), guest.id().toString()).get().texture(), BUTTON_H),
                    text(guest.name()).bold(), text(mode + guest.latency() + " ms").small().secondary(),
                    button("teleport:" + guest.id(), tr("teleport"), Icon.COMPASS, UiButton.Style.SECONDARY, false,
                            trs("teleport.tooltip", guest.name()), BUTTON_H, () -> teleport(guest)),
                    button("kick:" + guest.id(), tr("kick"), Icon.USER_REMOVE, UiButton.Style.DANGER, false, null, BUTTON_H,
                            () -> askKick(guest))));
        }
        return card;
    }

    private Node rulesCard(IntegratedServer server) {
        boolean own = HostControls.hostCommands(server);
        boolean others = HostControls.guestCommands(server);
        GameType current = HostControls.gameMode(server);
        Box modes = row().gap(Space.S);
        for (GameType mode : HostControls.GAME_MODES) {
            modes.add(button("mode:" + mode.getName(), HostControls.name(mode), null,
                    mode == current ? UiButton.Style.PRIMARY : UiButton.Style.SECONDARY, false, null, BUTTON_H, () -> {
                        IntegratedServer now = server();
                        if (now != null) HostControls.setGameMode(now, mode);
                    }));
        }
        return card(
                toggleRow("commands.host", own, () -> HostControls.setHostCommands(server, !own)),
                divider(),
                toggleRow("commands.guests", others, () -> HostControls.setGuestCommands(server, !others)),
                divider(),
                column(ruleText("game_mode"), modes).gap(Space.M).pad(Space.L, Space.M));
    }

    private static Box ruleText(String key) {
        return column(text(tr(key)).bold(), text(tr(key + ".description")).small().secondary().wrap()).gap(Space.S);
    }

    private static Node toggleRow(String key, boolean on, Runnable flip) {
        return row(ruleText(key).grow(), toggle("host:" + key, on, true))
                .gap(Space.L).pad(Space.L, Space.M).inset(1).background(0, Space.RADIUS_L)
                .hover("host-row:" + key, Theme.SURFACE_HOVER).onPress(flip);
    }

    // --- Actions ---

    private void start() {
        Minecraft mc = Minecraft.getInstance();
        if (server() == null || tunnel().isStarting()) return;
        TunnelManager.host(mc, tunnel(), address -> {
            if (address == null) showNotice(tr("failed"), Icon.INFO, Theme.DANGER);
        });
    }

    private void copy(String address) {
        Minecraft.getInstance().keyboardHandler.setClipboard(address);
        showNotice(tr("copied"), Icon.CHECK, Theme.ONLINE);
    }

    private void askStop(IntegratedServer server, List<Guest> guests) {
        if (guests.isEmpty()) {
            stop(server, guests);
            return;
        }
        openDialog(new UiDialog(tr("stop.confirm.title"), tr("stop.confirm.message"), tr("stop"), true, () -> stop(server, guests())));
    }

    private void stop(IntegratedServer server, List<Guest> guests) {
        HostControls.close(server, guests.stream().map(Guest::id).toList(), tr("stopped.reason"));
        // On the server thread as well, so the guests get to read why before the connection is gone
        server.execute(() -> Minecraft.getInstance().execute(() -> tunnel().disconnect()));
    }

    private void askKick(Guest guest) {
        openDialog(new UiDialog(tr("kick.confirm.title", guest.name()), tr("kick.confirm.message"), tr("kick"), true, () -> {
            IntegratedServer server = server();
            if (server != null) HostControls.kick(server, guest.id(), Component.translatable("multiplayer.disconnect.kicked"));
        }));
    }

    /** Teleports and returns to the game, so the host sees where they are. */
    private void teleport(Guest guest) {
        IntegratedServer server = server();
        if (server == null) return;
        HostControls.teleportTo(server, guest.id());
        ClientCompat.setScreen(null);
    }

    /** Everyone but the host, by name. */
    private static List<Guest> guests() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        UUID host = HostControls.hostId();
        List<Guest> guests = new ArrayList<>();
        if (connection == null) return guests;
        for (PlayerInfo info : connection.getOnlinePlayers()) {
            UUID id = ClientCompat.profileId(info.getProfile());
            String name = SkinManager.profileName(info.getProfile());
            if (id != null && name != null && !id.equals(host)) guests.add(new Guest(id, name, info.getLatency(), info.getGameMode()));
        }
        guests.sort(Comparator.comparing(Guest::name, String.CASE_INSENSITIVE_ORDER));
        return guests;
    }
}
