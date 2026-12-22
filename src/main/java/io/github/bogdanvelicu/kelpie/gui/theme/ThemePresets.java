package io.github.bogdanvelicu.kelpie.gui.theme;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor.*;

/**
 * The built-in themes. On first run each is written to {@code Kelpie/themes/<id>.json}; from then
 * on the file is the source of truth (edit it freely). A missing preset file is re-created on the
 * next start, and the editor's "Reset" button restores a preset's original values.
 */
public final class ThemePresets {
    public static final String DEFAULT_ID = "kelpie-dark";

    private static final Map<String, Theme> PRESETS = new LinkedHashMap<>();

    static {
        add("kelpie-dark", "Kelpie Dark", t -> {
            // Theme defaults are Kelpie Dark.
        });
        add("kelpie-light", "Kelpie Light", t -> {
            set(t, BACKGROUND, 0xF2F3F8F7);
            set(t, PANEL, 0xFFE4EEEC);
            set(t, HEADER, 0xFF17626C);
            set(t, HEADER_TEXT, 0xFFFFFFFF);
            set(t, ACCENT, 0xFF1B7478);
            set(t, MODULE_ENABLED, 0xFF17626C);
            set(t, MODULE_DISABLED, 0xFF4C5E61);
            set(t, TEXT, 0xFF0E2327);
            set(t, MUTED_TEXT, 0xFF5C6F72);
            set(t, OUTLINE, 0xFFC9D9D6);
            set(t, HOVER, 0x14000000);
            set(t, SLIDER_TRACK, 0xFFCBDAD7);
            set(t, SLIDER_FILL, 0xFF258B89);
            set(t, TOGGLE_OFF, 0xFFB3C4C1);
            set(t, SHADOW, 0x38000000);
            t.textShadow = false;
            t.outline = true;
            t.backdropColor = 0xFF082A33;
            t.backdropDim = 0.3f;
            t.enabledStyle = Theme.EnabledStyle.BAR;
        });
        add("midnight-purple", "Midnight Purple", t -> {
            set(t, BACKGROUND, 0xF00B0718);
            set(t, PANEL, 0xFF150E2B);
            set(t, HEADER, 0xFF2A1659);
            set(t, HEADER_TEXT, 0xFFE9D5FF);
            set(t, ACCENT, 0xFFC026D3);
            set(t, MODULE_ENABLED, 0xFFF0ABFC);
            set(t, MODULE_DISABLED, 0xFF8E84B0);
            set(t, TEXT, 0xFFEDE9FE);
            set(t, MUTED_TEXT, 0xFF7C72A0);
            set(t, OUTLINE, 0xFF3B2A6B);
            set(t, HOVER, 0x24C026D3);
            set(t, SLIDER_TRACK, 0xFF24184A);
            set(t, SLIDER_FILL, 0xFFC026D3);
            set(t, TOGGLE_OFF, 0xFF3A2D63);
            set(t, SHADOW, 0x90000000);
            t.headerStyle = Theme.HeaderStyle.GRADIENT;
            t.enabledStyle = Theme.EnabledStyle.FILL;
            t.panelRadius = 6;
            t.outline = true;
            t.backdropColor = 0xFF0A0418;
            t.backdropDim = 0.55f;
            t.backdropBlur = true;
        });
        add("ocean", "Ocean", t -> {
            set(t, BACKGROUND, 0xEE0B1D2A);
            set(t, PANEL, 0xFF10293A);
            set(t, HEADER, 0xFF0E7490);
            set(t, HEADER_TEXT, 0xFFECFEFF);
            set(t, ACCENT, 0xFF22D3EE);
            set(t, MODULE_ENABLED, 0xFF67E8F9);
            set(t, MODULE_DISABLED, 0xFF8BA6B8);
            set(t, TEXT, 0xFFE0F2FE);
            set(t, MUTED_TEXT, 0xFF6B8FA6);
            set(t, OUTLINE, 0xFF1E4A63);
            set(t, HOVER, 0x2022D3EE);
            set(t, SLIDER_TRACK, 0xFF173B51);
            set(t, SLIDER_FILL, 0xFF06B6D4);
            set(t, TOGGLE_OFF, 0xFF24506A);
            set(t, SHADOW, 0x80001018);
            t.headerStyle = Theme.HeaderStyle.UNDERLINE;
            t.toggleStyle = Theme.ToggleStyle.PILL;
            t.panelRadius = 5;
            t.backdropColor = 0xFF001220;
            t.backdropDim = 0.4f;
        });
        add("monochrome", "Monochrome", t -> {
            set(t, BACKGROUND, 0xFA0A0A0A);
            set(t, PANEL, 0xFF121212);
            set(t, HEADER, 0xFFFFFFFF);
            set(t, HEADER_TEXT, 0xFF000000);
            set(t, ACCENT, 0xFFFFFFFF);
            set(t, MODULE_ENABLED, 0xFFFFFFFF);
            set(t, MODULE_DISABLED, 0xFFA6A6A6);
            set(t, TEXT, 0xFFEDEDED);
            set(t, MUTED_TEXT, 0xFF8F8F8F);
            set(t, OUTLINE, 0xFF2E2E2E);
            set(t, HOVER, 0x1AFFFFFF);
            set(t, SLIDER_TRACK, 0xFF2A2A2A);
            set(t, SLIDER_FILL, 0xFFFFFFFF);
            set(t, TOGGLE_OFF, 0xFF3D3D3D);
            set(t, SHADOW, 0x90000000);
            t.panelRadius = 3;
            t.cornerRadius = 2;
            t.outline = true;
            t.textShadow = false; // smears black text on the white headers
            t.enabledStyle = Theme.EnabledStyle.BAR;
            t.toggleStyle = Theme.ToggleStyle.CHECKBOX; // a switch's knob is white: lost on a white "on"
            t.backdropDim = 0.6f;
        });
        add("high-contrast", "High Contrast", t -> {
            set(t, BACKGROUND, 0xFF000000);
            set(t, PANEL, 0xFF000000);
            set(t, HEADER, 0xFFFFD400);
            set(t, HEADER_TEXT, 0xFF000000);
            set(t, ACCENT, 0xFFFFD400);
            set(t, MODULE_ENABLED, 0xFFFFD400);
            set(t, MODULE_DISABLED, 0xFFFFFFFF);
            set(t, TEXT, 0xFFFFFFFF);
            set(t, MUTED_TEXT, 0xFFD0D0D0);
            set(t, OUTLINE, 0xFFFFFFFF);
            set(t, HOVER, 0x40FFFFFF);
            set(t, SLIDER_TRACK, 0xFF404040);
            set(t, SLIDER_FILL, 0xFFFFD400);
            set(t, TOGGLE_OFF, 0xFF606060);
            set(t, SHADOW, 0x00000000);
            t.panelRadius = 0;
            t.cornerRadius = 0;
            t.shadow = false;
            t.outline = true;
            t.textShadow = false;
            t.enabledStyle = Theme.EnabledStyle.FILL;
            t.toggleStyle = Theme.ToggleStyle.CHECKBOX;
            t.rowHeight = 15;
            t.backdropDim = 0.75f;
            t.openSpeed = 0f;
            t.hoverSpeed = 0f;
        });
        add("terminal", "Terminal", t -> {
            set(t, BACKGROUND, 0xF0050A05);
            set(t, PANEL, 0xFF0A140A);
            set(t, HEADER, 0xFF0F2410);
            set(t, HEADER_TEXT, 0xFF4ADE80);
            set(t, ACCENT, 0xFF4ADE80);
            set(t, MODULE_ENABLED, 0xFF86EFAC);
            set(t, MODULE_DISABLED, 0xFF4D7A57);
            set(t, TEXT, 0xFFBBF7D0);
            set(t, MUTED_TEXT, 0xFF3F7A4C);
            set(t, OUTLINE, 0xFF166534);
            set(t, HOVER, 0x1C4ADE80);
            set(t, SLIDER_TRACK, 0xFF123018);
            set(t, SLIDER_FILL, 0xFF22C55E);
            set(t, TOGGLE_OFF, 0xFF1F3D25);
            set(t, SHADOW, 0x00000000);
            t.panelRadius = 0;
            t.cornerRadius = 0;
            t.shadow = false;
            t.outline = true;
            t.headerStyle = Theme.HeaderStyle.MINIMAL;
            t.toggleStyle = Theme.ToggleStyle.CHECKBOX;
            t.enabledStyle = Theme.EnabledStyle.TEXT;
            t.rowHeight = 12;
            t.backdropDim = 0.6f;
        });
    }

    private ThemePresets() {
    }

    private static void set(Theme t, ThemeColor c, int argb) {
        t.colorMap().put(c, argb);
    }

    private static void add(String id, String name, Consumer<Theme> body) {
        Theme t = new Theme();
        t.id = id;
        t.name = name;
        t.author = "Kelpie";
        body.accept(t);
        PRESETS.put(id, t);
    }

    /** Built-in preset ids, in display order. */
    public static Iterable<String> ids() {
        return PRESETS.keySet();
    }

    /** A fresh copy of the preset, or {@code null} if {@code id} is not built in. */
    public static Theme get(String id) {
        Theme t = PRESETS.get(id);
        return t == null ? null : t.copy();
    }

    public static boolean isPreset(String id) {
        return PRESETS.containsKey(id);
    }
}
