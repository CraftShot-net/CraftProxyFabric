package net.craftproxy.mod.legacy;

import com.sun.jna.Native;

public final class LegacyNative {
    private LegacyNative() {
    }

    public static <T> T load(String library, Class<T> type) {
        return type.cast(Native.loadLibrary(library, type));
    }
}
