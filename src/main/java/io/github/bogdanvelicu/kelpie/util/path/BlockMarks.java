package io.github.bogdanvelicu.kelpie.util.path;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The rare blocks of a place, by which the same building is known again elsewhere. The Crystal Hollows put their buildings
 * somewhere else in each lobby, but always the same way round and block for block the same (seen in the recordings of five
 * lobbies), so how far one lies from the other is found by which shift lays the most of these blocks on each other.
 */
public final class BlockMarks {
    /** A block state with more of it than this is no mark; when looking for a building again, more are let through. */
    static final int RARE = 80, RARE_SEEN = 400;
    /** In a wide area, a block state with this much of it says nothing. */
    private static final int COMMON = 2_000;
    /** Marks kept of a building. */
    static final int KEPT = 400;
    /** This many must lie on each other, and this many times as many as with any other shift. */
    static final int ENOUGH = 20;
    static final double CLEAR = 1.5;
    /** The same for a wide area. */
    static final int ENOUGH_WIDE = 55;
    static final double CLEAR_WIDE = 1.35;
    /** What players take, what is put there by chance, and what flows. */
    private static final List<String> CHANGING = List.of("_ore", "stained_glass", "chest", "water", "lava", "fire", "air");

    private final Map<String, List<int[]>> marks;

    BlockMarks(Map<String, List<int[]>> marks) {
        this.marks = marks;
    }

    /** The rare blocks up to {@code r} from {@code home}. */
    static BlockMarks find(BlockSnapshot snap, BlockPos home, int r) {
        Map<BlockState, List<int[]>> all = new IdentityHashMap<>();
        for (int x = home.getX() - r; x <= home.getX() + r; x++) {
            for (int z = home.getZ() - r; z <= home.getZ() + r; z++) {
                for (int y = home.getY() - r; y <= home.getY() + r; y++) {
                    BlockState s = snap.get(x, y, z);
                    if (s == null || s.isAir()) {
                        continue;
                    }
                    List<int[]> of = all.computeIfAbsent(s, k -> new ArrayList<>());
                    if (of.size() <= RARE_SEEN) { // one more than counts: too many
                        of.add(new int[] {x, y, z});
                    }
                }
            }
        }
        Map<String, List<int[]>> out = new HashMap<>();
        all.forEach((s, of) -> {
            String name = s.toString();
            if (of.size() <= RARE_SEEN && CHANGING.stream().noneMatch(name::contains)) {
                out.put(name, of);
            }
        });
        return new BlockMarks(out);
    }

    /** The blocks of the same kinds as these between {@code min} and {@code max}: to look for this building in a wide area. */
    public BlockMarks sameIn(BlockSnapshot snap, BlockPos min, BlockPos max) {
        Map<BlockState, List<int[]>> of = new IdentityHashMap<>();
        Map<String, List<int[]>> out = new HashMap<>();
        List<int[]> other = List.of();
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                for (int y = min.getY(); y <= max.getY(); y++) {
                    BlockState s = snap.get(x, y, z);
                    if (s == null || s.isAir()) {
                        continue;
                    }
                    List<int[]> list = of.get(s);
                    if (list == null) {
                        String name = s.toString();
                        list = marks.containsKey(name) ? out.computeIfAbsent(name, k -> new ArrayList<>()) : other;
                        of.put(s, list);
                    }
                    if (list != other && list.size() < COMMON) {
                        list.add(new int[] {x, y, z});
                    }
                }
            }
        }
        out.values().removeIf(l -> l.size() >= COMMON);
        return new BlockMarks(out);
    }

    /** The few to remember a building by: the rarest first. */
    public BlockMarks kept() {
        Map<String, List<int[]>> out = new HashMap<>();
        int n = 0;
        for (Map.Entry<String, List<int[]>> e : marks.entrySet().stream().filter(e -> e.getValue().size() <= RARE)
                .sorted(Comparator.comparingInt((Map.Entry<String, List<int[]>> e) -> e.getValue().size()).thenComparing(Map.Entry::getKey)).toList()) {
            if (n + e.getValue().size() > KEPT) {
                break;
            }
            n += e.getValue().size();
            out.put(e.getKey(), e.getValue());
        }
        return new BlockMarks(out);
    }

    public int size() {
        return marks.values().stream().mapToInt(List::size).sum();
    }

    /** How far {@code here} has the building these marks are of from where they were taken, {x, y, z}; null when it isn't known again. */
    public int[] shiftTo(BlockMarks here) {
        Votes v = votes(here);
        return v.most >= ENOUGH && v.most >= CLEAR * v.second ? v.shift() : null;
    }

    /**
     * The same for {@code here} from a wide area ({@link #sameIn}) that need not have the building at all: parts of it are found
     * elsewhere too. In seven saved lobbies the Lost Precursor City had 66 to 231 of its marks in place, and up to 45 lay on each
     * other by chance.
     */
    public int[] shiftIn(BlockMarks here) {
        Votes v = votes(here);
        return v.most >= ENOUGH_WIDE && v.most >= CLEAR_WIDE * v.second ? v.shift() : null;
    }

    /** The shift that lays the most blocks on each other, how many, and how many the next best does. */
    private record Votes(long best, int most, int second) {
        int[] shift() {
            return new int[] {BlockPos.getX(best), BlockPos.getY(best), BlockPos.getZ(best)};
        }
    }

    private Votes votes(BlockMarks here) {
        Long2IntOpenHashMap votes = new Long2IntOpenHashMap();
        marks.forEach((state, of) -> {
            for (int[] b : here.marks.getOrDefault(state, List.of())) {
                for (int[] a : of) {
                    votes.addTo(BlockPos.asLong(b[0] - a[0], b[1] - a[1], b[2] - a[2]), 1);
                }
            }
        });
        long best = 0;
        int most = 0, second = 0;
        for (Long2IntOpenHashMap.Entry e : votes.long2IntEntrySet()) {
            if (e.getIntValue() > most) {
                second = most;
                most = e.getIntValue();
                best = e.getLongKey();
            } else {
                second = Math.max(second, e.getIntValue());
            }
        }
        return new Votes(best, most, second);
    }

    public JsonObject write() {
        JsonObject out = new JsonObject();
        marks.forEach((state, of) -> {
            JsonArray list = new JsonArray();
            of.forEach(p -> {
                list.add(p[0]);
                list.add(p[1]);
                list.add(p[2]);
            });
            out.add(state, list);
        });
        return out;
    }

    public static BlockMarks read(JsonObject json) {
        Map<String, List<int[]>> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : json.entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            List<int[]> of = new ArrayList<>();
            for (int i = 0; i + 2 < a.size(); i += 3) {
                of.add(new int[] {a.get(i).getAsInt(), a.get(i + 1).getAsInt(), a.get(i + 2).getAsInt()});
            }
            out.put(e.getKey(), of);
        }
        return new BlockMarks(out);
    }
}
