package io.github.bogdanvelicu.kelpie.gui.theme;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.ObjDoubleConsumer;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * A ClickGUI theme: colours ({@link ThemeColor}), geometry, typography, effects and animation
 * speeds. Themes are plain JSON files (see {@code docs/CLICKGUI_THEMES.md}); every field is
 * optional, a missing one keeps the Kelpie Dark default, and out-of-range numbers are clamped.
 *
 * <p>All non-colour fields are described once in {@link #PROPERTIES} so that the JSON reader, the
 * JSON writer and the in-game editor stay in sync automatically.
 */
public final class Theme {

    /** How a panel / window title bar is painted. */
    public enum HeaderStyle { FILLED, GRADIENT, UNDERLINE, MINIMAL }

    /** How on/off settings (and the module toggles of styles that show one) are drawn. */
    public enum ToggleStyle { SWITCH, CHECKBOX, PILL }

    /** How an enabled module row stands out from a disabled one. */
    public enum EnabledStyle { TEXT, FILL, BAR }

    /** File stem under {@code Kelpie/themes/} (not stored inside the JSON). */
    public String id = "kelpie-dark";
    public String name = "Kelpie Dark";
    public String author = "Kelpie";

    final EnumMap<ThemeColor, Integer> colors = new EnumMap<>(ThemeColor.class);

    // layout
    public int panelRadius = 4;
    public int cornerRadius = 3;
    public int padding = 5;
    public int rowHeight = 14;
    public int panelWidth = 112;
    public float fontScale = 1.0f;
    public HeaderStyle headerStyle = HeaderStyle.FILLED;
    public ToggleStyle toggleStyle = ToggleStyle.SWITCH;
    public EnabledStyle enabledStyle = EnabledStyle.BAR;
    public boolean shadow = true;
    public boolean outline = false;
    public boolean textShadow = true;
    public boolean accentToggles = true;
    // backdrop
    public int backdropColor = 0xFF000000;
    public float backdropDim = 0.45f;
    public boolean backdropBlur = false;
    // animation
    public float openSpeed = 1.0f;
    public float hoverSpeed = 1.0f;

    public Theme() {
        colors.put(ThemeColor.BACKGROUND, 0xEE0E1A1E);
        colors.put(ThemeColor.PANEL, 0xFF14262B);
        colors.put(ThemeColor.HEADER, 0xFF17626C);
        colors.put(ThemeColor.HEADER_TEXT, 0xFFFFFFFF);
        colors.put(ThemeColor.ACCENT, 0xFF58BDA2);
        colors.put(ThemeColor.MODULE_ENABLED, 0xFF8EDABF);
        colors.put(ThemeColor.MODULE_DISABLED, 0xFF9BADB0);
        colors.put(ThemeColor.TEXT, 0xFFE2EDEB);
        colors.put(ThemeColor.MUTED_TEXT, 0xFF83989C);
        colors.put(ThemeColor.OUTLINE, 0xFF274249);
        colors.put(ThemeColor.HOVER, 0x1CFFFFFF);
        colors.put(ThemeColor.SLIDER_TRACK, 0xFF21383E);
        colors.put(ThemeColor.SLIDER_FILL, 0xFF2B9A90);
        colors.put(ThemeColor.TOGGLE_OFF, 0xFF36525A);
        colors.put(ThemeColor.SHADOW, 0x70000000);
    }

    public int color(ThemeColor c) {
        Integer v = colors.get(c);
        return v == null ? 0xFFFF00FF : v;
    }

    public void setColor(ThemeColor c, int argb) {
        colors.put(c, argb);
    }

    /** The "on" colour of toggles: the accent when {@link #accentToggles}, else the enabled-module colour. */
    public int toggleOn() {
        return accentToggles ? color(ThemeColor.ACCENT) : color(ThemeColor.MODULE_ENABLED);
    }

    // ── Property descriptors (JSON + editor) ──

    /** One editable, serialisable non-colour field. {@code section} is the JSON object it lives in. */
    public sealed interface Property permits NumberProperty, BoolProperty, ChoiceProperty, ColorProperty {
        String section();

        String key();

        String label();
    }

    public record NumberProperty(String section, String key, String label, double min, double max, double step,
                                 ToDoubleFunction<Theme> getter, ObjDoubleConsumer<Theme> setter) implements Property {
        public double get(Theme t) {
            return getter.applyAsDouble(t);
        }

        public void set(Theme t, double v) {
            double c = Math.max(min, Math.min(max, v));
            if (step > 0) {
                c = Math.round(c / step) * step;
            }
            setter.accept(t, c);
        }

        public boolean integral() {
            return step >= 1 && step == Math.floor(step);
        }
    }

    public record BoolProperty(String section, String key, String label,
                               Predicate<Theme> getter, BiConsumer<Theme, Boolean> setter) implements Property {
        public boolean get(Theme t) {
            return getter.test(t);
        }

        public void set(Theme t, boolean v) {
            setter.accept(t, v);
        }
    }

    public record ChoiceProperty(String section, String key, String label, List<String> options,
                                 Function<Theme, Integer> getter, BiConsumer<Theme, Integer> setter) implements Property {
        public int get(Theme t) {
            return getter.apply(t);
        }

        public void set(Theme t, int index) {
            int n = options.size();
            setter.accept(t, ((index % n) + n) % n);
        }
    }

    public record ColorProperty(String section, String key, String label,
                                Function<Theme, Integer> getter, BiConsumer<Theme, Integer> setter) implements Property {
    }

    private static List<String> lower(Enum<?>[] values) {
        return java.util.Arrays.stream(values).map(v -> v.name().toLowerCase(Locale.ROOT)).toList();
    }

    /** Every non-colour field, in editor order. */
    public static final List<Property> PROPERTIES = List.of(
            new NumberProperty("layout", "panelRadius", "Panel radius", 0, 10, 1, t -> t.panelRadius, (t, v) -> t.panelRadius = (int) v),
            new NumberProperty("layout", "cornerRadius", "Control radius", 0, 6, 1, t -> t.cornerRadius, (t, v) -> t.cornerRadius = (int) v),
            new NumberProperty("layout", "padding", "Padding", 2, 10, 1, t -> t.padding, (t, v) -> t.padding = (int) v),
            new NumberProperty("layout", "rowHeight", "Row height", 11, 22, 1, t -> t.rowHeight, (t, v) -> t.rowHeight = (int) v),
            new NumberProperty("layout", "panelWidth", "Panel width", 90, 180, 2, t -> t.panelWidth, (t, v) -> t.panelWidth = (int) v),
            new NumberProperty("layout", "fontScale", "Font scale", 0.75, 1.5, 0.05, t -> t.fontScale, (t, v) -> t.fontScale = (float) v),
            new ChoiceProperty("layout", "headerStyle", "Header style", lower(HeaderStyle.values()),
                    t -> t.headerStyle.ordinal(), (t, i) -> t.headerStyle = HeaderStyle.values()[i]),
            new ChoiceProperty("layout", "toggleStyle", "Toggle style", lower(ToggleStyle.values()),
                    t -> t.toggleStyle.ordinal(), (t, i) -> t.toggleStyle = ToggleStyle.values()[i]),
            new ChoiceProperty("layout", "enabledStyle", "Enabled look", lower(EnabledStyle.values()),
                    t -> t.enabledStyle.ordinal(), (t, i) -> t.enabledStyle = EnabledStyle.values()[i]),
            new BoolProperty("layout", "shadow", "Shadow", t -> t.shadow, (t, v) -> t.shadow = v),
            new BoolProperty("layout", "outline", "Outline", t -> t.outline, (t, v) -> t.outline = v),
            new BoolProperty("layout", "textShadow", "Text shadow", t -> t.textShadow, (t, v) -> t.textShadow = v),
            new BoolProperty("layout", "accentToggles", "Accent toggles", t -> t.accentToggles, (t, v) -> t.accentToggles = v),
            new ColorProperty("backdrop", "color", "Backdrop colour", t -> t.backdropColor, (t, v) -> t.backdropColor = v | 0xFF000000),
            new NumberProperty("backdrop", "dim", "Backdrop dim", 0, 0.9, 0.05, t -> t.backdropDim, (t, v) -> t.backdropDim = (float) v),
            new BoolProperty("backdrop", "blur", "Backdrop blur", t -> t.backdropBlur, (t, v) -> t.backdropBlur = v),
            new NumberProperty("animation", "openSpeed", "Open speed", 0, 3, 0.25, t -> t.openSpeed, (t, v) -> t.openSpeed = (float) v),
            new NumberProperty("animation", "hoverSpeed", "Hover speed", 0, 3, 0.25, t -> t.hoverSpeed, (t, v) -> t.hoverSpeed = (float) v));

    // ── JSON ──

    /** Serialises every field (pretty-printed, stable key order). */
    public String toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("name", name);
        root.addProperty("author", author);
        JsonObject cols = new JsonObject();
        for (ThemeColor c : ThemeColor.values()) {
            cols.addProperty(c.key, ColorUtil.toHex(color(c)));
        }
        root.add("colors", cols);
        for (Property p : PROPERTIES) {
            JsonObject sec = root.has(p.section()) ? root.getAsJsonObject(p.section()) : new JsonObject();
            root.add(p.section(), sec);
            switch (p) {
                case NumberProperty n -> {
                    double v = n.get(this);
                    if (n.integral()) {
                        sec.addProperty(n.key(), Math.round(v));
                    } else {
                        sec.addProperty(n.key(), Math.round(v * 1000.0) / 1000.0);
                    }
                }
                case BoolProperty b -> sec.addProperty(b.key(), b.get(this));
                case ChoiceProperty ch -> sec.addProperty(ch.key(), ch.options().get(ch.get(this)));
                case ColorProperty cp -> sec.addProperty(cp.key(), ColorUtil.toHex(cp.getter().apply(this) | 0xFF000000));
            }
        }
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root) + "\n";
    }

    /**
     * Parses a theme. Unknown keys are ignored, missing ones keep the defaults, malformed values
     * are skipped (the warning list collects a human-readable note for each).
     *
     * @throws com.google.gson.JsonParseException if the text is not a JSON object at all
     */
    public static Theme fromJson(String id, String json, List<String> warnings) {
        JsonElement el = JsonParser.parseString(json);
        if (!el.isJsonObject()) {
            throw new com.google.gson.JsonParseException("theme root must be a JSON object");
        }
        JsonObject root = el.getAsJsonObject();
        Theme t = new Theme();
        t.id = id;
        t.name = str(root, "name", id);
        t.author = str(root, "author", "");
        if (root.has("colors") && root.get("colors").isJsonObject()) {
            JsonObject cols = root.getAsJsonObject("colors");
            for (ThemeColor c : ThemeColor.values()) {
                if (cols.has(c.key)) {
                    Integer v = cols.get(c.key).isJsonPrimitive() ? ColorUtil.parseHex(cols.get(c.key).getAsString()) : null;
                    if (v == null) {
                        warn(warnings, id, "colors." + c.key + " is not #RRGGBB or #AARRGGBB");
                    } else {
                        t.colors.put(c, v);
                    }
                }
            }
        }
        for (Property p : PROPERTIES) {
            if (!root.has(p.section()) || !root.get(p.section()).isJsonObject()) {
                continue;
            }
            JsonObject sec = root.getAsJsonObject(p.section());
            if (!sec.has(p.key()) || !sec.get(p.key()).isJsonPrimitive()) {
                continue;
            }
            JsonPrimitive v = sec.getAsJsonPrimitive(p.key());
            String where = p.section() + "." + p.key();
            try {
                switch (p) {
                    case NumberProperty n -> n.set(t, v.getAsDouble());
                    case BoolProperty b -> b.set(t, v.isBoolean() ? v.getAsBoolean() : Boolean.parseBoolean(v.getAsString()));
                    case ChoiceProperty ch -> {
                        int i = ch.options().indexOf(v.getAsString().trim().toLowerCase(Locale.ROOT));
                        if (i < 0) {
                            warn(warnings, id, where + " must be one of " + ch.options());
                        } else {
                            ch.set(t, i);
                        }
                    }
                    case ColorProperty cp -> {
                        Integer c = ColorUtil.parseHex(v.getAsString());
                        if (c == null) {
                            warn(warnings, id, where + " is not a hex colour");
                        } else {
                            cp.setter().accept(t, c);
                        }
                    }
                }
            } catch (RuntimeException e) {
                warn(warnings, id, where + ": " + e.getMessage());
            }
        }
        return t;
    }

    private static void warn(List<String> warnings, String id, String msg) {
        if (warnings != null) {
            warnings.add(id + ": " + msg);
        }
    }

    private static String str(JsonObject o, String k, String fallback) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : fallback;
    }

    /** A deep copy (through JSON, so it can never drift from the serialised form). */
    public Theme copy() {
        return fromJson(id, toJson(), null);
    }

    /** Copies every value (not the id) from {@code other} into this instance. */
    public void assign(Theme other) {
        Theme c = other.copy();
        this.name = c.name;
        this.author = c.author;
        this.colors.clear();
        this.colors.putAll(c.colors);
        for (Property p : PROPERTIES) {
            switch (p) {
                case NumberProperty n -> n.setter().accept(this, n.get(c));
                case BoolProperty b -> b.set(this, b.get(c));
                case ChoiceProperty ch -> ch.set(this, ch.get(c));
                case ColorProperty cp -> cp.setter().accept(this, cp.getter().apply(c));
            }
        }
    }

    /** Colour map view for preset builders. */
    Map<ThemeColor, Integer> colorMap() {
        return colors;
    }
}
