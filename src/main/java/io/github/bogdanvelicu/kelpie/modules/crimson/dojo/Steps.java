package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/**
 * Which keys bring the player to a spot nearby without turning the camera: every direction is pressed for one tick in
 * {@link MoveSim}, and the one that comes to rest nearest the spot is taken. Asked again each tick, that walks there,
 * brakes in time at any speed, comes back after a knock, and never steps over an edge it could stay behind.
 */
public final class Steps {
    /** The keys of one tick: an eighth turn (0 = forward, clockwise) from the camera or -1 for none, and the rest. */
    public record Move(int octant, boolean sprint, boolean jump, boolean sneak) {
        public static final Move NONE = new Move(-1, false, false, false);

        static Move walk(int octant) {
            return new Move(octant, false, false, false);
        }

        public boolean forward() {
            return octant == 7 || octant == 0 || octant == 1;
        }

        public boolean back() {
            return octant >= 3 && octant <= 5;
        }

        public boolean left() {
            return octant >= 5 && octant <= 7;
        }

        public boolean right() {
            return octant >= 1 && octant <= 3;
        }

        public Move jumping() {
            return new Move(octant, sprint, true, sneak);
        }

        Move sneaking() {
            return new Move(octant, false, jump, true);
        }

        public MoveSim.Keys keys() {
            return new MoveSim.Keys(forward(), back(), left(), right(), jump, sneak, sprint);
        }
    }

    /** The player at the start of a tick. */
    public record Body(Vec3 pos, Vec3 velocity, float yaw, boolean onGround, boolean sprinting) {
    }

    /** This close (blocks) sneaking is tried too: at high speeds one tick of walking already goes too far. */
    private static final double FINE = 1;
    private static final double FELL = 1_000;
    private static final int MAX_TICKS = 40;

    private Steps() {
    }

    /** The keys toward {@code target}; none once the player comes to rest within {@code tolerance} blocks of it anyway. */
    public static Move toward(BlockGetter world, MoveSim.Stats stats, Body body, Vec3 target, double tolerance) {
        double rest = restOff(world, stats, body, target, Move.NONE);
        if (rest <= tolerance) {
            return Move.NONE;
        }
        Move best = Move.NONE;
        double bestOff = rest;
        for (int octant = 0; octant < 8; octant++) {
            Move walk = Move.walk(octant);
            Move other = rest < FINE ? walk.sneaking() : walk.forward() ? new Move(octant, true, false, false) : walk;
            for (Move m : new Move[]{walk, other}) {
                double off = restOff(world, stats, body, target, m);
                if (off < bestOff - 1.0E-4) {
                    bestOff = off;
                    best = m;
                }
            }
        }
        return best;
    }

    /**
     * The keys to leave the ground with so that the flight comes down nearest {@code target}: a jump while sprinting pushes
     * where the camera looks, whatever the keys say, and in the air little can be done about it.
     */
    public static Move leap(BlockGetter world, MoveSim.Stats stats, Body body, Vec3 target) {
        Move best = Move.NONE.jumping();
        double bestOff = landsOff(world, stats, body, target, best);
        for (int octant = 0; octant < 8; octant++) {
            Move walk = Move.walk(octant).jumping();
            for (Move m : walk.forward() ? new Move[]{walk, new Move(octant, true, true, false)} : new Move[]{walk}) {
                double off = landsOff(world, stats, body, target, m);
                if (off < bestOff - 1.0E-4) {
                    bestOff = off;
                    best = m;
                }
            }
        }
        return best;
    }

    /** One tick of {@code move}, then let go until it is down again: how far from {@code target} that is. */
    private static double landsOff(BlockGetter world, MoveSim.Stats stats, Body body, Vec3 target, Move move) {
        MoveSim sim = start(world, stats, body);
        for (int t = 0; t < 2 * MAX_TICKS && (t < 2 || !sim.onGround); t++) {
            sim.tick((t == 0 ? move : Move.NONE).keys(), body.yaw);
        }
        return off(sim, target);
    }

    static MoveSim start(BlockGetter world, MoveSim.Stats stats, Body b) {
        MoveSim sim = new MoveSim(world, stats, b.pos.x, b.pos.y, b.pos.z);
        sim.velocity(b.velocity.x, b.velocity.y, b.velocity.z);
        sim.onGround = b.onGround;
        sim.sprinting = b.sprinting;
        return sim;
    }

    /** One tick of {@code move}, then letting go: how far from {@code target} the player stops, from {@link #FELL} up over an edge. */
    private static double restOff(BlockGetter world, MoveSim.Stats stats, Body body, Vec3 target, Move move) {
        MoveSim sim = start(world, stats, body);
        double floor = Math.min(body.pos.y, target.y) - 1.1;
        for (int t = 0; t < MAX_TICKS; t++) {
            sim.tick((t == 0 ? move : Move.NONE).keys(), body.yaw);
            if (sim.y < floor) {
                return FELL + off(sim, target);
            }
            if (sim.onGround && Math.abs(sim.vx) + Math.abs(sim.vz) < 0.01) {
                break;
            }
        }
        return off(sim, target);
    }

    private static double off(MoveSim sim, Vec3 target) {
        return Math.hypot(target.x - sim.x, target.z - sim.z);
    }
}
