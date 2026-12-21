package io.github.bogdanvelicu.kelpie.config;

import java.util.Map;
import java.util.TreeMap;

/**
 * ClickGUI preferences (chosen style, chosen theme, per-style panel layout / collapsed state /
 * scroll) as plain string key/values. They live in the same {@code kelpie.properties} file
 * as the module settings, under the {@code gui::} prefix: {@link ConfigManager} loads them with the
 * rest of the config and writes them back on every save, so the GUI never touches that file itself.
 */
public final class GuiSettings {
    /** Prefix of every GUI key inside the shared properties file. */
    public static final String PREFIX = "gui::";

    private static final Map<String, String> VALUES = new TreeMap<>();

    private GuiSettings() {
    }

    /** The stored value for {@code key} (without the prefix), or {@code fallback}. */
    public static synchronized String get(String key, String fallback) {
        String v = VALUES.get(key);
        return v == null ? fallback : v;
    }

    /** Stores a value in memory; call {@link #save()} (or let any other config save) to persist it. */
    public static synchronized void put(String key, String value) {
        if (value == null) {
            VALUES.remove(key);
        } else {
            VALUES.put(key, value);
        }
    }

    /** Persists the whole config file now (module settings included; the file is tiny). */
    public static void save() {
        ConfigManager.save();
    }

    static synchronized Map<String, String> snapshot() {
        return new TreeMap<>(VALUES);
    }

    static synchronized void loadFrom(Map<String, String> loaded) {
        VALUES.clear();
        VALUES.putAll(loaded);
    }
}
