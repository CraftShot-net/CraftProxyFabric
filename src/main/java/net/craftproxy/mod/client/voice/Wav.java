package net.craftproxy.mod.client.voice;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Minimal 16-bit PCM WAV, the format of voice messages: no codec, plays everywhere (browsers included).
 */
public final class Wav {
    private Wav() {
    }

    /** Mono 16-bit samples as a WAV file. */
    public static byte[] encode(short[] samples, int sampleRate) {
        int dataBytes = samples.length * 2;
        ByteBuffer out = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        out.put("RIFF".getBytes()).putInt(36 + dataBytes).put("WAVE".getBytes());
        out.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(sampleRate).putInt(sampleRate * 2).putShort((short) 2).putShort((short) 16);
        out.put("data".getBytes()).putInt(dataBytes);
        for (short sample : samples) out.putShort(sample);
        return out.array();
    }

    /** Decoded audio: mono 16-bit samples. */
    public record Clip(short[] samples, int sampleRate) {
        public int durationMs() {
            return sampleRate <= 0 ? 0 : (int) (samples.length * 1000L / sampleRate);
        }
    }

    /** Reads a 16-bit PCM WAV; stereo is mixed down to mono. */
    public static Clip decode(byte[] data) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 12 || in.getInt(0) != 0x46464952 || in.getInt(8) != 0x45564157) {
            throw new IOException("Not a WAV file");
        }
        int channels = 0, rate = 0, bits = 0, format = 0;
        int pos = 12;
        while (pos + 8 <= data.length) {
            int id = in.getInt(pos);
            int size = in.getInt(pos + 4);
            int body = pos + 8;
            if (size < 0 || body + size > data.length) size = data.length - body;
            if (id == 0x20746d66) { // "fmt "
                format = in.getShort(body) & 0xFFFF;
                channels = in.getShort(body + 2) & 0xFFFF;
                rate = in.getInt(body + 4);
                bits = in.getShort(body + 14) & 0xFFFF;
            } else if (id == 0x61746164) { // "data"
                if (format != 1 || bits != 16 || channels < 1 || rate <= 0) {
                    throw new IOException("Unsupported WAV format");
                }
                int frames = size / (2 * channels);
                short[] samples = new short[frames];
                for (int f = 0; f < frames; f++) {
                    int sum = 0;
                    for (int c = 0; c < channels; c++) sum += in.getShort(body + (f * channels + c) * 2);
                    samples[f] = (short) (sum / channels);
                }
                return new Clip(samples, rate);
            }
            pos = body + size + (size & 1);
        }
        throw new IOException("WAV without data");
    }
}
