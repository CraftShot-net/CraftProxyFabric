package net.craftproxy.mod.client.ui;

import net.craftproxy.mod.CraftProxy;
import net.craftproxy.mod.client.compat.ClientCompat;
import net.craftproxy.mod.client.compat.Textures;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Textures of the {@link Masks}, created on first use and kept. Sizes are in screen pixels. Render thread only. */
final class Shapes {
    private static final Map<String, Identifier> TEXTURES = new HashMap<>();

    private Shapes() {
    }

    static Identifier circle(int radius) {
        return texture("circle_" + radius, radius * 2, () -> Masks.circle(radius));
    }

    static Identifier outside(int radius) {
        return texture("outside_" + radius, radius * 2, () -> Masks.outside(radius));
    }

    static Identifier ring(int radius, int thickness) {
        return texture("ring_" + radius + "_" + thickness, radius * 2, () -> Masks.ring(radius, thickness));
    }

    static Identifier icon(String name, String path, int size) {
        return texture("icon_" + name + "_" + size, size, () -> Masks.icon(path, size));
    }

    private static Identifier texture(String key, int size, Supplier<int[]> pixels) {
        Identifier id = TEXTURES.get(key);
        if (id == null) {
            id = ClientCompat.id(CraftProxy.MOD_ID, "ui_shape/" + key);
            Textures.register(id, Textures.fromArgb(pixels.get(), size, size), "CraftProxy UI " + key);
            TEXTURES.put(key, id);
        }
        return id;
    }
}
