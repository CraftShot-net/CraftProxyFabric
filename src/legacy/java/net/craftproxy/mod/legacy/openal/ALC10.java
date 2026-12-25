package net.craftproxy.mod.legacy.openal;

import org.lwjgl.BufferUtils;

import java.nio.IntBuffer;

public final class ALC10 {
    private ALC10() {
    }

    public static int alcGetInteger(long device, int name) {
        IntBuffer value = BufferUtils.createIntBuffer(1);
        org.lwjgl.openal.ALC10.alcGetInteger(ALC11.device(device), name, value);
        return value.get(0);
    }

    public static String alcGetString(long device, int name) {
        return org.lwjgl.openal.ALC10.alcGetString(ALC11.device(device), name);
    }
}
