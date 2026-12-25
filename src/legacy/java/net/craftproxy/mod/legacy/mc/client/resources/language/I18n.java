package net.craftproxy.mod.legacy.mc.client.resources.language;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IllegalFormatException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Translations from the JSON files the newer versions use; everything else comes from Minecraft's own language files. */
public final class I18n {
    private static final Map<String, Map<String, String>> LANGUAGES = new ConcurrentHashMap<>();

    private I18n() {
    }

    public static String get(String key, Object... args) {
        String text = language(currentCode()).get(key);
        if (text == null) text = language("en_us").get(key);
        if (text == null) return net.minecraft.client.resources.I18n.format(key, args);
        try {
            return args.length == 0 && text.indexOf('%') < 0 ? text : String.format(Locale.ROOT, text, args);
        } catch (IllegalFormatException e) {
            return text;
        }
    }

    public static boolean exists(String key) {
        return language("en_us").containsKey(key) || !net.minecraft.client.resources.I18n.format(key).equals(key);
    }

    private static String currentCode() {
        String code = net.minecraft.client.Minecraft.getMinecraft().gameSettings.language;
        return code == null ? "en_us" : code.toLowerCase(Locale.ROOT);
    }

    private static Map<String, String> language(String code) {
        return LANGUAGES.computeIfAbsent(code, I18n::load);
    }

    private static Map<String, String> load(String code) {
        try (InputStream in = I18n.class.getResourceAsStream("/assets/craftproxy/lang/" + code + ".json")) {
            if (in == null) return Map.of();
            return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                    new TypeToken<HashMap<String, String>>() {
                    }.getType());
        } catch (IOException e) {
            return Map.of();
        }
    }
}
