package net.craftproxy.mod.client.voice;

import net.craftproxy.mod.client.config.ClientSettings;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Capture devices as OpenAL lists them, and the one the player picked in the settings.
 * Minecraft only chooses the output device; the microphone is ours to pick.
 */
public final class Microphones {
    private static final String SETTING = "voice_input_device";
    private static final String PREFIX = "OpenAL Soft on ";

    private Microphones() {
    }

    /** Names of all capture devices, as OpenAL needs them to open one. */
    public static List<String> list() {
        try {
            List<String> devices = ALUtil.getStringList(0L, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
            return devices == null ? List.of() : new ArrayList<>(devices);
        } catch (Throwable e) {
            return List.of();
        }
    }

    /** The system default microphone, or {@code null} when OpenAL knows none. */
    public static String systemDefault() {
        try {
            return ALC10.alcGetString(0L, ALC11.ALC_CAPTURE_DEFAULT_DEVICE_SPECIFIER);
        } catch (Throwable e) {
            return null;
        }
    }

    /** The picked microphone, or {@code null} for the system default (also when the picked one is gone). */
    public static String selected() {
        String name = ClientSettings.getText(SETTING);
        if (name == null || !list().contains(name)) return null;
        return name;
    }

    /** The raw setting, without checking that the device is still there. */
    public static String selectedSetting() {
        return ClientSettings.getText(SETTING);
    }

    public static void select(String name) {
        ClientSettings.setText(SETTING, name);
    }

    /** Device name without OpenAL Soft's prefix, for the UI. */
    public static String displayName(String name) {
        if (name == null) return "";
        return name.startsWith(PREFIX) ? name.substring(PREFIX.length()) : name;
    }
}
