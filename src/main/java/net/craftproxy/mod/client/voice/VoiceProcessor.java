package net.craftproxy.mod.client.voice;

/**
 * Cleans up microphone frames before they are encoded: a high-pass filter against rumble and hum,
 * an automatic gain control that brings quiet and loud microphones to the same speaking level, and a
 * soft limiter so the boost never clips.
 */
final class VoiceProcessor {
    /** Speaking level the gain control aims for: about -20 dBFS RMS. */
    private static final float TARGET_RMS = 3300.0F;
    private static final float MIN_GAIN = 0.5F;
    private static final float MAX_GAIN = 8.0F;
    /** Share of the distance to the wanted gain closed per 20 ms frame when getting louder. */
    private static final float RISE = 0.06F;

    private final float highPass;
    private float lastIn;
    private float lastOut;
    private float gain = 1.0F;

    VoiceProcessor(int sampleRate) {
        float rc = 1.0F / (2.0F * (float) Math.PI * 90.0F);
        this.highPass = rc / (rc + 1.0F / sampleRate);
    }

    /** Processes one frame in place. {@code speaking}: the frame passed voice activation. */
    void process(short[] pcm, boolean speaking) {
        float[] x = new float[pcm.length];
        double sum = 0;
        for (int i = 0; i < pcm.length; i++) {
            float in = pcm[i];
            lastOut = highPass * (lastOut + in - lastIn);
            lastIn = in;
            x[i] = lastOut;
            sum += (double) lastOut * lastOut;
        }
        float rms = (float) Math.sqrt(sum / pcm.length);
        float from = gain;
        if (speaking && rms > 50.0F) {
            float wanted = Math.max(MIN_GAIN, Math.min(MAX_GAIN, TARGET_RMS / rms));
            gain = wanted < gain ? gain + (wanted - gain) * 0.5F : gain + (wanted - gain) * RISE;
        }
        for (int i = 0; i < pcm.length; i++) {
            float g = from + (gain - from) * (i + 1) / pcm.length;
            pcm[i] = (short) Math.round(limit(x[i] * g));
        }
    }

    /** Soft limiter: linear up to 70 % of full scale, then bends smoothly towards full scale. */
    static float limit(float v) {
        float knee = 0.7F * 32767.0F;
        float a = Math.abs(v);
        if (a <= knee) return v;
        float rest = 32767.0F - knee;
        float over = (a - knee) / rest;
        float out = knee + rest * (over / (1.0F + over));
        return Math.copySign(out, v);
    }
}
