package net.craftproxy.mod.client.gui;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.SkinData;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.gui.Font;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * A friend came online, went offline or switched servers. A newer status of the same friend
 * replaces the text of the visible toast instead of stacking a second one (coming online is
 * usually followed by the server a few seconds later). Render thread only.
 */
public class FriendStatusToast extends CraftToast {

    private static final Map<Integer, FriendStatusToast> ACTIVE = new HashMap<>();

    private final String name;
    private final Supplier<SkinData> skinSupplier;
    private Icon icon;
    private String body;

    private FriendStatusToast(String name, Icon icon, String body) {
        this.name = name;
        this.icon = icon;
        this.body = body;
        this.skinSupplier = SkinManager.getSkinAsyncPublic(name);
    }

    public static void show(int friendId, String name, Icon icon, String body) {
        FriendStatusToast existing = ACTIVE.get(friendId);
        if (existing != null && existing.isLive()) {
            existing.icon = icon;
            existing.body = body;
            existing.restartTimer();
            return;
        }
        FriendStatusToast toast = new FriendStatusToast(name, icon, body);
        ACTIVE.put(friendId, toast);
        ClientCompat.addToast(toast);
    }

    @Override
    protected void draw(Gfx graphics, Font font, long elapsedMs) {
        drawCard(graphics, font, skinSupplier.get().texture(), icon, name, body, 0, elapsedMs);
    }
}
