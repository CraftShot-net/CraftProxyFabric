package net.craftproxy.mod.legacy;

import net.minecraft.launchwrapper.Launch;

/** For shared code, where names of the {@code net.minecraft} package lead to the adapters. */
public final class LegacyPlatform {
    private LegacyPlatform() {
    }

    public static boolean isDevelopment() {
        return Boolean.TRUE.equals(Launch.blackboard.get("fml.deobfuscatedEnvironment"));
    }
}
