package net.craftproxy.mod.legacy.openal;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.ALCdevice;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Microphones through LWJGL 2, with the device numbers of LWJGL 3. */
public final class ALC11 {
    public static final int ALC_CAPTURE_DEVICE_SPECIFIER = org.lwjgl.openal.ALC11.ALC_CAPTURE_DEVICE_SPECIFIER;
    public static final int ALC_CAPTURE_DEFAULT_DEVICE_SPECIFIER = org.lwjgl.openal.ALC11.ALC_CAPTURE_DEFAULT_DEVICE_SPECIFIER;
    public static final int ALC_CAPTURE_SAMPLES = org.lwjgl.openal.ALC11.ALC_CAPTURE_SAMPLES;

    private static final Map<Long, ALCdevice> DEVICES = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT = new AtomicLong(1);

    private ALC11() {
    }

    static ALCdevice device(long id) {
        return id == 0 ? null : DEVICES.get(id);
    }

    public static long alcCaptureOpenDevice(String name, int frequency, int format, int bufferSize) {
        ALCdevice device = org.lwjgl.openal.ALC11.alcCaptureOpenDevice(name, frequency, format, bufferSize);
        if (device == null) return 0;
        long id = NEXT.getAndIncrement();
        DEVICES.put(id, device);
        return id;
    }

    public static void alcCaptureStart(long device) {
        org.lwjgl.openal.ALC11.alcCaptureStart(device(device));
    }

    public static void alcCaptureSamples(long device, ShortBuffer buffer, int samples) {
        ByteBuffer bytes = BufferUtils.createByteBuffer(samples * 2);
        org.lwjgl.openal.ALC11.alcCaptureSamples(device(device), bytes, samples);
        ShortBuffer read = bytes.asShortBuffer();
        for (int i = 0; i < samples; i++) buffer.put(i, read.get(i));
    }

    public static void alcCaptureStop(long device) {
        org.lwjgl.openal.ALC11.alcCaptureStop(device(device));
    }

    public static void alcCaptureCloseDevice(long device) {
        ALCdevice open = DEVICES.remove(device);
        if (open != null) org.lwjgl.openal.ALC11.alcCaptureCloseDevice(open);
    }
}
