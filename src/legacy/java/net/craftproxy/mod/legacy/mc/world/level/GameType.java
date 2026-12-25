package net.craftproxy.mod.legacy.mc.world.level;

import net.minecraft.world.WorldSettings;

public enum GameType {
    SURVIVAL(WorldSettings.GameType.SURVIVAL),
    CREATIVE(WorldSettings.GameType.CREATIVE),
    ADVENTURE(WorldSettings.GameType.ADVENTURE),
    SPECTATOR(WorldSettings.GameType.SPECTATOR);

    public final WorldSettings.GameType vanilla;

    GameType(WorldSettings.GameType vanilla) {
        this.vanilla = vanilla;
    }

    /** {@code null} while Minecraft does not know the mode yet. */
    public static GameType of(WorldSettings.GameType vanilla) {
        for (GameType type : values()) if (type.vanilla == vanilla) return type;
        return null;
    }

    public String getName() {
        return vanilla.getName();
    }
}
