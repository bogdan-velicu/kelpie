package io.github.bogdanvelicu.kelpie.util.hypixel;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.Kelpie;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The NPCs seen while playing, by island. One that is not where it was remembered is forgotten
 * ({@link #missing}). Saved as JSON; NPCs of the Crystal Hollows and the Garden last until the player leaves the lobby.
 */
public final class NpcMemory {
    /** Closer than this (blocks) an NPC has not moved. */
    static final double SAME_PLACE = 1.0;
    /**
     * How near (blocks) the player has to be to a remembered spot to see for certain that nobody is there; an NPC seen
     * this near to it is the one remembered.
     */
    public static final double LOOK = 8;
    /** Scans in a row ({@link NpcWatch}, one a second) without the NPC before it counts as gone. */
    public static final int MISSES = 5;

    private final List<NpcSpot> spots = new ArrayList<>();
    private final Map<NpcSpot, Integer> misses = new HashMap<>();
    /** Spots of the shipped list where nobody was, and the looks in a row that lead there. */
    private final Set<NpcSpot> empty = new HashSet<>();
    private final Map<NpcSpot, Integer> listedMisses = new HashMap<>();
    private int version;

    public List<NpcSpot> all() {
        return List.copyOf(spots);
    }

    /** Goes up with every change. */
    public int version() {
        return version;
    }

    /**
     * Takes in everybody seen at one time; true when something changed. One seen within {@value #LOOK} blocks of a
     * remembered one of its name is that one. Farther off it may be another of the same name (the Hub has some), so the
     * remembered one stays until its spot is seen empty ({@link #missing}).
     */
    public boolean see(List<NpcSpot> seen) {
        boolean changed = false;
        Map<NpcSpot, NpcSpot> known = pairs(seen, spots);
        for (NpcSpot s : seen) {
            NpcSpot before = known.get(s);
            if (before != null && before.distanceTo(s) <= SAME_PLACE || spots.contains(s)) {
                continue;
            }
            spots.remove(before);
            spots.add(s);
            changed = true;
        }
        if (changed) {
            version++;
        }
        return changed;
    }

    /**
     * The player stands at (x, y, z) and sees the floating names {@code present}. Forgets and returns the remembered NPCs
     * that should be right here and have not been for {@value #MISSES} looks in a row.
     */
    public List<NpcSpot> missing(String island, double x, double y, double z, List<NpcSpot> present) {
        List<NpcSpot> gone = new ArrayList<>();
        NpcSpot me = new NpcSpot("", island, x, y, z);
        Map<NpcSpot, NpcSpot> there = pairs(spots, present);
        for (NpcSpot s : all()) {
            if (!s.island().equals(island) || s.distanceTo(me) > LOOK || there.containsKey(s)) {
                misses.remove(s);
            } else if (misses.merge(s, 1, Integer::sum) >= MISSES) {
                forget(s);
                gone.add(s);
            }
        }
        return gone;
    }

    /**
     * The same for the list that comes with the mod: remembers which of its spots are empty; true when that changed. The
     * list is rougher than what was seen, so somebody of that name within {@link NpcDirectory#NEAR} blocks fills a spot.
     */
    public boolean lookAtListed(List<NpcSpot> listed, String island, double x, double y, double z, List<NpcSpot> present) {
        boolean changed = false;
        NpcSpot me = new NpcSpot("", island, x, y, z);
        for (NpcSpot s : listed) {
            if (!s.island().equals(island) || s.distanceTo(me) > LOOK) {
                listedMisses.remove(s);
            } else if (present.stream().anyMatch(o -> o.distanceTo(s) <= NpcDirectory.NEAR && same(s, o))) {
                listedMisses.remove(s);
                if (empty.remove(s)) {
                    version++;
                    changed = true;
                }
            } else if (!empty.contains(s) && listedMisses.merge(s, 1, Integer::sum) >= MISSES) {
                changed |= markEmpty(s);
            }
        }
        return changed;
    }

    /** Notes that nobody is at a spot of the list; false when that was known. */
    public boolean markEmpty(NpcSpot listed) {
        listedMisses.remove(listed);
        if (!empty.add(listed)) {
            return false;
        }
        version++;
        return true;
    }

    /** The spots of the list that were empty when the player last looked. */
    public Set<NpcSpot> empty() {
        return Set.copyOf(empty);
    }

    /** Who of {@code a} is who of {@code b}: same name, at most {@value #LOOK} blocks apart, the nearest first, each once. */
    private static Map<NpcSpot, NpcSpot> pairs(List<NpcSpot> a, List<NpcSpot> b) {
        record Pair(NpcSpot a, NpcSpot b, double apart) {
        }
        List<Pair> all = new ArrayList<>();
        for (NpcSpot s : a) {
            for (NpcSpot o : b) {
                double apart = s.distanceTo(o);
                if (apart <= LOOK && same(s, o)) {
                    all.add(new Pair(s, o, apart));
                }
            }
        }
        all.sort(Comparator.comparingDouble(Pair::apart));
        Map<NpcSpot, NpcSpot> out = new HashMap<>();
        Set<NpcSpot> taken = new HashSet<>();
        for (Pair p : all) {
            if (!out.containsKey(p.a()) && taken.add(p.b())) {
                out.put(p.a(), p.b());
            }
        }
        return out;
    }

    /** Drops one entry; false when it is not remembered. */
    public boolean forget(NpcSpot spot) {
        misses.remove(spot);
        version++;
        return spots.remove(spot);
    }

    /** The player left the lobby: what only held there is dropped. */
    public void leftLobby() {
        spots.removeIf(NpcMemory::lobbyOnly);
        misses.clear();
        empty.removeIf(NpcMemory::lobbyOnly);
        listedMisses.clear();
        version++;
    }

    private static boolean lobbyOnly(NpcSpot s) {
        return NpcPlace.lobbyOnly(s.island());
    }

    private static boolean same(NpcSpot a, NpcSpot b) {
        return a.island().equals(b.island()) && NpcDirectory.plain(a.name()).equals(NpcDirectory.plain(b.name()));
    }

    // --- file -------------------------------------------------------------------------------------

    public String json() {
        JsonObject root = new JsonObject();
        root.add("islands", byIsland(spots));
        root.add("empty", byIsland(empty));
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
    }

    private static JsonObject byIsland(Collection<NpcSpot> spots) {
        JsonObject islands = new JsonObject();
        spots.stream().filter(s -> !lobbyOnly(s))
                .sorted(Comparator.comparing(NpcSpot::island).thenComparing(NpcSpot::name).thenComparing(NpcSpot::x))
                .forEach(s -> {
                    if (!islands.has(s.island())) {
                        islands.add(s.island(), new JsonArray());
                    }
                    JsonObject o = new JsonObject();
                    o.addProperty("name", s.name());
                    o.addProperty("x", s.x());
                    o.addProperty("y", s.y());
                    o.addProperty("z", s.z());
                    islands.getAsJsonArray(s.island()).add(o);
                });
        return islands;
    }

    /** Written beside the file and moved over it, so a crash leaves the old one whole. */
    public static void write(Path file, String json) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Reads {@code file}; one that cannot be read is set aside as {@code .broken} and the memory starts empty. */
    public static NpcMemory load(Path file) {
        NpcMemory m = new NpcMemory();
        if (!Files.exists(file)) {
            return m;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            read(root.getAsJsonObject("islands"), m.spots);
            if (root.get("empty") instanceof JsonObject empty) { // not in older files
                read(empty, m.empty);
            }
        } catch (IOException | RuntimeException e) {
            Kelpie.LOGGER.warn("NPC memory unreadable, starting a new one: {}", e.toString());
            m.spots.clear();
            m.empty.clear();
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // the next save writes over it
            }
        }
        return m;
    }

    private static void read(JsonObject islands, Collection<NpcSpot> into) {
        for (Map.Entry<String, JsonElement> i : islands.entrySet()) {
            if (i.getValue().isJsonArray()) {
                i.getValue().getAsJsonArray().forEach(e -> add(i.getKey(), e, into));
            }
        }
    }

    private static void add(String island, JsonElement e, Collection<NpcSpot> into) {
        try {
            JsonObject o = e.getAsJsonObject();
            into.add(new NpcSpot(o.get("name").getAsString(), island, o.get("x").getAsDouble(), o.get("y").getAsDouble(),
                    o.get("z").getAsDouble()));
        } catch (RuntimeException ex) {
            Kelpie.LOGGER.warn("NPC memory: left out {} on {}", e, island);
        }
    }
}
