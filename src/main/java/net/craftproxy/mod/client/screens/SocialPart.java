package net.craftproxy.mod.client.screens;

import net.craftproxy.mod.client.ui.Anim;
import net.craftproxy.mod.client.ui.Hits;
import net.craftproxy.mod.client.ui.layout.Ui;
import net.craftproxy.mod.client.managers.FriendManager.UserDto;
import net.craftproxy.mod.client.utils.SkinManager;
import net.minecraft.resources.Identifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

/** A part of the {@link SocialScreen} with its own state and drawing. */
abstract class SocialPart {
    final SocialScreen screen;
    final Minecraft minecraft = Minecraft.getInstance();
    final Font font;
    final Hits hits;
    final Anim.Group<String> hover;
    final Ui ui;

    SocialPart(SocialScreen screen) {
        this.screen = screen;
        this.font = screen.font;
        this.hits = screen.hits;
        this.hover = screen.hover;
        this.ui = screen.ui;
    }

    static Identifier skin(String name, String uuid) {
        return SkinManager.getSkin(name, uuid).get().texture();
    }

    static Identifier skin(UserDto user) {
        return skin(user.name(), user.minecraft_uuid());
    }
}
