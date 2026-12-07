package net.craftproxy.mod.client.voice;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ShortBuffer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plays voice messages through Minecraft's own OpenAL context, so they come out of the output device
 * picked in Minecraft's sound options, at the "Voice/Speech" volume. One clip at a time.
 * Everything except downloads runs on the render thread.
 */
public final class VoicePlayer {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    /** Recently played clips, so playing one again needs no download. */
    private static final Map<String, Wav.Clip> CACHE = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Wav.Clip> eldest) {
            return size() > 12;
        }
    };
    private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private static String currentKey;
    private static int source;
    private static int buffer;
    private static int totalSamples;
    private static int sampleRate;

    private VoicePlayer() {
    }

    /** Starts the clip at {@code url}, or stops it when it is the one playing. */
    public static void toggle(String url) {
        if (isPlaying(url)) {
            stop();
            return;
        }
        Wav.Clip cached;
        synchronized (CACHE) {
            cached = CACHE.get(url);
        }
        if (cached != null) {
            play(url, cached);
            return;
        }
        if (!LOADING.add(url)) return;
        FAILED.remove(url);
        HTTP.sendAsync(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) throw new IllegalStateException("HTTP " + response.statusCode());
                    try {
                        return Wav.decode(response.body());
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException(e);
                    }
                })
                .whenComplete((clip, error) -> Minecraft.getInstance().execute(() -> {
                    LOADING.remove(url);
                    if (error != null) {
                        FAILED.add(url);
                        return;
                    }
                    synchronized (CACHE) {
                        CACHE.put(url, clip);
                    }
                    play(url, clip);
                }));
    }

    /** Plays local samples (the microphone test) under {@code key}. */
    public static void play(String key, Wav.Clip clip) {
        stop();
        if (clip.samples().length == 0) return;
        try {
            AL10.alGetError(); // clear errors left by others, the check below is about ours
            buffer = AL10.alGenBuffers();
            ShortBuffer data = BufferUtils.createShortBuffer(clip.samples().length);
            data.put(clip.samples()).flip();
            AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, data, clip.sampleRate());
            source = AL10.alGenSources();
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                release();
                return;
            }
            // Relative at the listener: no 3D placement, same loudness wherever the player looks.
            AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
            AL10.alSource3f(source, AL10.AL_POSITION, 0, 0, 0);
            AL10.alSourcef(source, AL10.AL_GAIN, volume());
            AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
            AL10.alSourcePlay(source);
            currentKey = key;
            totalSamples = clip.samples().length;
            sampleRate = clip.sampleRate();
        } catch (Throwable e) {
            release();
        }
    }

    /** "Voice/Speech" volume; master volume is already on the listener. */
    private static float volume() {
        try {
            return Minecraft.getInstance().options.getSoundSourceVolume(SoundSource.VOICE);
        } catch (Throwable e) {
            return 1.0F;
        }
    }

    public static boolean isPlaying(String key) {
        update();
        return key != null && key.equals(currentKey);
    }

    public static boolean isLoading(String key) {
        return LOADING.contains(key);
    }

    public static boolean failed(String key) {
        return FAILED.contains(key);
    }

    /** Playback position of {@code key}, 0..1 (0 when it is not playing). */
    public static float progress(String key) {
        if (!isPlaying(key) || totalSamples <= 0) return 0.0F;
        int offset = AL10.alGetSourcei(source, AL11.AL_SAMPLE_OFFSET);
        return Math.min(1.0F, offset / (float) totalSamples);
    }

    /** Milliseconds played of {@code key}. */
    public static int positionMs(String key) {
        if (!isPlaying(key) || sampleRate <= 0) return 0;
        return (int) (AL10.alGetSourcei(source, AL11.AL_SAMPLE_OFFSET) * 1000L / sampleRate);
    }

    /** Ends the clip once OpenAL finished it (or lost the source when the sound engine reloaded). */
    private static void update() {
        if (currentKey == null) return;
        try {
            if (!AL10.alIsSource(source) || AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) stop();
            else AL10.alSourcef(source, AL10.AL_GAIN, volume());
        } catch (Throwable e) {
            currentKey = null;
        }
    }

    public static void stop() {
        if (currentKey == null && source == 0 && buffer == 0) return;
        try {
            if (source != 0 && AL10.alIsSource(source)) AL10.alSourceStop(source);
        } catch (Throwable ignored) {
        }
        release();
    }

    private static void release() {
        try {
            if (source != 0 && AL10.alIsSource(source)) AL10.alDeleteSources(source);
            if (buffer != 0 && AL10.alIsBuffer(buffer)) AL10.alDeleteBuffers(buffer);
        } catch (Throwable ignored) {
        }
        source = 0;
        buffer = 0;
        currentKey = null;
        totalSamples = 0;
    }
}
