package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Where to fight: the middle of open floor, not far, with no other players or bosses about. */
final class Arena {
    /** This much floor (blocks) each way around the middle should be there. */
    static final int FLOOR = 8;
    /** Further (blocks walked) than this is not gone for a better place: the boss gets stronger while its shield is up. */
    static final double FURTHEST = 28;
    /** Another place has to be this much better than here. */
    static final double WORTH_IT = 0.12;
    private static final double PER_BLOCK = 0.008;
    private static final double PLAYER_NEAR = 14;
    private static final double PLAYER_COSTS = 0.3;
    /** Beams reach 20 blocks, and a boss teleports about its player. */
    private static final double BOSS_NEAR = 20;
    private static final double BOSS_COSTS = 0.5;
    private static final double SAME_FLOOR = 6;

    /** Places on a grid this far (blocks) around the player are looked at, besides those of the farm. */
    private static final int GRID = 12;
    private static final int GRID_STEP = 4;

    private Arena() {
    }

    /**
     * The best place to fight at, in reach of {@code from}; {@code from} itself unless another is clearly better.
     *
     * @param places other places that can be walked to
     * @param way    blocks walked to a place, infinite without a way
     */
    static Vec3 choose(Level level, BlockPos from, List<BlockPos> places, ToDoubleFunction<Vec3> way, List<Vec3> players, List<Vec3> bosses) {
        List<BlockPos> all = new ArrayList<>(places);
        for (int dx = -GRID; dx <= GRID; dx += GRID_STEP) {
            for (int dz = -GRID; dz <= GRID; dz += GRID_STEP) {
                all.add(from.offset(dx, 0, dz));
            }
        }
        Vec3 best = Vec3.atBottomCenterOf(from);
        double bestScore = score(open(level, from), 0, best, players, bosses) + WORTH_IT;
        for (BlockPos c : all) {
            Vec3 at = Vec3.atBottomCenterOf(c);
            // The way first: it is looked up, the floor is not.
            double far = way.applyAsDouble(at);
            if (far > FURTHEST || score(1, far, at, players, bosses) <= bestScore || !Engage.standable(level, c)) {
                continue;
            }
            double score = score(open(level, c), far, at, players, bosses);
            if (score > bestScore) {
                bestScore = score;
                best = at;
            }
        }
        return best;
    }

    /** The share of the blocks around {@code c} a player can stand on. */
    static double open(Level level, BlockPos c) {
        int good = 0;
        int all = 0;
        for (int x = -FLOOR; x <= FLOOR; x += 2) {
            for (int z = -FLOOR; z <= FLOOR; z += 2) {
                all++;
                good += Engage.standable(level, c.offset(x, 0, z)) ? 1 : 0;
            }
        }
        return (double) good / all;
    }

    /**
     * How good a place is, higher for better.
     *
     * @param open    {@link #open}
     * @param way     blocks walked to it
     * @param players the other players
     * @param bosses  other players' bosses
     */
    static double score(double open, double way, Vec3 at, List<Vec3> players, List<Vec3> bosses) {
        return open - PER_BLOCK * way - PLAYER_COSTS * crowd(at, players, PLAYER_NEAR) - BOSS_COSTS * crowd(at, bosses, BOSS_NEAR);
    }

    /** 0 with none of them near, up to 1 with one on the spot. */
    private static double crowd(Vec3 at, List<Vec3> them, double near) {
        double most = 0;
        for (Vec3 o : them) {
            if (Math.abs(o.y - at.y) <= SAME_FLOOR) {
                most = Math.max(most, 1 - Math.hypot(o.x - at.x, o.z - at.z) / near);
            }
        }
        return most;
    }
}
