package io.github.bogdanvelicu.kelpie.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.config.GuiSettings;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Everything one ClickGUI style remembers between openings and restarts: panel positions and
 * collapsed flags, scroll offsets, expanded rows and free-form values (selected category, …).
 * Each style has its own instance, so switching styles never scrambles another style's layout.
 * Persisted as a small JSON blob under {@code gui::state.<styleId>} through {@link GuiSettings}.
 */
public final class StyleState {
    /** One movable panel. */
    public static final class PanelState {
        public int x, y;
        public boolean collapsed;
        /** Body height budget from the default layout (0 = grow down to the dock). */
        public int maxH;
    }

    private static final Map<String, StyleState> LOADED = new HashMap<>();

    public final String styleId;
    /** Set once a style has laid out its panels for the first time. */
    public boolean placed;
    public final Map<String, PanelState> panels = new LinkedHashMap<>();
    public final Map<String, Float> scroll = new HashMap<>();
    public final Set<String> expanded = new LinkedHashSet<>();
    public final Map<String, String> values = new HashMap<>();

    private StyleState(String styleId) {
        this.styleId = styleId;
    }

    /** The (lazily loaded) state of {@code styleId}. */
    public static synchronized StyleState of(String styleId) {
        return LOADED.computeIfAbsent(styleId, StyleState::load);
    }

    /** Writes every loaded style state into the config and saves it. */
    public static synchronized void saveAll() {
        for (StyleState s : LOADED.values()) {
            GuiSettings.put("state." + s.styleId, s.toJson());
        }
        GuiSettings.save();
    }

    /** Forgets every in-memory state (tests use it to prove states reload from the config). */
    static synchronized void dropCache() {
        LOADED.clear();
    }

    public PanelState panel(String id) {
        return panels.computeIfAbsent(id, k -> new PanelState());
    }

    public float scroll(String id) {
        return scroll.getOrDefault(id, 0f);
    }

    public boolean toggleExpanded(String key) {
        if (!expanded.remove(key)) {
            expanded.add(key);
            return true;
        }
        return false;
    }

    public String value(String key, String fallback) {
        return values.getOrDefault(key, fallback);
    }

    String toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("placed", placed);
        JsonObject ps = new JsonObject();
        panels.forEach((k, p) -> {
            JsonObject j = new JsonObject();
            j.addProperty("x", p.x);
            j.addProperty("y", p.y);
            j.addProperty("collapsed", p.collapsed);
            if (p.maxH > 0) {
                j.addProperty("maxH", p.maxH);
            }
            ps.add(k, j);
        });
        o.add("panels", ps);
        JsonObject sc = new JsonObject();
        scroll.forEach((k, v) -> {
            if (v != 0f) {
                sc.addProperty(k, v);
            }
        });
        o.add("scroll", sc);
        JsonArray ex = new JsonArray();
        expanded.forEach(ex::add);
        o.add("expanded", ex);
        JsonObject vs = new JsonObject();
        values.forEach(vs::addProperty);
        o.add("values", vs);
        return o.toString();
    }

    private static StyleState load(String styleId) {
        StyleState s = new StyleState(styleId);
        String raw = GuiSettings.get("state." + styleId, null);
        if (raw == null) {
            return s;
        }
        try {
            JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
            s.placed = o.has("placed") && o.get("placed").getAsBoolean();
            if (o.has("panels")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("panels").entrySet()) {
                    JsonObject j = e.getValue().getAsJsonObject();
                    PanelState p = s.panel(e.getKey());
                    p.x = j.get("x").getAsInt();
                    p.y = j.get("y").getAsInt();
                    p.collapsed = j.has("collapsed") && j.get("collapsed").getAsBoolean();
                    p.maxH = j.has("maxH") ? j.get("maxH").getAsInt() : 0;
                }
            }
            if (o.has("scroll")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("scroll").entrySet()) {
                    s.scroll.put(e.getKey(), e.getValue().getAsFloat());
                }
            }
            if (o.has("expanded")) {
                o.getAsJsonArray("expanded").forEach(e -> s.expanded.add(e.getAsString()));
            }
            if (o.has("values")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("values").entrySet()) {
                    s.values.put(e.getKey(), e.getValue().getAsString());
                }
            }
        } catch (RuntimeException e) {
            // A hand-mangled value just resets this style's layout.
            return new StyleState(styleId);
        }
        return s;
    }
}
