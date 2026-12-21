package io.github.bogdanvelicu.kelpie.gui.style;

import io.github.bogdanvelicu.kelpie.config.GuiSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The available ClickGUI styles and the persisted choice ({@code gui::style}). */
public final class StyleRegistry {
    private static final List<ClickGuiStyle> STYLES = new ArrayList<>();

    static {
        register(new PanelsStyle());
        register(new SidebarStyle());
        register(new SpotlightStyle());
    }

    private StyleRegistry() {
    }

    /** Adds a style (call from a static initialiser or client init, before the GUI first opens). */
    public static void register(ClickGuiStyle style) {
        STYLES.removeIf(s -> s.id().equals(style.id()));
        STYLES.add(style);
    }

    public static List<ClickGuiStyle> all() {
        return Collections.unmodifiableList(STYLES);
    }

    public static ClickGuiStyle byId(String id) {
        for (ClickGuiStyle s : STYLES) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return STYLES.get(0);
    }

    public static ClickGuiStyle current() {
        return byId(GuiSettings.get("style", STYLES.get(0).id()));
    }

    public static void select(String id) {
        GuiSettings.put("style", byId(id).id());
        GuiSettings.save();
    }
}
