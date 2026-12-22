package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where an entity can be hit from: a mob in a burrow (a hole in a stone wall, like the Treasure Hoarders' in the Upper
 * Mines) is reachable only from in front of the hole, and the stand spots say so.
 */
class EngageTest {
    /** Floor at y 63 for x, z in [-10, 10]; a stone wall at x 0 (y 64-68) with a 1x2 hole at z 0, y 64-65. */
    static final class Burrow implements BlockGetter {
        final Map<BlockPos, BlockState> extra = new HashMap<>();

        @Override
        public BlockState getBlockState(BlockPos p) {
            BlockState e = extra.get(p);
            if (e != null) {
                return e;
            }
            int x = p.getX(), y = p.getY(), z = p.getZ();
            if (Math.abs(x) > 10 || Math.abs(z) > 10) {
                return Blocks.AIR.defaultBlockState();
            }
            if (y == 63 || x <= 0 && x >= -1 && y >= 64 && y <= 68 && !(x == 0 && z == 0 && y <= 65)) {
                return Blocks.STONE.defaultBlockState();
            }
            return Blocks.AIR.defaultBlockState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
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

    /** A mob in the hole: x 0.2-0.8, z 0.2-0.8, standing on the floor. */
    static final AABB MOB = new AABB(0.2, 64, 0.2, 0.8, 65.95, 0.8);

    @Test
    void theMobInTheHoleIsHitFromInFrontOnly() {
        Mc.boot();
        Burrow w = new Burrow();
        // In front of the hole (east of the wall), 2 blocks off: the crosshair gets in.
        assertNotNull(Engage.visiblePoint(w, new Vec3(2.5, 65.62, 0.5), MOB, 2.7));
        // Beside the hole, along the wall: the wall is in the way, though it is as close.
        assertNull(Engage.visiblePoint(w, new Vec3(1.5, 65.62, 2.5), MOB, 2.7));
        // Behind the wall: never.
        assertNull(Engage.visiblePoint(w, new Vec3(-2.5, 65.62, 0.5), MOB, 2.7));
    }

    @Test
    void standSpotsAreInFrontOfTheHole() {
        Mc.boot();
        Burrow w = new Burrow();
        List<BlockPos> spots = Engage.standSpots(w, MOB, 2.7, Set.of(), new BlockPos(5, 64, 5));
        assertFalse(spots.isEmpty(), "no spot");
        for (BlockPos s : spots) {
            assertTrue(s.getX() >= 1, "spot behind or in the wall: " + s);
            assertNotNull(Engage.visiblePoint(w, new Vec3(s.getX() + 0.5, s.getY() + 1.62, s.getZ() + 0.5), MOB, 2.7));
        }
        // The nearest to where the player is comes first.
        assertTrue(spots.get(0).distSqr(new BlockPos(5, 64, 5)) <= spots.get(spots.size() - 1).distSqr(new BlockPos(5, 64, 5)));
    }

    /** Every Emissary on the cached Mines map can be clicked from somewhere near it (a player-sized box on its block). */
    @Test
    void everyEmissaryHasAClickSpot() {
        Mc.boot();
        var cache = io.github.bogdanvelicu.kelpie.testing.RegionWorld.minesCache();
        org.junit.jupiter.api.Assumptions.assumeTrue(cache != null, "no Mines cache here");
        var world = new io.github.bogdanvelicu.kelpie.testing.RegionWorld(cache);
        int[][] emissaries = {{58, 198, -8}, {42, 134, 22}, {-132, 174, -50}, {-72, 153, -10}, {171, 150, 31},
                {-37, 200, -131}, {89, 198, -92}};
        for (int[] e : emissaries) {
            AABB npc = new AABB(e[0] + 0.2, e[1], e[2] + 0.2, e[0] + 0.8, e[1] + 1.8, e[2] + 0.8);
            List<BlockPos> spots = Engage.standSpots(world, npc, 2.7, Set.of(), new BlockPos(e[0] + 4, e[1], e[2]));
            assertFalse(spots.isEmpty(), "no click spot for the Emissary at " + e[0] + " " + e[1] + " " + e[2]);
        }
    }

    @Test
    void aLanternInFrontOfTheHoleBlocksTheCrosshair() {
        Mc.boot();
        Burrow w = new Burrow();
        Vec3 eye = new Vec3(2.5, 65.62, 0.5);
        assertNotNull(Engage.visiblePoint(w, eye, MOB, 2.7));
        // A fence post right in front of the hole: no collision gap the old sight check would see, but the outline
        // (what the crosshair stops at) covers the opening.
        w.extra.put(new BlockPos(1, 64, 0), Blocks.STONE.defaultBlockState());
        w.extra.put(new BlockPos(1, 65, 0), Blocks.STONE.defaultBlockState());
        assertNull(Engage.visiblePoint(w, eye, MOB, 2.7));
    }

    @Test
    void aWalkThatStopsShortOfItsSpotStillReaches() {
        Mc.boot();
        Burrow w = new Burrow();
        AABB mob = new AABB(5.05, 64, 0.05, 5.95, 64.9, 0.95); // in the open
        boolean edge = false;
        for (int a = 0; a < 360; a += 15) {
            Vec3 away = new Vec3(Math.cos(Math.toRadians(a)), 0, Math.sin(Math.toRadians(a)));
            BlockPos from = BlockPos.containing(new Vec3(5.5, 64, 0.5).add(away.scale(4.4)));
            BlockPos nearest = Engage.standSpots(w, mob, 2.7, Set.of(), from).getFirst();
            edge |= !hitsFromShortOf(w, nearest, mob);
            for (BlockPos spot : Engage.walkSpots(w, mob, 2.7, Set.of(), from)) {
                assertTrue(hitsFromShortOf(w, spot, mob), "out of reach a little short of " + spot);
            }
        }
        assertTrue(edge, "the nearest spots are at the edge of the reach, which is why walks do not go there");
    }

    /** Whether {@code mob} is in reach from where a walk to {@code spot} may end, on the side away from the mob. */
    private static boolean hitsFromShortOf(BlockGetter w, BlockPos spot, AABB mob) {
        Vec3 at = Vec3.atBottomCenterOf(spot);
        Vec3 out = at.subtract(mob.getCenter()).multiply(1, 0, 1).normalize().scale(Engage.ARRIVE_TOLERANCE);
        return Engage.visiblePoint(w, at.add(out).add(0, 1.62, 0), mob, 2.7) != null;
    }

    @Test
    void theEdgeOfTheReachIsBetterThanNoSpot() {
        Mc.boot();
        // Every spot well within the reach has failed before: the ones at its edge are left.
        List<BlockPos> all = Engage.standSpots(new Burrow(), MOB, 2.7, Set.of(), new BlockPos(5, 64, 0));
        Set<BlockPos> sure = Set.copyOf(Engage.standSpots(new Burrow(), MOB, 2.7 - Engage.ARRIVE_TOLERANCE, Set.of(), new BlockPos(5, 64, 0)));
        assertTrue(sure.size() < all.size(), "no spot at the edge here");
        assertFalse(Engage.walkSpots(new Burrow(), MOB, 2.7, sure, new BlockPos(5, 64, 0)).isEmpty());
    }
}
