package io.github.bogdanvelicu.kelpie.dev.bridge;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Which events a reader wants: event types (empty = all) and, for particle/sound events only, id
 * patterns plus an optional radius from the player. Id patterns: {@code minecraft:dust}, bare
 * {@code dust} (= {@code minecraft:dust}), or a trailing-{@code *} prefix such as {@code entity.player.*}.
 */
record EventFilter(Set<String> types, List<String> ids, double radius) {
    static final EventFilter ALL = new EventFilter(Set.of(), List.of(), 0);

    static EventFilter of(Set<String> types, String idsCsv, double radius) {
        return new EventFilter(types == null ? Set.of() : types, parseIds(idsCsv), Math.max(0, radius));
    }

    static List<String> parseIds(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) {
            return out;
        }
        for (String raw : csv.split(",")) {
            String p = raw.trim().toLowerCase(Locale.ROOT);
            if (p.isEmpty()) {
                continue;
            }
            if (!p.contains(":") && !p.startsWith("*")) {
                p = "minecraft:" + p;
            }
            out.add(p);
        }
        return out;
    }

    /** True when this filter narrows particles/sounds (so it can also exempt them from the cap). */
    boolean hasNoiseFilter() {
        return !ids.isEmpty() || radius > 0;
    }

    /** Does a particle/sound with this id at this distance match the id/radius part? */
    boolean matchesNoise(String id, double dist) {
        if (radius > 0 && !(dist <= radius)) {
            return false;
        }
        if (ids.isEmpty()) {
            return true;
        }
        String want = id.toLowerCase(Locale.ROOT);
        for (String p : ids) {
            if (p.endsWith("*") ? want.startsWith(p.substring(0, p.length() - 1)) : want.equals(p)) {
                return true;
            }
        }
        return false;
    }

    boolean test(JsonObject event) {
        String type = event.get("type").getAsString();
        if (!types.isEmpty() && !types.contains(type)) {
            return false;
        }
        if (hasNoiseFilter() && (type.equals("particle") || type.equals("sound"))) {
            JsonObject d = event.getAsJsonObject("data");
            double dist = d.has("dist") && !d.get("dist").isJsonNull() ? d.get("dist").getAsDouble() : Double.NaN;
            return matchesNoise(d.get("id").getAsString(), dist);
        }
        return true;
    }
}
