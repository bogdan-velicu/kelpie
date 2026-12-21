package io.github.bogdanvelicu.kelpie.util.record;

import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Turns what the client sees into the lines of one recording (docs/RECORDING.md describes them). Knows nothing of
 * Minecraft: {@link Recorder} feeds it. Times are milliseconds since the recording began.
 */
public final class RecordingLog {
    /** Raised when a line changes its meaning or loses a field, so that scripts can tell. */
    static final int FORMAT = 1;
    /** A position is written at most this often (ms), and only after moving or turning. */
    static final long PATH_EVERY = 500;
    /** A mob out of sight for this long (ms) is gone; shorter gaps are nametags being replaced. */
    static final long GONE_AFTER = 1000;

    /** A mob in view: its nametag's entity id, what the tag says, the mob's own type and place, and whether it is dying. */
    public record Sighting(int id, MobTag tag, String type, double x, double y, double z, boolean dying) { }

    private static final class Known {
        long lastSeen;
        Sighting last;
        double distance;
        boolean died;
    }

    private final Consumer<String> out;
    private final Map<Integer, Known> mobs = new HashMap<>();
    private Map<String, Integer> inventory;
    private String area;
    private String zone;
    private double[] at;
    private long atTime;
    private int deaths;

    public RecordingLog(Consumer<String> out) {
        this.out = out;
    }

    /** The first line. {@code started} is the wall clock, ISO 8601. */
    public void start(String name, String kelpie, String minecraft, String started) {
        JsonObject o = line(0, "start");
        o.addProperty("format", FORMAT);
        o.addProperty("name", name);
        o.addProperty("kelpie", kelpie);
        o.addProperty("minecraft", minecraft);
        o.addProperty("started", started);
        write(o);
    }

    /** The island and the zone in the sidebar; written when either changes. */
    public void place(long t, String newArea, String newZone) {
        if (Objects.equals(area, newArea) && Objects.equals(zone, newZone)) {
            return;
        }
        area = newArea;
        zone = newZone;
        JsonObject o = line(t, "place");
        o.addProperty("area", area);
        o.addProperty("zone", zone);
        write(o);
    }

    /** The player's position and view. */
    public void player(long t, double x, double y, double z, float yaw, float pitch) {
        double[] now = {round(x), round(y), round(z), Math.round(yaw), Math.round(pitch)};
        if (at != null && (t - atTime < PATH_EVERY || Arrays.equals(at, now))) {
            return;
        }
        at = now;
        atTime = t;
        JsonObject o = line(t, "at");
        position(o, x, y, z);
        o.addProperty("yaw", Math.round(yaw));
        o.addProperty("pitch", Math.round(pitch));
        write(o);
    }

    /** Every mob in view now; {@code px, py, pz} is the player. */
    public void mobs(long t, double px, double py, double pz, List<Sighting> seen) {
        for (Sighting s : seen) {
            double dx = s.x() - px;
            double dy = s.y() - py;
            double dz = s.z() - pz;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            Known k = mobs.get(s.id());
            if (k == null) {
                k = new Known();
                mobs.put(s.id(), k);
                appeared(t, s, distance);
            }
            k.lastSeen = t;
            k.last = s;
            k.distance = distance;
            k.died |= s.dying() || s.tag().health() == 0;
        }
        for (Iterator<Map.Entry<Integer, Known>> i = mobs.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Integer, Known> e = i.next();
            if (t - e.getValue().lastSeen >= GONE_AFTER) {
                gone(e.getKey(), e.getValue());
                i.remove();
            }
        }
    }

    private void appeared(long t, Sighting s, double distance) {
        JsonObject o = line(t, "mob");
        o.addProperty("id", s.id());
        o.addProperty("name", s.tag().name());
        o.addProperty("level", s.tag().level());
        o.addProperty("health", s.tag().health());
        o.addProperty("max", s.tag().maxHealth());
        o.addProperty("type", s.type());
        position(o, s.x(), s.y(), s.z());
        o.addProperty("distance", round(distance));
        write(o);
    }

    private void gone(int id, Known k) {
        if (k.died) {
            deaths++;
        }
        JsonObject o = line(k.lastSeen, "gone");
        o.addProperty("id", id);
        o.addProperty("died", k.died);
        o.addProperty("health", k.last.tag().health());
        position(o, k.last.x(), k.last.y(), k.last.z());
        o.addProperty("distance", round(k.distance));
        write(o);
    }

    /** The inventory, item id to count: more of an item than last time was gained. The first call only sets the start. */
    public void inventory(long t, Map<String, Integer> counts) {
        if (inventory != null) {
            GainWatcher.gained(inventory, counts).forEach((id, n) -> amount(t, "item", id, n));
        }
        inventory = new HashMap<>(counts);
    }

    /** A menu was open, where items move without being gained: the next {@link #inventory} call only sets the start. */
    public void forgetInventory() {
        inventory = null;
    }

    /** Items that went into the sacks (negative: came out), by name. */
    public void sacks(long t, Map<String, Integer> items) {
        items.forEach((name, n) -> amount(t, "sack", name, n));
    }

    private void amount(long t, String event, String item, int count) {
        JsonObject o = line(t, event);
        o.addProperty("item", item);
        o.addProperty("count", count);
        write(o);
    }

    private List<String> tab = List.of();

    /** The tab list's widgets (no player entries); written when they change. */
    public void tab(long t, List<String> lines) {
        if (lines.equals(tab)) {
            return;
        }
        tab = List.copyOf(lines);
        JsonObject o = line(t, "tab");
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        lines.forEach(a::add);
        o.add("lines", a);
        write(o);
    }

    /** Something the player wants to remember about this moment. */
    public void note(long t, String text) {
        JsonObject o = line(t, "note");
        o.addProperty("text", text);
        write(o);
    }

    /** The last line. Mobs that died are written first; those still alive in view get no {@code gone} line. */
    public void stop(long t, String why) {
        mobs.forEach((id, k) -> {
            if (k.died) {
                gone(id, k);
            }
        });
        mobs.clear();
        JsonObject o = line(t, "stop");
        o.addProperty("why", why);
        write(o);
    }

    /** Mobs that died so far. */
    public int deaths() {
        return deaths;
    }

    private static JsonObject line(long t, String event) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        o.addProperty("event", event);
        return o;
    }

    private static void position(JsonObject o, double x, double y, double z) {
        o.addProperty("x", round(x));
        o.addProperty("y", round(y));
        o.addProperty("z", round(z));
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private void write(JsonObject o) {
        out.accept(o.toString());
    }
}
