package net.craftproxy.mod.client.voice;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;

import java.io.IOException;
import java.nio.ShortBuffer;
import java.util.function.Consumer;

/**
 * Reads the picked microphone on its own thread (mono, 16 bit) in one of two modes:
 * <ul>
 *     <li>{@link #start}: records up to a length limit (voice messages, mic test), 16 kHz;</li>
 *     <li>{@link #stream}: hands fixed-size frames to a consumer until closed (calls).</li>
 * </ul>
 * {@link #level()} gives a live level for meters.
 */
public final class MicCapture implements AutoCloseable {
    public static final int SAMPLE_RATE = 16000;

    private final long device;
    private final int sampleRate;
    private final int maxSamples;
    private final short[] recorded;
    private final int frameSize;
    private final Consumer<short[]> frames;
    private final long startedAt = System.currentTimeMillis();
    private volatile int length;
    private volatile float level;
    private volatile boolean running = true;
    private final Thread thread;

    private MicCapture(long device, int sampleRate, int maxSamples, int frameSize, Consumer<short[]> frames) {
        this.device = device;
        this.sampleRate = sampleRate;
        this.maxSamples = maxSamples;
        this.recorded = new short[maxSamples];
        this.frameSize = frameSize;
        this.frames = frames;
        this.thread = new Thread(this::run, "CraftProxy Microphone");
        this.thread.setDaemon(true);
    }

    private static long open(int sampleRate) throws IOException {
        long device;
        try {
            device = ALC11.alcCaptureOpenDevice(Microphones.selected(), sampleRate, AL10.AL_FORMAT_MONO16, sampleRate / 2);
        } catch (Throwable e) {
            throw new IOException("Microphone not available", e);
        }
        if (device == 0L) throw new IOException("Microphone not available");
        ALC11.alcCaptureStart(device);
        return device;
    }

    /** Records up to {@code maxMs} at {@value #SAMPLE_RATE} Hz; it stops by itself at the limit. */
    public static MicCapture start(int maxMs) throws IOException {
        MicCapture capture = new MicCapture(open(SAMPLE_RATE), SAMPLE_RATE, (int) ((long) SAMPLE_RATE * maxMs / 1000), 0, null);
        capture.thread.start();
        return capture;
    }

    /** Streams frames of {@code frameSize} samples at {@code sampleRate} to {@code frames} (on the microphone thread). */
    public static MicCapture stream(int sampleRate, int frameSize, Consumer<short[]> frames) throws IOException {
        MicCapture capture = new MicCapture(open(sampleRate), sampleRate, 0, frameSize, frames);
        capture.thread.start();
        return capture;
    }

    private void run() {
        ShortBuffer buffer = BufferUtils.createShortBuffer(sampleRate / 2);
        short[] frame = frames == null ? null : new short[frameSize];
        int framePos = 0;
        try {
            while (running) {
                int available = ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES);
                if (available > 0) {
                    int n = Math.min(available, buffer.capacity());
                    buffer.clear();
                    ALC11.alcCaptureSamples(device, buffer, n);
                    int peak = 0;
                    int len = length;
                    for (int i = 0; i < n; i++) {
                        short s = buffer.get(i);
                        peak = Math.max(peak, Math.abs((int) s));
                        if (frame != null) {
                            frame[framePos++] = s;
                            if (framePos == frameSize) {
                                frames.accept(frame.clone());
                                framePos = 0;
                            }
                        } else if (len < maxSamples) {
                            recorded[len++] = s;
                        }
                    }
                    length = len;
                    // Rises at once, falls slowly: a meter that is easy to read.
                    float now = Math.min(1.0F, peak / 32768.0F);
                    level = Math.max(now, level * 0.85F);
                    if (frame == null && len >= maxSamples) running = false;
                } else {
                    level *= 0.9F;
                }
                Thread.sleep(frame != null ? 5 : 20);
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable e) {
            System.out.println("[CraftProxy] Microphone failed: " + e);
        } finally {
            running = false;
            try {
                ALC11.alcCaptureStop(device);
                ALC11.alcCaptureCloseDevice(device);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Current input level, 0..1. */
    public float level() {
        return running ? level : 0.0F;
    }

    /** Whether it still records (a recording stops at its limit by itself). */
    public boolean running() {
        return running;
    }

    public long elapsedMs() {
        return System.currentTimeMillis() - startedAt;
    }

    public int recordedMs() {
        return (int) (length * 1000L / sampleRate);
    }

    /** Stops recording and returns what was recorded. */
    public short[] finish() {
        close();
        int len = length;
        short[] out = new short[len];
        System.arraycopy(recorded, 0, out, 0, len);
        return out;
    }

    @Override
    public void close() {
        running = false;
        if (Thread.currentThread() == thread) return;
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
