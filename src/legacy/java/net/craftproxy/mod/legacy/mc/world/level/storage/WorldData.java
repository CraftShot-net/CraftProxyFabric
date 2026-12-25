package net.craftproxy.mod.legacy.mc.world.level.storage;

public record WorldData(String name, boolean allowCommands) {
    public String getLevelName() {
        return name;
    }

    public boolean isAllowCommands() {
        return allowCommands;
    }
}
