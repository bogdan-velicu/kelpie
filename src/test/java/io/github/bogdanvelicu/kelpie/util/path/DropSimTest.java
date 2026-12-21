package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stepping off an edge onto a single block below it, with nothing around that block: too fast is a long fall. Every
 * walking speed from vanilla to above SkyBlock's cap, with and without Jump Boost, at different depths and directions.
 */
class DropSimTest {
    private static final int TOP = 100;

    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    /** A platform (x -14..0, z -3..3), one block at (dx, dz) that is {@code drop} lower, and air. */
    private static WalkSimTest.SnapWorld ledge(int dx, int dz, int drop, int runOn) {
        BlockSnapshot.Lookup l = (x, y, z) -> {
            boolean platform = x >= -14 && x <= 0 && z >= -3 && z <= 3 && y < TOP && y > TOP - 3;
            boolean below = y == TOP - drop - 1 && x == dx && z >= dz && z <= dz + runOn;
            return platform && !(x == dx && z == dz) || below ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        };
        return new WalkSimTest.SnapWorld(l, null);
    }

    private static List<PathNode> path(int runUp, int dx, int dz, int drop, int runOn) {
        List<PathNode> p = new ArrayList<>();
        for (int x = -runUp; x <= 0; x++) {
            p.add(new PathNode(x, TOP, 0, x == -runUp ? PathNode.Move.START : PathNode.Move.WALK));
        }
        p.add(new PathNode(dx, TOP - drop, dz, PathNode.Move.DESCEND));
        for (int k = 1; k <= runOn; k++) {
            p.add(new PathNode(dx, TOP - drop, dz + k, PathNode.Move.WALK));
        }
        return p;
    }

    @Test
    void landsOnTheBlockBelowTheEdge() {
        Random rnd = new Random(3);
        List<String> missed = new ArrayList<>();
        int all = 0;
        long ticks = 0;
        for (double speed : new double[] {0.1, 0.2, 0.3, 0.4, 0.5}) {
            for (int boost : new int[] {0, 6}) {
                for (int drop : new int[] {1, 2, 3, 6}) {
                    for (int[] at : new int[][] {{1, 0}, {1, 1}}) {
                        for (int runUp : new int[] {0, 2, 9}) {
                            for (int runOn : new int[] {0, 3}) {
                                var world = ledge(at[0], at[1], drop, runOn);
                                var path = path(runUp, at[0], at[1], drop, runOn);
                                Vec3 start = new Vec3(-runUp + 0.5 + rnd.nextDouble(-0.25, 0.25), TOP, 0.5 + rnd.nextDouble(-0.25, 0.25));
                                var r = SimWalk.walk(world, path, new MoveSim.Stats(speed, boost), 300, start, rnd.nextFloat(-180, 180));
                                all++;
                                ticks += r.ticks();
                                if (!r.arrived()) {
                                    missed.add(String.format(Locale.ROOT, "speed %.1f boost %d drop %d to %d,%d after %d blocks, %d on: %s",
                                            speed, boost, drop, at[0], at[1], runUp, runOn, r));
                                }
                            }
                        }
                    }
                }
            }
        }
        System.out.printf(Locale.ROOT, "Drops onto one block: %d/%d landed, %.1f ticks average%n", all - missed.size(), all, (double) ticks / all);
        missed.stream().limit(12).forEach(m -> System.out.println("  " + m));
        assertTrue(missed.isEmpty(), missed.size() + " of " + all + " drops missed, first: " + missed.stream().findFirst().orElse(""));
    }
}
