package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The keys that take a player to a spot, played in the movement simulator. */
class StepsTest {
    private static final Vec3 MIDDLE = new Vec3(0.5, 64, 0.5);

    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    /** A player in a made-up world. */
    private static final class Player {
        final Blocky world;
        final MoveSim.Stats stats;
        final MoveSim sim;
        float yaw;

        Player(Blocky world, double speed, double x, double y, double z, float yaw) {
            this.world = world;
            this.stats = new MoveSim.Stats(speed, 0);
            this.sim = new MoveSim(world, stats, x, y, z);
            this.yaw = yaw;
        }

        Steps.Body body() {
            return new Steps.Body(sim.position(), new Vec3(sim.vx, sim.vy, sim.vz), yaw, sim.onGround, sim.sprinting);
        }

        void press(Steps.Move m) {
            sim.tick(m.keys(), yaw);
        }

        void toward(Vec3 spot, double tolerance) {
            press(Steps.toward(world, stats, body(), spot, tolerance));
        }
    }

    // --- standing where it should

    /**
     * As recorded: 6.5 blocks from a boss it looks at, with Jump Boost VI, a leap a twelfth of a turn round it. With the keys
     * for walking that is half forward at a sprint, whose push goes where the camera looks: at the boss, not round it.
     */
    @Test
    void aLeapComesDownWhereItShould() {
        MoveSim.Stats stats = new MoveSim.Stats(0.352, 6);
        Blocky world = new Blocky().floor(20);
        for (int yaw = 0; yaw < 360; yaw += 15) {
            Vec3 me = behind(yaw, 6.5);
            for (int way : new int[]{-30, 30}) {
                Vec3 to = behind(yaw + way, 6.5);
                Steps.Body body = new Steps.Body(me, Vec3.ZERO, yaw, true, false);
                Vec3 walking = lands(world, stats, body, Steps.toward(world, stats, body, to, 0.4).jumping());
                Vec3 leap = lands(world, stats, body, Steps.leap(world, stats, body, to));
                System.out.printf("[leap] yaw %d, %d degrees round: %.1f blocks off, %.1f from the boss; with the keys for walking %.1f and %.1f%n", yaw, way,
                        leap.distanceTo(to), leap.distanceTo(MIDDLE), walking.distanceTo(to), walking.distanceTo(MIDDLE));
                assertTrue(leap.distanceTo(to) < 1.6, "yaw " + yaw + ": " + leap.distanceTo(to) + " off");
                assertTrue(leap.distanceTo(MIDDLE) > 5.5, "yaw " + yaw + ": " + leap.distanceTo(MIDDLE) + " from the boss");
            }
        }
    }

    private static Vec3 behind(double yaw, double distance) {
        double a = Math.toRadians(yaw);
        return MIDDLE.add(Math.sin(a) * distance, 0, -Math.cos(a) * distance);
    }

    /** Where a jump with these keys comes down when they are let go at once. */
    private static Vec3 lands(Blocky world, MoveSim.Stats stats, Steps.Body body, Steps.Move move) {
        MoveSim sim = Steps.start(world, stats, body);
        sim.tick(move.keys(), body.yaw());
        do {
            sim.tick(Steps.Move.NONE.keys(), body.yaw());
        } while (!sim.onGround);
        return sim.position();
    }

    @Test
    void walksBackToTheMiddleWhereverItLooks() {
        for (double speed : new double[]{0.1, 0.25, 0.45}) {
            for (int yaw = 0; yaw < 360; yaw += 30) {
                Player p = new Player(new Blocky().floor(10), speed, 6.5, 64, -4.5, yaw);
                for (int t = 0; t < 80; t++) {
                    p.toward(MIDDLE, 0.3);
                }
                double off = p.sim.position().distanceTo(MIDDLE);
                assertTrue(off < 0.35, "speed " + speed + " yaw " + yaw + ": " + off + " off");
            }
        }
    }

    @Test
    void aKnockTowardTheEdgeDoesNotEndBelowIt() {
        Player p = new Player(new Blocky().floor(4), 0.1, 2.5, 64, 0.5, 45);
        p.sim.velocity(0.5, 0.36, 0);
        p.sim.onGround = false;
        for (int t = 0; t < 60; t++) {
            p.toward(MIDDLE, 0.5);
        }
        assertEquals(64, p.sim.y, 1.0E-6);
        assertTrue(p.sim.position().distanceTo(MIDDLE) < 0.6);
    }

    @Test
    void doesNotStepIntoAHoleOnTheWay() {
        Blocky w = new Blocky().floor(6);
        for (int z = -6; z <= 6; z++) {
            w.set(2, 63, z, false);
            w.set(3, 63, z, false);
        }
        Player p = new Player(w, 0.2, 5.5, 64, 0.5, 90);
        for (int t = 0; t < 60; t++) {
            p.toward(MIDDLE, 0.3);
        }
        assertEquals(64, p.sim.y, 1.0E-6);
    }
}
