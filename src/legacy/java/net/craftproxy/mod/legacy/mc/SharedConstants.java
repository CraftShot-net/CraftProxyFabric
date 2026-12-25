package net.craftproxy.mod.legacy.mc;

public final class SharedConstants {
    private SharedConstants() {
    }

    public record Version(String name) {
        public String getName() {
            return name;
        }
    }

    public static Version getCurrentVersion() {
        return new Version(net.minecraftforge.common.ForgeVersion.mcVersion);
    }
}
