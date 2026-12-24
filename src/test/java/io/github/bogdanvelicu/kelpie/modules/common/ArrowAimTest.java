package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shots against an arrow flown tick by tick the way the game does it. */
class ArrowAimTest {
    private static final Vec3 FROM = new Vec3(0, 65.5, 0);

    /** How near the arrow of {@code shot} comes to the target, moving both a tick at a time. */
    private static double miss(ArrowAim.Shot shot, double speed, Vec3 target, Vec3 velocity, double delay) {
        Vec3 pos = FROM;
        Vec3 v = shot.direction().scale(speed);
        Vec3 goal = target.add(velocity.scale(delay));
        double best = Double.MAX_VALUE;
        for (int t = 0; t < 80; t++) {
            for (int i = 0; i <= 50; i++) { // within the tick, both move in a straight line
                best = Math.min(best, pos.add(v.scale(i / 50.0)).distanceTo(goal.add(velocity.scale(i / 50.0))));
            }
            pos = pos.add(v);
            goal = goal.add(velocity);
            v = v.scale(0.99).add(0, -0.05, 0);
        }
        return best;
    }

    @Test
    void theArrowMeetsATargetStandingOrMoving() {
        for (Vec3 target : List.of(new Vec3(5, 65, 0), new Vec3(-20, 70, 14), new Vec3(3, 50, 30), new Vec3(0, 64, -45))) {
            for (Vec3 velocity : List.of(Vec3.ZERO, new Vec3(0.3, 0, 0), new Vec3(-0.1, 0.05, 0.25))) {
                for (double speed : new double[] {1.8, 3, 5}) {
                    ArrowAim.Shot s = ArrowAim.solve(FROM, target, velocity, 4, speed);
                    assertNotNull(s);
                    double miss = miss(s, speed, target, velocity, 4);
                    assertTrue(miss < 0.1, target + " moving " + velocity + " at " + speed + ": missed by " + miss);
                }
            }
        }
    }

    @Test
    void outOfRangeIsNoShot() {
        assertNull(ArrowAim.solve(FROM, new Vec3(0, 300, 0), Vec3.ZERO, 0, 3));
        assertNull(ArrowAim.solve(FROM, new Vec3(5, 65, 0), new Vec3(4, 0, 0), 0, 3), "faster than the arrow");
    }

    @Test
    void aWallStopsTheShotAndTheSpotsAreWhereThereIsNone() {
        Mc.boot();
        EngageTest.Burrow w = new EngageTest.Burrow(); // a wall at x -1 to 0, y 64 to 68, along all of z
        AABB mob = new AABB(-6.3, 64, -0.3, -5.7, 65.8, 0.3);
        assertNull(BowAttack.shot(w, new Vec3(5.5, 65.62, 3.5), mob, Vec3.ZERO, 0, 3));
        assertNotNull(BowAttack.shot(w, new Vec3(-6, 65.62, 8.5), mob, Vec3.ZERO, 0, 3));
        List<BlockPos> spots = BowAttack.spots(w, mob, Set.of(), new BlockPos(-2, 64, 0), 3);
        assertFalse(spots.isEmpty());
        for (BlockPos s : spots) {
            assertTrue(s.getX() < -1 || s.getY() > 68, "behind the wall: " + s);
            double d = Engage.distance(new Vec3(s.getX() + 0.5, s.getY() + 1.62, s.getZ() + 0.5), mob);
            assertTrue(d >= BowAttack.NEAR && d <= BowAttack.SETTLE, "at " + d);
        }
    }

    @Test
    void theHeadOverALowWallIsShotAt() {
        Mc.boot();
        EngageTest.Burrow w = new EngageTest.Burrow();
        for (int z = -3; z <= 3; z++) {
            w.extra.put(new BlockPos(5, 64, z), Blocks.STONE.defaultBlockState());
        }
        AABB mob = new AABB(3.7, 64, -0.3, 4.3, 65.8, 0.3);
        ArrowAim.Shot s = BowAttack.shot(w, new Vec3(20.5, 65.62, 0.5), mob, Vec3.ZERO, 0, 3);
        assertNotNull(s);
        assertEquals(64 + 1.8 * 0.8, ArrowAim.at(new Vec3(20.5, 65.52, 0.5), s, 3, s.ticks()).y, 0.01);
    }
}
