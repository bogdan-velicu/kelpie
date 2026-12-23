package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.phys.Vec3;

/**
 * The sounds and particles of the last seconds where the last mobs died, which tell of the boss before it is there. No game state.
 */
final class SpawnSigns {
    private static final long KEPT = 3_000;
    private static final int MOST = 2_000;
    /**
     * From the moment of the kill that brings the boss until it is there, 1.3 s later, this is heard again and again, higher each
     * time: before both bosses these were first logged for, and after none of six other kills.
     */
    private static final String COMING = "sound entity.wither.shoot";
    /** It is repeated sooner than this (ms) for as long as the boss is on its way. */
    private static final long REPEATED = 500;
    /** This near (blocks) to where a mob died. */
    private static final double NEAR = 4;

    private record Sign(String what, Vec3 at, long ms) {
    }

    private final Deque<Sign> signs = new ArrayDeque<>();

    void clear() {
        signs.clear();
    }

    void add(String what, Vec3 at, long now) {
        signs.addLast(new Sign(what, at, now));
        while (signs.size() > MOST || now - signs.getFirst().ms > KEPT) {
            signs.removeFirst();
        }
    }

    /** Whether what comes before a boss was heard near one of {@code places}. */
    boolean coming(List<Vec3> places, long now) {
        return signs.stream().anyMatch(s -> now - s.ms <= REPEATED && s.what.startsWith(COMING) && places.stream().anyMatch(p -> p.distanceTo(s.at) <= NEAR));
    }

    /** Each kind near one of {@code places}: how many, and from when to when (ms ago). */
    String near(List<Vec3> places, long now) {
        Map<String, long[]> kinds = new TreeMap<>();
        for (Sign s : signs) {
            if (now - s.ms <= KEPT && places.stream().anyMatch(p -> p.distanceTo(s.at) <= NEAR)) {
                long[] k = kinds.computeIfAbsent(s.what, w -> new long[]{0, now - s.ms, 0});
                k[0]++;
                k[2] = now - s.ms;
            }
        }
        return kinds.isEmpty() ? "nothing heard or seen" : String.join(", ", kinds.entrySet().stream()
                .map(e -> String.format(Locale.ROOT, "%s x%d (%d to %d ms before)", e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2])).toList());
    }
}
