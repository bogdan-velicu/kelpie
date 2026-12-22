package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tests that are about where the player goes, played in the movement simulator. */
class FootworkTest {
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

    // --- Swiftness

    private static Vec3 top(int x, int y, int z) {
        return new Vec3(x + 0.5, y + 1, z + 0.5);
    }

    /** Hops along {@code blocks}, each appearing as the one before is reached; the ticks taken, or -1 and where it failed. */
    private static int hop(List<BlockPos> blocks, double speed) {
        Blocky w = new Blocky();
        BlockPos first = blocks.getFirst();
        w.set(first.getX(), first.getY(), first.getZ(), true);
        Player p = new Player(w, speed, first.getX() + 0.5, first.getY() + 1, first.getZ() + 0.5, 0);
        int total = 0;
        for (int i = 1; i < blocks.size(); i++) {
            BlockPos b = blocks.get(i);
            w.set(b.getX(), b.getY(), b.getZ(), true);
            Vec3 target = top(b.getX(), b.getY(), b.getZ());
            int t = 0;
            while (!(p.sim.onGround && Hop.on(p.sim.position(), target))) {
                Hop.Plan plan = Hop.next(w, p.stats, p.body(), target);
                p.press(plan.move());
                // The camera turns at most 35 degrees a tick, as in the game.
                float want = Hop.heading(p.sim.position(), target);
                p.yaw += Math.clamp(net.minecraft.util.Mth.wrapDegrees(want - p.yaw), -35, 35);
                if (++t > 60 || p.sim.y < b.getY() - 3) {
                    System.out.println("hop " + i + " from " + blocks.get(i - 1) + " to " + b + " failed at " + p.sim.position());
                    return -1;
                }
            }
            total += t;
        }
        return total;
    }

    @Test
    void hopsOverGapsAndUpSteps() {
        assertTrue(hop(List.of(new BlockPos(0, 70, 0), new BlockPos(0, 70, 3), new BlockPos(2, 71, 5), new BlockPos(2, 70, 2),
                new BlockPos(-1, 70, 2), new BlockPos(-1, 71, 4), new BlockPos(-1, 71, 5)), 0.1) > 0);
    }

    @Test
    void hopsRandomCourses() {
        Random random = new Random(7);
        int landed = 0, courses = 60;
        for (int c = 0; c < courses; c++) {
            List<BlockPos> blocks = new ArrayList<>(List.of(new BlockPos(0, 70, 0)));
            while (blocks.size() < 12) {
                BlockPos at = blocks.getLast();
                int dx = random.nextInt(7) - 3, dz = random.nextInt(7) - 3, dy = random.nextInt(3) - 1;
                double way = Math.hypot(dx, dz);
                BlockPos b = at.offset(dx, dy, dz);
                if (way >= 1.5 && way <= (dy > 0 ? 3 : 3.7) && blocks.stream().noneMatch(o -> Math.abs(o.getX() - b.getX()) <= 1
                        && Math.abs(o.getZ() - b.getZ()) <= 1)) {
                    blocks.add(b);
                }
                if (random.nextInt(400) == 0) {
                    blocks.subList(1, blocks.size()).clear(); // walled in by its own course
                }
            }
            if (hop(blocks, c % 2 == 0 ? 0.1 : 0.2) > 0) {
                landed++;
            }
        }
        System.out.println("hop courses finished: " + landed + " of " + courses);
        assertTrue(landed >= courses * 0.95, landed + " of " + courses);
    }

    @Test
    void takesTheLimeBlocksInOrder() {
        HopQueue q = new HopQueue();
        BlockPos start = new BlockPos(0, 0, 0), a = new BlockPos(3, 0, 0), b = new BlockPos(6, 0, 0), c = new BlockPos(1, 0, 1);
        assertNull(q.next(List.of(start), start));
        assertEquals(a, q.next(List.of(start, a), start));
        assertEquals(a, q.next(List.of(start, a, c), start), "older before nearer");
        assertEquals(c, q.next(List.of(a, c), a), "stood on: done, also while still lime");
        assertEquals(b, q.next(List.of(a, b), a), "gone: no longer waited for");
        assertNull(q.next(List.of(a), null));
    }

    // --- Stamina

    /** A wall of the arena: its line moves one block every {@code every} ticks; {@code gap} is where the hole is. */
    private record Mover(boolean acrossX, int from, int direction, int every, int gap, Walls.Pass pass) {
        int at(int tick) {
            return from + direction * (tick / every);
        }

        void draw(Blocky w, int tick, boolean solid) {
            int at = at(tick);
            if (Math.abs(at) > 14) {
                return;
            }
            for (int j = -8; j <= 8; j++) {
                for (int h = 0; h < 5; h++) {
                    boolean hole = j == gap && (pass == Walls.Pass.WALK ? h < 2 : h == 1 || h == 2);
                    if (!hole) {
                        w.set(acrossX ? at : j, 64 + h, acrossX ? j : at, solid);
                    }
                }
            }
        }
    }

    /** Plays the walls; how many ticks the player's body was inside one. */
    private static int hitBy(List<Mover> movers, int ticks) {
        Blocky w = new Blocky().floor(15);
        // Something that never moves: a rail along one side.
        for (int j = -15; j <= 15; j++) {
            w.set(-12, 64, j, true);
        }
        Player p = new Player(w, 0.1, 0.5, 64, 0.5, 0);
        Walls walls = new Walls(0, 64, 0);
        int hits = 0;
        for (int t = 0; t < ticks; t++) {
            for (Mover m : movers) {
                if (t > 0) {
                    m.draw(w, t - 1, false);
                }
            }
            for (Mover m : movers) {
                m.draw(w, t, true);
            }
            walls.look(w, t);
            StaminaRun.Decision d = StaminaRun.decide(walls, p.sim.position(), MIDDLE, t, 0.22, 0);
            Steps.Move move = Steps.toward(w, p.stats, p.body(), d.spot(), 0.12);
            p.press(d.jump() && p.sim.onGround ? move.jumping() : move);
            Vec3 at = p.sim.position();
            for (double dx : new double[]{-0.29, 0.29}) {
                for (double dz : new double[]{-0.29, 0.29}) {
                    for (double dy : new double[]{0.05, 1, 1.75}) {
                        if (w.at((int) Math.floor(at.x + dx), (int) Math.floor(at.y + dy), (int) Math.floor(at.z + dz))) {
                            hits++;
                        }
                    }
                }
            }
        }
        return hits;
    }

    @Test
    void goesThroughTheHoleOfAWall() {
        assertEquals(0, hitBy(List.of(new Mover(true, -11, 1, 4, 5, Walls.Pass.WALK)), 100));
        assertEquals(0, hitBy(List.of(new Mover(false, 13, -1, 3, -6, Walls.Pass.WALK)), 100));
    }

    @Test
    void takesWallsInTheOrderTheyArrive() {
        assertEquals(0, hitBy(List.of(new Mover(true, 13, -1, 4, 4, Walls.Pass.WALK), new Mover(true, -11, 1, 8, -1, Walls.Pass.WALK),
                new Mover(false, 14, -1, 6, 2, Walls.Pass.WALK)), 160));
    }

    @Test
    void jumpsThroughAHoleABlockUp() {
        assertEquals(0, hitBy(List.of(new Mover(true, 13, -1, 2, 2, Walls.Pass.JUMP)), 80));
    }

    @Test
    void whatStandsStillIsNoWall() {
        Blocky w = new Blocky().floor(15);
        for (int j = -10; j <= 10; j++) {
            w.set(4, 64, j, true);
        }
        Walls walls = new Walls(0, 64, 0);
        for (int t = 0; t < 50; t++) {
            walls.look(w, t);
        }
        assertNull(walls.first(true, 0.5, 50));
        assertEquals(MIDDLE, StaminaRun.decide(walls, MIDDLE, MIDDLE, 50, 0.22, 0).spot());
    }

    @Test
    void prefersAHoleItCanWalkThrough() {
        Blocky w = new Blocky();
        Mover m = new Mover(true, 10, -1, 4, 3, Walls.Pass.WALK);
        m.draw(w, 0, true);
        w.set(10, 65, 1, false).set(10, 66, 1, false); // nearer, but needs a jump
        Walls walls = new Walls(0, 64, 0);
        walls.look(w, 0);
        Walls.Wall wall = walls.all().getFirst();
        assertEquals(List.of(new Walls.Hole(1.5, Walls.Pass.JUMP), new Walls.Hole(3.5, Walls.Pass.WALK)), walls.holes(wall));
        assertEquals(3.5, walls.choose(wall, 0.5, 40, 0.22).along());
    }

    // --- Tenacity

    @Test
    void knowsWhereAFireballHits() {
        Blocky w = new Blocky().floor(10);
        Refuge.Impact i = Refuge.impact(new Vec3(0.5, 74, 0.5), new Vec3(0.25, -0.5, 0), w, 64);
        assertEquals(5.5, i.at().x, 0.6);
        assertEquals(20, i.ticks(), 2);
        assertNull(Refuge.impact(new Vec3(0, 74, 0), Vec3.ZERO, w, 64));
        assertNull(Refuge.impact(new Vec3(0, 74, 0), new Vec3(0, 0.5, 0), w, 64));
    }

    @Test
    void leavesTheSpotAFireballComesTo() {
        Blocky w = new Blocky().floor(10);
        Vec3 to = Refuge.next(w, MIDDLE, MIDDLE, 64, List.of(new Refuge.Impact(MIDDLE, 20)));
        assertTrue(to.distanceTo(MIDDLE) > 2, "goes to " + to);
        assertEquals(MIDDLE, Refuge.next(w, MIDDLE, MIDDLE, 64, List.of()));
    }

    @Test
    void goesRoundAHole() {
        Blocky w = new Blocky().floor(8);
        for (int x = 2; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                w.set(x, 63, z, false);
            }
        }
        Player p = new Player(w, 0.1, 6.5, 64, 0.5, 0);
        for (int t = 0; t < 120; t++) {
            p.toward(Refuge.next(w, p.sim.position(), MIDDLE, 64, List.of()), 0.3);
            assertEquals(64, p.sim.y, 1.0E-6, "fell at tick " + t);
        }
        assertTrue(p.sim.x < 2, "still at " + p.sim.position());
    }

    @Test
    void livesThroughABarrage() {
        Random random = new Random(3);
        Blocky w = new Blocky().floor(12);
        Player p = new Player(w, 0.1, 0.5, 64, 0.5, 0);
        List<double[]> balls = new ArrayList<>(); // where it hits, and when
        int close = 0;
        for (int t = 0; t < 1200; t++) {
            if (t % 60 == 0) { // aimed at where the player is
                balls.add(new double[]{p.sim.x + random.nextDouble() - 0.5, p.sim.z + random.nextDouble() - 0.5, t + 40});
            }
            List<Refuge.Impact> impacts = new ArrayList<>();
            for (double[] b : balls) {
                impacts.add(new Refuge.Impact(new Vec3(b[0], 64, b[1]), b[2] - t));
            }
            p.toward(Refuge.next(w, p.sim.position(), MIDDLE, 64, impacts), 0.4);
            for (var it = balls.iterator(); it.hasNext(); ) {
                double[] b = it.next();
                if (b[2] > t) {
                    continue;
                }
                it.remove();
                close += Math.hypot(b[0] - p.sim.x, b[1] - p.sim.z) < 2.5 ? 1 : 0;
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        w.set((int) Math.floor(b[0]) + x, 63, (int) Math.floor(b[1]) + z, false);
                    }
                }
            }
            assertFalse(p.sim.y < 63.9, "fell at tick " + t);
        }
        assertTrue(close <= 1, close + " of 20 hit close by");
    }
}
