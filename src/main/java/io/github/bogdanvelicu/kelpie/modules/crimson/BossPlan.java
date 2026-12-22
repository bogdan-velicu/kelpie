package io.github.bogdanvelicu.kelpie.modules.crimson;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Which miniboss to go to next: the one that can be fought soonest, counting the way there and its respawn. */
final class BossPlan {
    /** Minibosses come back about two minutes after they were killed. */
    static final long RESPAWN_MS = 120_000;
    /** Sprinting speed, and how much longer the ways of the island are than the straight line. */
    private static final double BLOCKS_PER_SECOND = 5.6, DETOUR = 1.4;

    private BossPlan() {
    }

    /**
     * The open miniboss quest of {@code quests} to do next, or null when none is left that {@code allowed} lets through.
     *
     * @param backAt when a boss killed on this run is back (ms), by name
     */
    static FactionQuest next(List<FactionQuest> quests, Predicate<String> allowed, Map<String, Long> backAt, BlockPos from, long now) {
        FactionQuest best = null;
        double bestWait = Double.MAX_VALUE;
        for (FactionQuest q : quests) {
            if (q.done() || q.kind() != FactionQuest.Kind.MINIBOSS || !allowed.test(q.name())) {
                continue;
            }
            double walk = Math.sqrt(q.stand().distSqr(from)) * DETOUR / BLOCKS_PER_SECOND;
            double wait = Math.max(walk, (backAt.getOrDefault(q.name(), 0L) - now) / 1000.0);
            if (wait < bestWait) {
                best = q;
                bestWait = wait;
            }
        }
        return best;
    }
}
