package net.craftproxy.mod.client.gui;

import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.compat.SkinData;
import net.craftproxy.mod.client.screens.CraftShotScreen;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Toast for a new CraftShot comment, mention or follower (likes never toast). A click opens the post or the
 * profile in game. Render thread only.
 */
public class CraftShotToast extends CraftToast {
    private static final List<CraftShotToast> ACTIVE = new ArrayList<>();

    private final String actor;
    private final String text;
    private final String postGuid;
    private final String profile;
    private final Supplier<SkinData> skin;

    private CraftShotToast(String actor, String text, String postGuid, String profile) {
        this.actor = actor;
        this.text = text;
        this.postGuid = postGuid;
        this.profile = profile;
        this.skin = SkinManager.getSkinAsyncPublic(actor);
    }

    /** {@code postGuid} or {@code profile} say what a click opens. */
    public static void show(String actor, String text, String postGuid, String profile) {
        ACTIVE.removeIf(toast -> !toast.isLive());
        CraftShotToast toast = new CraftShotToast(actor, text, postGuid, profile);
        ACTIVE.add(toast);
        ClientCompat.addToast(toast);
    }

    /** Opens what the clicked toast is about; true when the click was used. */
    public static boolean clickAt(double mouseX, double mouseY, int button) {
        if (button != 0) return false;
        for (CraftShotToast toast : List.copyOf(ACTIVE)) {
            if (toast.isClickableAt(mouseX, mouseY)) {
                toast.dismiss();
                ACTIVE.remove(toast);
                Minecraft.getInstance().execute(() -> {
                    if (toast.postGuid != null) CraftShotScreen.openPost(toast.postGuid);
                    else if (toast.profile != null) CraftShotScreen.openProfile(toast.profile);
                    else CraftShotScreen.open();
                });
                return true;
            }
        }
        return false;
    }

    @Override
    protected void draw(Gfx graphics, Font font, long elapsedMs) {
        drawCard(graphics, font, skin.get().texture(), profile != null ? Icon.USER_ADD : Icon.CHAT, actor, text, 1, elapsedMs);
    }
}
