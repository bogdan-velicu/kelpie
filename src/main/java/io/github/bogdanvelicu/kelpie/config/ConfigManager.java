package io.github.bogdanvelicu.kelpie.config;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Loads and saves every module's enabled state, keybind, and setting values, plus the ClickGUI
 * preferences held by {@link GuiSettings} (keys prefixed {@code gui::}).
 *
 * <p>Uses {@link Properties} (a flat key/value text file) rather than a JSON library: it is part of
 * the JDK (no extra dependency, identical on every Minecraft version) and module settings already
 * serialize to/from strings. Keys are built from the live module/setting names on both save
 * and load, so a name that happens to contain the {@code "::"} separator never causes a collision.
 *
 * <p>Call {@link #init()} once at client startup, after all modules are registered. After load, any
 * later change (a toggle, a rebind, a setting edit) persists automatically through the change hooks.
 */
public final class ConfigManager {
    private static final String FILE_NAME = "kelpie.properties";

    private static Path path;
    private static volatile boolean loading;

    private ConfigManager() {
    }

    /** Resolves the config path, loads it, then installs the auto-save hooks. */
    public static void init() {
        path = Kelpie.DIR.resolve("config").resolve(FILE_NAME);
        boolean firstLaunch = !Files.exists(path);
        load();
        if (firstLaunch) {
            ModuleManager.getModules().stream().filter(Module::startsOn).forEach(toEnable::add);
            save(); // first launch: write the defaults, so Kelpie/config/kelpie.properties is there to read and edit
        }
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(c -> enableRestored());
        // ClickGUI themes: creates Kelpie/themes/ with the built-in presets on first run.
        io.github.bogdanvelicu.kelpie.gui.theme.ThemeManager.init();
        // Installed only after the initial load, so loading does not trigger saves.
        Module.onChanged = ConfigManager::save;
        Setting.onChanged = ConfigManager::save;
    }

    /** Applies the saved config to the registered modules. No-op if the file does not exist. */
    public static synchronized void load() {
        if (path == null || !Files.exists(path)) {
            return;
        }
        Properties props = new Properties();
        loading = true;
        try (Reader r = Files.newBufferedReader(path)) {
            props.load(r);
            apply(props, ModuleManager.getModules());
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Failed to read config at {}", path, e);
        } finally {
            loading = false;
        }
        KeyMapping.resetMapping();
        if (Minecraft.getInstance() != null && Minecraft.getInstance().gui != null) {
            enableRestored();
        }
    }

    /**
     * Applies {@code props} to {@code modules} and the GUI preferences. Entries for modules or settings that no longer
     * exist, or that this build does not have, are ignored. Split out of {@link #load} so tests can run it on their own.
     */
    static void apply(Properties props, Iterable<Module> modules) {
        migrate(props);
        Map<String, String> gui = new TreeMap<>();
        for (String k : props.stringPropertyNames()) {
            if (k.startsWith(GuiSettings.PREFIX)) {
                gui.put(k.substring(GuiSettings.PREFIX.length()), props.getProperty(k));
            }
        }
        GuiSettings.loadFrom(gui);
        toEnable.clear();
        for (Module m : modules) {
            String enabled = props.getProperty(key("enabled", m.getName()));
            if ((enabled == null ? m.startsOn() : Boolean.parseBoolean(enabled.trim())) && m.restoresOnLaunch()) {
                toEnable.add(m);
            }
            KeyMapping km = KeybindManager.mappingFor(m);
            String bound = props.getProperty(key("key", m.getName()));
            if (km != null && bound != null) {
                try {
                    km.setKey(InputConstants.getKey(bound.trim()));
                } catch (RuntimeException ignored) {
                    // an unknown key name: leave it unbound
                }
            }
            String mods = props.getProperty(key("keymods", m.getName()));
            if (mods != null) {
                try {
                    KeybindManager.setModifiers(m, Integer.parseInt(mods.trim()));
                } catch (NumberFormatException ignored) {
                    // hand-edited garbage: keep the plain key
                }
            }
            for (Setting<?> s : m.getSettings()) {
                String value = props.getProperty(key("set", s.owner(m.getName()), s.getName()));
                if (value != null) {
                    s.deserialize(value);
                }
            }
        }
    }

    /** Modules to switch back on once the game has started (see {@link #enableRestored}). */
    private static final java.util.List<Module> toEnable = new java.util.ArrayList<>();

    /**
     * Switches on the modules the config had on. Not during the first load, which runs while the game is still being
     * built (no GUI, no window): a module's start-up code may use them. Called again once the client has started; a
     * module that fails to start is logged and left off instead of taking the game down.
     */
    public static synchronized void enableRestored() {
        boolean wasLoading = loading;
        loading = true;
        try {
            for (Module m : toEnable) {
                try {
                    m.setEnabled(true);
                } catch (RuntimeException e) {
                    Kelpie.LOGGER.warn("Could not switch {} back on: {}", m.getName(), e.toString(), e);
                    try {
                        m.setEnabled(false);
                    } catch (RuntimeException ignored) {
                        // left as it is
                    }
                }
            }
            toEnable.clear();
        } finally {
            loading = wasLoading;
        }
    }

    /** Writes the current state of every module to disk. */
    public static synchronized void save() {
        if (path == null || loading) {
            return;
        }
        Properties props = new Properties();
        props.setProperty(VERSION_KEY, Integer.toString(VERSION));
        for (Module m : ModuleManager.getModules()) {
            props.setProperty(key("enabled", m.getName()), Boolean.toString(m.isEnabled() || toEnable.contains(m)));
            KeyMapping km = KeybindManager.mappingFor(m);
            if (km != null && !km.isUnbound()) {
                props.setProperty(key("key", m.getName()), km.saveString());
            }
            if (KeybindManager.modifiersOf(m) != 0) {
                props.setProperty(key("keymods", m.getName()), Integer.toString(KeybindManager.modifiersOf(m)));
            }
            for (Setting<?> s : m.getSettings()) {
                props.setProperty(key("set", s.owner(m.getName()), s.getName()), s.serialize());
            }
        }
        for (Map.Entry<String, String> e : GuiSettings.snapshot().entrySet()) {
            props.setProperty(GuiSettings.PREFIX + e.getKey(), e.getValue());
        }
        try {
            Files.createDirectories(path.getParent());
            try (Writer w = Files.newBufferedWriter(path)) {
                props.store(w, "Kelpie configuration");
            }
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Failed to write config at {}", path, e);
        }
    }

    /**
     * Version of the saved layout. Every value is saved, defaults included, so a changed default or a reshaped
     * setting reaches existing configs only through a step in {@link #migrate}.
     */
    static final int VERSION = 4;
    static final String VERSION_KEY = "config::version";

    /**
     * Brings a config saved by an older version up to {@link #VERSION}: one step per version, on the raw entries, before
     * they reach the modules. A config without a version is version 1.
     */
    static void migrate(Properties props) {
        int from;
        try {
            from = Integer.parseInt(props.getProperty(VERSION_KEY, "1").trim());
        } catch (NumberFormatException e) {
            from = 1;
        }
        if (from < 2) {
            // One value for every macro in place of one each: the careful end of what was set.
            merge(props, "Turn Time", "All Macros", "Mining Macro", "Chest Solver", "Metal Detector Macro");
            merge(props, "Mana Reserve", "All Macros", "Mining Macro", "Commissions Macro", "Nucleus Route",
                    "Faction Dailies");
            merge(props, "Click Delay", "All Experiments", "Auto Chronomatron", "Auto Superpairs", "Auto Ultrasequencer");
        }
        if (from < 3) {
            // Macros take the weapon you hold or last fought with (WeaponChoice); the old slot is not carried over.
            drop(props, "Weapon Slot", "Dwarven Commissions Macro", "Glacite Commissions Macro", "Mob Farm",
                    "Fishing Macro", "Faction Dailies");
        }
        if (from < 4) {
            // One planner that runs and teleports in place of four Travel Modes: off only for who walked everywhere.
            boolean any = false;
            boolean teleported = false;
            for (String m : new String[] {"Mining Macro", "Commissions Macro", "Nucleus Route", "Faction Dailies"}) {
                String v = props.getProperty(key("set", m, "Travel Mode"));
                any |= v != null;
                teleported |= v != null && !v.trim().equals("0");
            }
            if (any) {
                props.setProperty(key("set", "All Macros", "Allow Teleporting"), Boolean.toString(teleported));
            }
        }
    }

    /** Saves the highest value {@code setting} has in {@code modules} under {@code group}; nothing when none has one. */
    private static void merge(Properties props, String setting, String group, String... modules) {
        double most = Double.NEGATIVE_INFINITY;
        for (String m : modules) {
            String v = props.getProperty(key("set", m, setting));
            try {
                most = v == null ? most : Math.max(most, Double.parseDouble(v.trim()));
            } catch (NumberFormatException ignored) {
                // hand-edited garbage: not counted
            }
        }
        if (most > Double.NEGATIVE_INFINITY) {
            props.setProperty(key("set", group, setting), Double.toString(most));
        }
    }

    /** Removes a setting that is gone from each of {@code modules}. */
    private static void drop(Properties props, String setting, String... modules) {
        for (String m : modules) {
            props.remove(key("set", m, setting));
        }
    }

    private static String key(String... parts) {
        return String.join("::", parts);
    }
}
