package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/**
 * Getting from one block to another, over gaps and up steps: run-ups, take-offs and what is pressed in the air are
 * played out in {@link MoveSim} first, and one that lands on the block is taken. Asked again every tick.
 */
final class Hop {
    /** What to press, and whether it is known to end on the block ({@code false}: making room for a run-up). */
    record Plan(Steps.Move move, boolean sure) {
    }

    /** Ticks of running before the jump that are tried. */
    private static final int MAX_RUN = 9;
    /** Ticks the keys are held after the take-off that are tried; then the player glides. */
    private static final int[] HOLDS = {0, 2, 4, 6, 8, 11, 40};
    private static final int[] TAPS = {1, 3, 40};
    private static final int MAX_AIR = 40;
    /** Ticks after touching down in which the player must not slide off again. */
    private static final int SETTLE = 5;
    /** The middle of the player at most this far from the middle of the block, on each axis: still standing on it. */
    private static final double ON_BLOCK = 0.72;
    private static final double MISS = 1_000;
    /** Where a run-up starts: this far back from the middle of the block stood on. */
    private static final double RUN_UP = 0.6;

    private final BlockGetter world;
    private final MoveSim.Stats stats;
    private final Steps.Body body;
    private final Vec3 target;

    private Hop(BlockGetter world, MoveSim.Stats stats, Steps.Body body, Vec3 target) {
        this.world = world;
        this.stats = stats;
        this.body = body;
        this.target = target;
    }

    /** The keys toward the block whose top middle is {@code target}. */
    static Plan next(BlockGetter world, MoveSim.Stats stats, Steps.Body body, Vec3 target) {
        Hop h = new Hop(world, stats, body, target);
        return body.onGround() ? h.fromGround() : h.inAir();
    }

    /** Whether a player whose feet are at {@code pos} stands on the block whose top middle is {@code target}. */
    static boolean on(Vec3 pos, Vec3 target) {
        return Math.abs(pos.y - target.y) < 0.3 && Math.abs(pos.x - target.x) < ON_BLOCK && Math.abs(pos.z - target.z) < ON_BLOCK;
    }

    private Plan fromGround() {
        if (on(body.pos(), target) || walkable()) {
            return new Plan(Steps.toward(world, stats, body, target, 0.2), true);
        }
        float yaw = heading(body.pos(), target);
        int bestRun = -1;
        double best = MISS;
        for (int run = 0; run <= MAX_RUN; run++) {
            for (int hold : HOLDS) {
                double cost = jump(run, hold, yaw);
                if (cost < best) {
                    best = cost;
                    bestRun = run;
                }
            }
        }
        // The keys only go where the camera looks: wait for it before leaving the ground.
        boolean facing = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - body.yaw())) < 6;
        if (bestRun >= 0 && facing) {
            Steps.Move run = new Steps.Move(0, true, false, false);
            return new Plan(bestRun == 0 ? run.jumping() : run, true);
        }
        BlockPos under = BlockPos.containing(body.pos().x, body.pos().y - 0.5, body.pos().z);
        Vec3 middle = new Vec3(under.getX() + 0.5, body.pos().y, under.getZ() + 0.5);
        if (bestRun >= 0) {
            return new Plan(Steps.toward(world, stats, body, body.pos(), 0.1), true);
        }
        Vec3 away = new Vec3(middle.x - target.x, 0, middle.z - target.z).normalize();
        return new Plan(Steps.toward(world, stats, body, middle.add(away.scale(RUN_UP)), 0.1), false);
    }

    /** The jump that is taken when nothing is known to land: better than standing on a block about to vanish. */
    static Steps.Move leap() {
        return new Steps.Move(0, true, true, false);
    }

    /** Whether level ground leads straight to the target. */
    private boolean walkable() {
        if (Math.abs(body.pos().y - target.y) > 0.6) {
            return false;
        }
        double way = Math.hypot(target.x - body.pos().x, target.z - body.pos().z);
        for (double d = 0; d < way; d += 0.25) {
            Vec3 at = body.pos().lerp(new Vec3(target.x, body.pos().y, target.z), d / way);
            if (!solid(at.x, at.y - 0.5, at.z) || solid(at.x, at.y + 0.7, at.z) || solid(at.x, at.y + 1.5, at.z)) {
                return false;
            }
        }
        return true;
    }

    private boolean solid(double x, double y, double z) {
        BlockPos p = BlockPos.containing(x, y, z);
        return !world.getBlockState(p).getCollisionShape(world, p).isEmpty();
    }

    /** Running {@code run} ticks, jumping, holding on for {@code hold} ticks: what it costs, {@link #MISS} when it misses. */
    private double jump(int run, int hold, float yaw) {
        MoveSim sim = Steps.start(world, stats, body);
        Steps.Move keys = new Steps.Move(0, true, false, false);
        for (int t = 0; t < run; t++) {
            sim.tick(keys.keys(), yaw);
            if (!sim.onGround) {
                return MISS;
            }
        }
        sim.tick(keys.jumping().keys(), yaw);
        return run + land(sim, keys, hold, yaw);
    }

    private Plan inAir() {
        Steps.Move best = Steps.Move.NONE;
        double bestCost = land(Steps.start(world, stats, body), Steps.Move.NONE, 0, body.yaw());
        for (int octant = 0; octant < 8; octant++) {
            Steps.Move m = new Steps.Move(octant, body.sprinting(), false, false);
            for (int tap : TAPS) {
                double cost = land(Steps.start(world, stats, body), m, tap, body.yaw());
                if (cost < bestCost - 1.0E-4) {
                    bestCost = cost;
                    best = m;
                }
            }
        }
        return new Plan(best, bestCost < MISS);
    }

    /** From the air: {@code keys} for {@code hold} ticks, then none. The ticks it takes and how far off the middle it ends. */
    private double land(MoveSim sim, Steps.Move keys, int hold, float yaw) {
        for (int t = 0; t < MAX_AIR; t++) {
            sim.tick((t < hold ? keys : Steps.Move.NONE).keys(), yaw);
            boolean below = sim.vy < 0 && sim.y < target.y - 0.7;
            if (sim.onGround || below) {
                double off = Math.hypot(sim.x - target.x, sim.z - target.z);
                if (!on(sim.position(), target)) {
                    return MISS + off;
                }
                for (int s = 0; s < SETTLE; s++) {
                    sim.tick(Steps.Move.NONE.keys(), yaw);
                }
                return on(sim.position(), target) ? t + 10 * off : MISS + off;
            }
        }
        return 2 * MISS;
    }

    static float heading(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }
}
