package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Etherwarps in a plan: used where they save time, for the reach and the mana this player has; and flights that end near their spot. */
class EtherwarpPlanTest {
    private static final TravelCompareTest.Solid PLAIN = (x, y, z) -> y < 100;
    /** 60 wide, no bottom. */
    private static final TravelCompareTest.Solid GAP = (x, y, z) -> (x < 5 || x >= 50) && y < 100;
    /** A cliff 20 high. */
    private static final TravelCompareTest.Solid CLIFF = (x, y, z) -> y < (x >= 30 ? 120 : 100);
    private static final BlockPos FROM = new BlockPos(0, 100, 0);

    @BeforeAll
    static void boot() {
        TravelCompareTest.boot();
    }

    @AfterEach
    void eye() {
        WarpEye.reset();
    }

    private static PathSettings player() {
        return new PathSettings().allowWater(false).runSpeed(0.4 * PathSettings.RUN_PER_SPEED).flight(12, 23).warp(61, 90);
    }

    private static PathResult plan(TravelCompareTest.Solid w, PathSettings s, BlockPos to) {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> w.at(x, y, z) ? TravelCompareTest.stone : TravelCompareTest.air, -40, 60, -60, 130, 170, 60);
        return TravelPlanner.plan(snap, FROM, Goal.block(to), s, () -> false, System.nanoTime());
    }

    private static long warps(PathResult r) {
        return r.nodes().stream().filter(n -> n.move() == PathNode.Move.WARP).count();
    }

    @Test
    void crossesAGapInOneClick() {
        PathResult r = plan(GAP, player(), new BlockPos(56, 100, 0));
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(1, warps(r), r.nodes().toString());
        PathResult without = plan(GAP, player().warp(0, 0), new BlockPos(56, 100, 0));
        assertEquals(0, warps(without));
        assertTrue(r.ticks() < without.ticks(), r.ticks() + " against " + without.ticks());
    }

    @Test
    void goesNoFurtherThanTheItemReaches() {
        for (int reach : new int[] {57, 61}) {
            PathResult r = plan(PLAIN, player().warp(reach, 90), new BlockPos(110, 100, 0));
            assertTrue(warps(r) > 0, reach + ": " + r.nodes());
            for (int i = 1; i < r.nodes().size(); i++) {
                if (r.nodes().get(i).move() == PathNode.Move.WARP) {
                    assertTrue(r.nodes().get(i).center().distanceTo(r.nodes().get(i - 1).center()) <= reach + 1, r.nodes().toString());
                }
            }
        }
    }

    @Test
    void notWithoutTheManaNorWhereItFailedBefore() {
        BlockPos to = new BlockPos(56, 100, 0);
        assertEquals(0, warps(plan(GAP, player().mana(80, 0.1, 80), to)), "never enough mana");
        PathResult r = plan(GAP, player(), to);
        PathNode land = r.nodes().stream().filter(n -> n.move() == PathNode.Move.WARP).findFirst().orElseThrow();
        PathSettings s = player();
        s.noWarp.add(land.pos().asLong());
        assertTrue(plan(GAP, s, to).nodes().stream().noneMatch(n -> n.move() == PathNode.Move.WARP && n.pos().equals(land.pos())));
    }

    @Test
    void aShortWalkStaysAWalk() {
        PathResult r = plan(PLAIN, player(), new BlockPos(14, 100, 3));
        assertEquals(0, r.hops(), r.nodes().toString());
    }

    @Test
    void theSideOfABlockWillDoToGetOnTopOfIt() {
        TeleportPlanner.Blocks w = (x, y, z) -> CLIFF.at(x, y, z) ? BlockClass.of(TravelCompareTest.stone) : BlockClass.of(TravelCompareTest.air);
        Vec3 eye = new Vec3(0.5, 101.27, 0.5);
        Vec3 aim = TeleportPlanner.etherAim(w, eye, 30, 120, 0, 61);
        assertNotNull(aim);
        Vec3 d = aim.subtract(eye).normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.asin(d.y));
        int[] l = new TravelAbility.Etherwarp(61).land((x, y, z) -> !CLIFF.at(x, y, z), 0.5, 100, 0.5, yaw, pitch);
        assertEquals(List.of(30, 120, 0), List.of(l[0], l[1], l[2]));
        assertEquals(1, warps(plan(CLIFF, player(), new BlockPos(40, 120, 0))), "up the cliff in one click");
    }

    @Test
    void learnsTheHeightTheServerLooksFrom() {
        Transmission.Free g = (x, y, z) -> !PLAIN.at(x, y, z);
        int[] l = new TravelAbility.Etherwarp(61, 1.54).land(g, 0.5, 100, 0.5, 0, 4);
        WarpEye.ended(g, new Vec3(0.5, 100, 0.5), 0, 4, 61, l[0], l[1], l[2]);
        assertEquals(1.54, WarpEye.height());
        WarpEye.ended(g, new Vec3(0.5, 100, 0.5), 0, 4, 61, l[0], l[1], l[2]);
        assertEquals(1.54, WarpEye.height());
        WarpEye.ended(g, new Vec3(0.5, 100, 0.5), 0, 4, 61, 0, 100, 5);
        assertEquals(1.54, WarpEye.height(), "somewhere no height explains says nothing");
    }

    /** From a report: a full teleport ended three blocks past the spot, and the player went back and forth over it five times. */
    @Test
    void aFlightThatEndsNearItsSpotIsWalkedOnFrom() {
        PathNode land = new PathNode(46, 115, 73, PathNode.Move.FLIGHT, 0, 0, 1, List.of());
        TravelCompareTest.MadeUp floor = new TravelCompareTest.MadeUp((x, y, z) -> y < (z >= 75 ? 116 : 115));
        assertTrue(PathExecutor.walkOver(floor, new Vec3(47.5, 116, 76.5), 116, land, land, 0.6f));
        TravelCompareTest.MadeUp ditch = new TravelCompareTest.MadeUp((x, y, z) -> y < 115 && z != 74);
        assertFalse(PathExecutor.walkOver(ditch, new Vec3(47.5, 115, 76.5), 115, land, land, 0.6f), "a gap between");
        assertFalse(PathExecutor.walkOver(floor, new Vec3(46.5, 116, 85.5), 116, land, land, 0.6f), "too far off");
    }
}
