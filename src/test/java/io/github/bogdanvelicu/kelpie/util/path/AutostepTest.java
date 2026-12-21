package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Walking with a raised step height (Autostep Talisman): whole blocks are walked up, not jumped. */
class AutostepTest {
    static final MoveSim.Stats AUTOSTEP = new MoveSim.Stats(0.4, 6, 1.0F);
    private static final BlockPos FROM = new BlockPos(0, 100, 0);
    private static final BlockPos TOP = new BlockPos(16, 110, 0);

    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    /** One block up per block from x 5 to x 14. */
    private static WalkSimTest.SnapWorld stairs() {
        var stone = Blocks.STONE.defaultBlockState();
        return WalkSimTest.world((x, y, z) -> x >= 5 && y <= 99 + Math.min(10, x - 4) ? stone : null);
    }

    private static List<PathNode> plan(WalkSimTest.SnapWorld w, BlockPos to, MoveSim.Stats stats) {
        PathResult r = Pathfinder.search(w.snap(), FROM, Goal.block(to), new PathSettings()
                .applyJumpBoost(stats.jumpBoost() - 1).stepHeight(stats.stepHeight()), () -> false, System.nanoTime());
        assertEquals(PathResult.Status.FOUND, r.status());
        return r.nodes();
    }

    private static long count(List<PathNode> path, PathNode.Move move) {
        return path.stream().filter(n -> n.move() == move).count();
    }

    @Test
    void walksUpWholeBlocks() {
        var w = stairs();
        List<PathNode> path = plan(w, TOP, AUTOSTEP);
        assertEquals(10, count(path, PathNode.Move.STEP), path.toString());
        assertEquals(0, count(path, PathNode.Move.ASCEND), path.toString());
        int[] jumps = {0};
        SimWalk.OBSERVER = (p, i, step, steer, turned, pos) -> jumps[0] += step.jump() == WalkSteer.Jump.PRESS ? 1 : 0;
        SimWalk.Result with;
        try {
            with = SimWalk.walk(w, path, AUTOSTEP, 400);
        } finally {
            SimWalk.OBSERVER = null;
        }
        SimWalk.Result without = SimWalk.walk(w, plan(w, TOP, WalkSimTest.HYPIXEL), WalkSimTest.HYPIXEL, 400);
        System.out.println("[autostep] stairs of 10: " + with.ticks() + " ticks, jumping " + without.ticks());
        assertTrue(with.arrived() && without.arrived(), with + " / " + without);
        assertEquals(0, jumps[0], "jumps");
        assertTrue(with.ticks() < without.ticks(), with + " / " + without);
    }

    @Test
    void jumpsWithoutTheTalisman() {
        List<PathNode> path = plan(stairs(), TOP, MoveSim.Stats.VANILLA);
        assertEquals(0, count(path, PathNode.Move.STEP), path.toString());
        assertEquals(10, count(path, PathNode.Move.ASCEND), path.toString());
    }

    /** Two blocks at once are still a jump. */
    @Test
    void jumpsTwoBlocks() {
        var stone = Blocks.STONE.defaultBlockState();
        var w = WalkSimTest.world((x, y, z) -> x >= 5 && y <= 101 ? stone : null);
        List<PathNode> path = plan(w, new BlockPos(10, 102, 0), AUTOSTEP);
        assertEquals(1, count(path, PathNode.Move.ASCEND), path.toString());
        assertTrue(SimWalk.walk(w, path, AUTOSTEP, 400).arrived());
    }

    /** Stepping up lifts the head first: under a ceiling two blocks up the way is the lane without it. */
    @Test
    void needsHeadroom() {
        var stone = Blocks.STONE.defaultBlockState();
        var w = WalkSimTest.world((x, y, z) -> {
            if (z < 0 || z > 2) {
                return y <= 106 ? stone : null;
            }
            return x >= 5 ? y == 100 || y >= 103 ? stone : null : y >= (z == 2 ? 104 : 102) ? stone : null;
        });
        List<PathNode> path = plan(w, new BlockPos(10, 101, 0), AUTOSTEP);
        assertTrue(path.stream().filter(n -> n.move() == PathNode.Move.STEP).allMatch(n -> n.z() == 2), path.toString());
        SimWalk.Result r = SimWalk.walk(w, path, AUTOSTEP, 400);
        assertTrue(r.arrived(), r.toString());
    }

    /** The talisman is put away on the way up: the steps still planned are jumped. */
    @Test
    void stillArrivesWhenTheTalismanIsGone() {
        var w = stairs();
        for (MoveSim.Stats now : List.of(MoveSim.Stats.VANILLA, WalkSimTest.HYPIXEL)) {
            SimWalk.Result r = SimWalk.walk(w, plan(w, TOP, AUTOSTEP), now, 600);
            System.out.println("[autostep] planned with it, walked without: " + r);
            assertTrue(r.arrived(), now + ": " + r);
        }
    }

    /** Up a diagonal of whole blocks the walker heads straight, as it does on slabs. */
    @Test
    void climbsADiagonalSlope() {
        var stone = Blocks.STONE.defaultBlockState();
        var w = WalkSimTest.world((x, y, z) -> x >= 0 && z >= 0 && y < 100 + Math.min(12, Math.min(x, z)) ? stone : null);
        List<PathNode> path = plan(w, new BlockPos(14, 112, 14), AUTOSTEP);
        SimWalk.Result r = SimWalk.walk(w, path, AUTOSTEP, 400);
        System.out.println("[autostep] diagonal slope: " + r);
        assertTrue(r.arrived(), r.toString());
    }
}
