package io.github.bogdanvelicu.kelpie.gui.theme;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.config.GuiSettings;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Owns the theme files under {@code <game dir>/Kelpie/themes/} and the currently selected theme.
 *
 * <ul>
 *   <li>{@link #init()} (called from {@code ConfigManager.init}) creates the folder, writes any
 *       missing built-in preset, loads every {@code *.json} and re-selects the persisted choice.</li>
 *   <li>{@link #reload()} rescans the folder: "hot reload" from the GUI after editing a file.</li>
 *   <li>The selected theme id is stored through the config system ({@code gui::theme}).</li>
 * </ul>
 * All file I/O is local; nothing here touches the network.
 */
public final class ThemeManager {
    private static final String SELECTED_KEY = "theme";

    private static Path dir;
    private static final List<Theme> THEMES = new ArrayList<>();
    private static final List<String> PROBLEMS = new ArrayList<>();
    private static Theme current = ThemePresets.get(ThemePresets.DEFAULT_ID);
    private static boolean dirty;
    private static boolean initialised;

    private ThemeManager() {
    }

    /** Creates the folder and presets on first run, loads all themes, restores the selection. */
    public static synchronized void init() {
        initialised = true;
        dir = Kelpie.DIR.resolve("themes");
        try {
            Files.createDirectories(dir);
            for (String id : ThemePresets.ids()) {
                Path f = dir.resolve(id + ".json");
                if (!Files.exists(f)) {
                    Files.writeString(f, ThemePresets.get(id).toJson(), StandardCharsets.UTF_8);
                }
            }
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Could not create the theme folder {}", dir, e);
        }
        reload();
    }

    private static void ensureInit() {
        if (!initialised) {
            init();
        }
    }

    /** The themes folder ({@code <game dir>/Kelpie/themes}). */
    public static Path directory() {
        ensureInit();
        return dir;
    }

    /**
     * Rescans the folder. The selected theme keeps its id if the file still exists (its values come
     * from disk again, so unsaved edits are dropped); otherwise falls back to Kelpie Dark.
     */
    public static synchronized void reload() {
        String selected = current != null && initialised ? GuiSettings.get(SELECTED_KEY, current.id) : ThemePresets.DEFAULT_ID;
        THEMES.clear();
        PROBLEMS.clear();
        if (dir != null && Files.isDirectory(dir)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
                for (Path f : files) {
                    String name = f.getFileName().toString();
                    String id = name.substring(0, name.length() - ".json".length());
                    try {
                        THEMES.add(Theme.fromJson(id, Files.readString(f, StandardCharsets.UTF_8), PROBLEMS));
                    } catch (IOException | RuntimeException e) {
                        PROBLEMS.add(id + ": not loaded (" + e.getMessage() + ")");
                        Kelpie.LOGGER.warn("Skipping theme {}: {}", f, e.getMessage());
                    }
                }
            } catch (IOException e) {
                Kelpie.LOGGER.warn("Could not list {}", dir, e);
            }
        }
        // Presets are always selectable even if their files were deleted or broken.
        for (String id : ThemePresets.ids()) {
            if (find(id) == null) {
                THEMES.add(ThemePresets.get(id));
            }
        }
        List<String> order = new ArrayList<>();
        ThemePresets.ids().forEach(order::add);
        THEMES.sort((a, b) -> {
            int ia = order.indexOf(a.id), ib = order.indexOf(b.id);
            if (ia >= 0 || ib >= 0) {
                return Integer.compare(ia < 0 ? Integer.MAX_VALUE : ia, ib < 0 ? Integer.MAX_VALUE : ib);
            }
            return a.name.compareToIgnoreCase(b.name);
        });
        Theme t = find(selected);
        current = t != null ? t : find(ThemePresets.DEFAULT_ID);
        dirty = false;
    }

    private static Theme find(String id) {
        for (Theme t : THEMES) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** The active theme (never null). Mutating it edits the theme live; {@link #markDirty()} afterwards. */
    public static synchronized Theme current() {
        ensureInit();
        return current;
    }

    public static synchronized List<Theme> themes() {
        ensureInit();
        return Collections.unmodifiableList(new ArrayList<>(THEMES));
    }

    /** Parse warnings and files that could not be loaded during the last reload. */
    public static synchronized List<String> problems() {
        return List.copyOf(PROBLEMS);
    }

    /** Selects a theme by id and persists the choice. Unsaved edits of the previous theme are saved first. */
    public static synchronized void select(String id) {
        ensureInit();
        Theme t = find(id);
        if (t == null) {
            return;
        }
        if (dirty && current != t) {
            save(current);
        }
        current = t;
        GuiSettings.put(SELECTED_KEY, id);
        GuiSettings.save();
    }

    /** Cycles to the next (or previous) theme. */
    public static synchronized void cycle(int delta) {
        List<Theme> all = themes();
        int i = all.indexOf(current);
        select(all.get(Math.floorMod(i + delta, all.size())).id);
    }

    public static synchronized void markDirty() {
        dirty = true;
    }

    public static synchronized boolean isDirty() {
        return dirty;
    }

    /** Writes the current theme if it has unsaved edits. */
    public static synchronized void saveIfDirty() {
        if (dirty) {
            save(current);
        }
    }

    /** Writes {@code theme} to {@code <id>.json}. */
    public static synchronized boolean save(Theme theme) {
        ensureInit();
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(theme.id + ".json"), theme.toJson(), StandardCharsets.UTF_8);
            if (theme == current) {
                dirty = false;
            }
            return true;
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Could not save theme {}", theme.id, e);
            return false;
        }
    }

    /** Saves a copy of the current theme under a new id ("my-theme-2" style) and selects it. */
    public static synchronized Theme duplicateCurrent() {
        ensureInit();
        Theme copy = current.copy();
        String base = slug(current.name);
        if (base.isEmpty()) {
            base = "theme";
        }
        if (ThemePresets.isPreset(base) || find(base) != null) {
            base = base + "-custom";
        }
        String id = base;
        for (int n = 2; find(id) != null; n++) {
            id = base + "-" + n;
        }
        copy.id = id;
        copy.name = current.name + (id.endsWith("-custom") ? " Custom" : " Copy");
        copy.author = "You";
        save(copy);
        THEMES.add(copy);
        revertFromDisk(current); // the edits now live in the copy; the original goes back to its file
        dirty = false;
        select(id);
        return copy;
    }

    /** Re-reads {@code theme}'s file into it (or its preset values if the file is gone). */
    private static void revertFromDisk(Theme theme) {
        Path f = dir.resolve(theme.id + ".json");
        try {
            if (Files.exists(f)) {
                theme.assign(Theme.fromJson(theme.id, Files.readString(f, StandardCharsets.UTF_8), null));
                return;
            }
        } catch (IOException | RuntimeException e) {
            Kelpie.LOGGER.warn("Could not re-read theme {}", f, e);
        }
        Theme preset = ThemePresets.get(theme.id);
        if (preset != null) {
            theme.assign(preset);
        }
    }

    /** Restores a built-in preset's original values (in memory and on disk). No-op for themes the player made. */
    public static synchronized boolean resetCurrentToPreset() {
        Theme preset = ThemePresets.get(current.id);
        if (preset == null) {
            return false;
        }
        current.assign(preset);
        return save(current);
    }

    static String slug(String name) {
        StringBuilder sb = new StringBuilder();
        for (char ch : name.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
                sb.append(ch);
            } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }
}
