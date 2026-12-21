package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Paths that lead through stone: solid rock with a pocket at x 0 and another at x 20, both on level 64. */
class DigTest {
    private final Map<BlockPos, Block> world = new HashMap<>();
    private final DigRule rule = new DigRule(DigRule.HARD_STONE, () -> -1);
    private static final BlockPos A = new BlockPos(0, 64, 0);
    private static final BlockPos B = new BlockPos(20, 64, 0);

    @BeforeEach
    void rock() {
        Mc.boot();
        for (BlockPos p : List.of(A, A.above(), B, B.above())) {
            world.put(p, Blocks.AIR);
        }
    }

    private BlockState at(int x, int y, int z) {
        return world.getOrDefault(new BlockPos(x, y, z), Blocks.STONE).defaultBlockState();
    }

    private PathResult search(BlockPos to, DigRule dig) {
        BlockSnapshot snap = BlockSnapshot.of(this::at, -30, 40, -30, 50, 90, 30);
        return Pathfinder.search(snap, A, Goal.block(to), new PathSettings().allowPartial(false).dig(dig), () -> false, System.nanoTime());
    }

    /** Every block taken out along the path. */
    private static List<BlockPos> dug(PathResult r) {
        List<PathNode> n = r.nodes();
        return java.util.stream.IntStream.range(1, n.size()).boxed().flatMap(i -> Digger.cells(n.get(i - 1), n.get(i)).stream()).toList();
    }

    @Test
    void digsStraightThroughOnlyWhenAllowed() {
        assertEquals(PathResult.Status.FAILED, search(B, null).status());
        PathResult r = search(B, rule);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(21, r.nodes().size(), "straight");
    }

    @Test
    void digsUpAndDown() {
        for (int y : new int[] {60, 68}) {
            BlockPos to = new BlockPos(10, y, 0);
            PathResult r = search(to, rule);
            assertEquals(PathResult.Status.FOUND, r.status(), "to y " + y);
            for (int i = 1; i < r.nodes().size(); i++) {
                assertFalse(Digger.cells(r.nodes().get(i - 1), r.nodes().get(i)).isEmpty(), "one step at a time");
            }
        }
    }

    @Test
    void leavesFluidsAndOtherBlocksAlone() {
        for (int y = 60; y <= 70; y++) {
            for (int z = -3; z <= 3; z++) {
                world.put(new BlockPos(10, y, z), y == 65 && z == 0 ? Blocks.LAVA : Blocks.PRISMARINE);
            }
        }
        PathResult r = search(B, rule);
        assertEquals(PathResult.Status.FOUND, r.status());
        for (BlockPos p : dug(r)) {
            assertTrue(at(p.getX(), p.getY(), p.getZ()).isAir() || rule.kind(at(p.getX(), p.getY(), p.getZ())), "dug " + p);
            assertTrue(p.distManhattan(new BlockPos(10, 65, 0)) > 1, "next to the lava: " + p);
        }
    }

    @Test
    void goesAroundWhatDoesNotBreakAndNeverIntoAProtectedBox() {
        rule.refuse(new BlockPos(10, 64, 0), 2);
        assertTrue(dug(search(B, rule)).stream().noneMatch(rule::refused));
        DigRule boxed = new DigRule(DigRule.HARD_STONE, () -> -1).except(new BlockPos(15, 0, -30), new BlockPos(25, 255, 30));
        assertEquals(PathResult.Status.FAILED, search(B, boxed).status());
    }

    @Test
    void theWalkStopsInFrontOfTheFirstBlockInTheWay() {
        PathResult r = search(B, rule);
        world.put(new BlockPos(1, 64, 0), Blocks.AIR);
        world.put(new BlockPos(1, 65, 0), Blocks.AIR);
        var level = new Rock();
        assertEquals(2, Digger.end(level, rule, r.nodes(), 1));
        assertTrue(Digger.visible(level, new net.minecraft.world.phys.Vec3(1.5, 65.62, 0.5), new BlockPos(2, 65, 0)) != null);
        assertTrue(Digger.visible(level, new net.minecraft.world.phys.Vec3(1.5, 65.62, 0.5), new BlockPos(3, 65, 0)) == null, "behind another block");
    }

    @Test
    void aFloorDugAwayAheadIsNoticedAndMended() {
        PathResult r = search(B, rule);
        var level = new Rock();
        assertEquals(-1, Digger.undercut(level, r.nodes(), 1));
        world.put(new BlockPos(3, 63, 0), Blocks.AIR);
        assertEquals(3, Digger.undercut(level, r.nodes(), 1));
        List<BlockPos> on = Digger.rejoin(level, r.nodes(), 3);
        assertFalse(on.contains(new BlockPos(3, 64, 0)));
        PathResult way = Pathfinder.search(BlockSnapshot.of(this::at, -10, 40, -10, 30, 90, 10), A, Goal.oneOf(on),
                new PathSettings().allowPartial(false).dig(rule), () -> false, System.nanoTime());
        List<PathNode> joined = Digger.join(way.nodes(), r.nodes());
        assertEquals(-1, Digger.undercut(level, joined, 1));
        assertEquals(A, joined.getFirst().pos());
        assertEquals(B, joined.getLast().pos());
        assertEquals(joined.size(), joined.stream().map(PathNode::pos).distinct().count(), "nothing walked twice");
        for (int i = 1; i < joined.size(); i++) {
            assertTrue(joined.get(i).pos().distManhattan(joined.get(i - 1).pos()) <= 2, "no hole in the path at " + i);
        }
    }

    @Test
    void lavaIsNoFloor() {
        PathResult r = search(B, rule);
        world.put(new BlockPos(3, 63, 0), Blocks.LAVA);
        assertEquals(3, Digger.undercut(new Rock(), r.nodes(), 1));
        assertFalse(Digger.rejoin(new Rock(), r.nodes(), 2).contains(new BlockPos(3, 64, 0)));
    }

    @Test
    void severalBlocksInARowThatDoNotBreakMeanThatDiggingIsUseless() {
        for (int round = 0; round < 2; round++) {
            for (int i = 1; i < DigRule.MAX_FAILURES; i++) {
                rule.failed(new BlockPos(round, 70 + i, 0));
                assertFalse(rule.useless());
            }
            BlockPos dug = new BlockPos(round, 60, 0);
            world.put(dug, Blocks.AIR);
            rule.broke(dug, 0);
            rule.check(new Rock(), DigRule.STAYS_GONE_MS);
        }
        for (int i = 0; i < DigRule.MAX_FAILURES; i++) {
            rule.failed(new BlockPos(5, 70 + i, 0));
        }
        assertTrue(rule.useless());
        assertTrue(rule.refused(new BlockPos(5, 70, 0)), "and the next search goes around it");
    }

    @Test
    void aBlockThatComesBackIsNotDugAway() {
        BlockPos p = new BlockPos(3, 64, 0);
        world.put(p, Blocks.AIR);
        rule.broke(p, 0);
        rule.check(new Rock(), DigRule.STAYS_GONE_MS - 1);
        assertEquals(0, rule.broken(), "too early to say");
        assertFalse(rule.refused(p));
        world.remove(p);
        rule.check(new Rock(), DigRule.STAYS_GONE_MS);
        assertEquals(0, rule.broken(), "no headway");
        assertTrue(rule.refused(p));
    }

    @Test
    void aProtectedBlockIsRefusedWhenItTurnsUpInTheWay() {
        assertTrue(new DigRule(DigRule.HARD_STONE, () -> -1).except(A, B).refused(new BlockPos(10, 64, 0)));
    }

    @Test
    void aPathToWhereOneStandsIsFound() {
        PathResult r = search(A, rule);
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(1, r.nodes().size());
    }

    @Test
    void climbsAndDropsFollowTheJumpBoostBothWays() {
        PathSettings s = new PathSettings().maxFall(4);
        s.applyJumpBoost(5);
        assertEquals(5, s.maxJump);
        assertEquals(9, s.maxFall);
        PathSettings later = s.copy().applyJumpBoost(-1);
        assertEquals(1, later.maxJump, "the boost ran out");
        assertEquals(4, later.maxFall);
        assertEquals(-1, later.jumpAmplifier);
        assertEquals(1, s.climbWith(-1));
        assertEquals(5, later.applyJumpBoost(5).maxJump);
    }

    private final class Rock implements net.minecraft.world.level.BlockGetter {
        @Override
        public BlockState getBlockState(BlockPos p) {
            return at(p.getX(), p.getY(), p.getZ());
        }

        @Override
        public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }
}
