package net.craftproxy.mod.client.screens;

import com.mojang.blaze3d.platform.InputConstants;
import net.craftproxy.mod.client.compat.Gfx;
import net.craftproxy.mod.client.craftshot.CraftShotApi;
import net.craftproxy.mod.client.craftshot.CraftShotApi.Post;
import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Icon;
import net.craftproxy.mod.client.ui.ImageViewer;
import net.craftproxy.mod.client.ui.Theme;
import net.craftproxy.mod.client.ui.UiRender;

import java.util.ArrayList;
import java.util.List;

/** Full-screen images of a post: the shared image viewer plus L to like (with the heart). */
class CraftShotViewer {
    private static final long HEART_MS = 750L;

    private final CraftShotScreen s;
    private final Post post;
    private final ImageViewer viewer;

    CraftShotViewer(CraftShotScreen s, Post post, int index) {
        this.s = s;
        this.post = post;
        List<String> urls = new ArrayList<>();
        for (CraftShotApi.Image image : post.images()) urls.add(image.full());
        this.viewer = new ImageViewer(urls, index, s::copy, s::openLink);
    }

    String guid() {
        return post.guid;
    }

    void draw(Gfx g, int mx, int my, int width, int height) {
        viewer.draw(g, s.font(), mx, my, width, height);
        if (viewer.isClosed()) {
            s.closeViewer();
            return;
        }
        // Likes in the top left corner
        String likes = CraftShotScreen.compact(post.likes);
        Icon icon = post.liked ? Icon.HEART_FILLED : Icon.HEART;
        icon.draw(g, 10, 10, 1, post.liked ? Theme.DANGER_HOVER : Theme.TEXT);
        UiRender.text(g, s.font(), likes + "  ·  " + CraftShotScreen.trs("viewer.like_hint"), 24, 11, Theme.TEXT_SECONDARY);

        Long at = s.heartStarted(post);
        if (at != null) {
            long age = System.currentTimeMillis() - at;
            if (age <= HEART_MS) {
                float t = age / (float) HEART_MS;
                int scale = 4 + Math.round(4 * Anim.easeOutCubic(Math.min(1.0F, t * 3.0F)));
                float saved = UiRender.alpha;
                UiRender.alpha = saved * (t < 0.6F ? 1.0F : 1.0F - (t - 0.6F) / 0.4F);
                Icon.HEART_FILLED.drawCentered(g, width / 2, height / 2, scale, Theme.DANGER_HOVER);
                UiRender.alpha = saved;
            }
        }
    }

    void click(double mx, double my, int button) {
        viewer.click(mx, my);
        if (viewer.isClosed()) s.closeViewer();
    }

    boolean key(int key) {
        if (key == InputConstants.KEY_L) {
            s.toggleLike(post, false);
            return true;
        }
        boolean handled = viewer.key(key);
        if (viewer.isClosed()) s.closeViewer();
        return handled;
    }
}
