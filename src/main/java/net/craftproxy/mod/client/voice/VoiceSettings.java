package net.craftproxy.mod.client.voice;

import net.craftproxy.mod.client.config.ClientSettings;

/**
 * Voice activation: the microphone is sent while its peak level is above a threshold
 * (in dBFS, picked in the settings next to a live meter).
 */
public final class VoiceSettings {
    public static final int MIN_DB = -70;
    public static final int MAX_DB = -10;
    private static final int DEFAULT_DB = -42;
    private static final String KEY = "voice_activation_db";

    private static volatile int cachedDb = Integer.MIN_VALUE;
    private static volatile int cachedPeak;

    private VoiceSettings() {
    }

    public static int thresholdDb() {
        int db = cachedDb;
        if (db != Integer.MIN_VALUE) return db;
        String stored = ClientSettings.getText(KEY);
        try {
            db = stored == null ? DEFAULT_DB : Integer.parseInt(stored);
        } catch (NumberFormatException e) {
            db = DEFAULT_DB;
        }
        db = Math.max(MIN_DB, Math.min(MAX_DB, db));
        cache(db);
        return db;
    }

    public static void setThresholdDb(int db) {
        db = Math.max(MIN_DB, Math.min(MAX_DB, db));
        ClientSettings.setText(KEY, String.valueOf(db));
        cache(db);
    }

    private static void cache(int db) {
        cachedPeak = (int) (32768 * Math.pow(10, db / 20.0));
        cachedDb = db;
    }

    /** Whether a frame with this peak sample counts as speech. */
    public static boolean passes(int peak) {
        thresholdDb();
        return peak >= cachedPeak;
    }

    /** Level 0..1 (peak) in dBFS, clamped to the meter range. */
    public static float toDb(float level) {
        if (level <= 0.00001F) return MIN_DB;
        return (float) Math.max(MIN_DB, Math.min(0, 20 * Math.log10(level)));
    }
}
