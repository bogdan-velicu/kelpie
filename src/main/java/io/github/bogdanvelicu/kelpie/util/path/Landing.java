package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Coming down where the path does. At SkyBlock speeds one tick of walking carries the player most of a block, and in the
 * air the keys hardly slow them: stepping off an edge the usual way flies past the block below it. While a drop is near,
 * {@link MoveSim} plays out the keys the steering wants; if they miss, it tries short taps in every direction, letting go
 * and countering in the air, and the best of those is pressed. Asked again every tick, so it corrects itself.
 */
final class Landing {
    /** How far from the edge a drop is looked at, blocks: enough to brake from the highest walking speeds. */
    static final double NEAR = 4.5;
    /** How far from the middle of the path a landing may be, blocks, unless the way on is open from there ({@link #goesOn}). */
    private static final double OFF_PATH = 0.75;
    private static final int MAX_TICKS = 40;
    /** How far down a slope (blocks along the path) a landing still counts as on the way. */
    private static final double SLOPE = 16;
    /** Ticks after touching down in which the player must not slide off again. */
    private static final int SETTLE = 4;
    private static final int[] TAPS = {1, 2, 4};
    private static final double FELL = 10_000;
    private static final double STAYED = 1_000;

    /** The keys to hold: an eighth turn (0 = forward, clockwise) from the camera, or -1 for none. */
    record Keys(int octant) {
        static final Keys NONE = new Keys(-1);

        MoveSim.Keys sim(boolean sprint) {
            return new MoveSim.Keys(octant == 7 || octant == 0 || octant == 1, octant >= 3 && octant <= 5,
                    octant >= 5 && octant <= 7, octant >= 1 && octant <= 3, false, false, sprint);
        }
    }

    private final BlockGetter world;
    private final MoveSim.Stats stats;
    private final WalkSteer.Body body;
    private final boolean sprinting;
    private final List<PathNode> path;
    private final int index;
    private final PathNode target;

    private Landing(BlockGetter world, MoveSim.Stats stats, WalkSteer.Body body, boolean sprinting, List<PathNode> path, int index) {
        this.world = new Cached(world);
        this.stats = stats;
        this.body = body;
        this.sprinting = sprinting;
        this.path = path;
        this.index = index;
        this.target = path.get(index);
    }

    /** The index of the drop to look after from here, or -1: the player is above its landing, and close by. */
    static int drop(WalkSteer.Body b, List<PathNode> path, int index) {
        if (b.inWater()) {
            return -1;
        }
        double way = 0;
        Vec3 from = b.pos();
        for (int i = index; i < path.size(); i++) {
            PathNode n = path.get(i);
            way += Math.hypot(n.x() + 0.5 - from.x, n.z() + 0.5 - from.z);
            boolean down = n.move() == PathNode.Move.DESCEND
                    || i == index && !b.onGround() && (n.move() == PathNode.Move.ASCEND || n.move() == PathNode.Move.GAP_JUMP);
            if (down) {
                return b.pos().y > n.y() + 0.05 && way <= NEAR + 1.5 ? i : -1;
            }
            if (way > NEAR || n.move() != PathNode.Move.WALK && n.move() != PathNode.Move.DIAGONAL) {
                return -1;
            }
            from = n.center();
        }
        return -1;
    }

    /** The keys that come down on {@code path[index]}, or null when {@code usual} does. */
    static Keys choose(BlockGetter world, MoveSim.Stats stats, WalkSteer.Body body, boolean sprinting, List<PathNode> path,
                       int index, Keys usual, boolean sprint) {
        Landing l = new Landing(world, stats, body, sprinting, path, index);
        // Held to the end, the usual keys come down on the path, or do not get to the edge yet.
        if (l.play(usual, MAX_TICKS, sprint, null) < STAYED) {
            return null;
        }
        Keys best = Keys.NONE;
        double bestCost = l.play(Keys.NONE, 0, false, null);
        for (int octant = 0; octant < 8; octant++) {
            for (int tap : TAPS) {
                double cost = l.play(new Keys(octant), tap, false, null);
                if (cost < bestCost - 1.0E-6) {
                    bestCost = cost;
                    best = new Keys(octant);
                }
            }
        }
        if (bestCost >= STAYED && body.onGround() && Math.hypot(body.velocity().x, body.velocity().z) < 0.01) {
            // So close to the edge that one tap is too much: a step away first, for more room.
            for (int away = 0; away < 8; away++) {
                for (int then = 0; then < 8; then++) {
                    double cost = l.play(new Keys(away), 1, false, new Keys(then));
                    if (cost < bestCost - 1.0E-6) {
                        bestCost = cost;
                        best = new Keys(away);
                    }
                }
            }
        }
        return best;
    }

    /** What to do about a jump about to be taken: the keys to jump with, or to slow down with first ({@code jump} false). */
    record Takeoff(Keys keys, boolean jump) { }

    /**
     * A jump up to {@code path[index]}, or null when it lands with the usual keys. Taken too fast with Jump Boost, the
     * player is in the air for more than a second and comes down far behind the block.
     */
    static Takeoff takeoff(BlockGetter world, MoveSim.Stats stats, WalkSteer.Body body, boolean sprinting, List<PathNode> path,
                           int index, Keys usual, boolean sprint) {
        Landing l = new Landing(world, stats, body, sprinting, path, index);
        l.jump = true;
        if (l.play(usual, 1, sprint, null) < STAYED) {
            return null;
        }
        Keys best = null;
        double bestCost = STAYED;
        for (int octant = -1; octant < 8; octant++) {
            double cost = l.play(new Keys(octant), 1, false, null);
            if (cost < bestCost) {
                bestCost = cost;
                best = new Keys(octant);
            }
        }
        return best != null ? new Takeoff(best, true) : new Takeoff(Keys.NONE, false);
    }

    private boolean jump;

    /**
     * On top, with no drop to take: the keys that keep the player there and still get on toward {@code aim}, or null when
     * {@code usual} does. One more tick of running can be too much on a narrow way.
     */
    static Keys stayOn(BlockGetter world, MoveSim.Stats stats, WalkSteer.Body body, boolean sprinting, List<PathNode> path,
                       int index, Keys usual, boolean sprint, Vec3 aim) {
        Landing l = new Landing(world, stats, body, sprinting, path, index);
        if (l.slide(usual, sprint, aim) < FELL) {
            return null;
        }
        Keys best = Keys.NONE;
        double bestCost = l.slide(Keys.NONE, false, aim);
        for (int octant = 0; octant < 8; octant++) {
            double cost = l.slide(new Keys(octant), false, aim);
            if (cost < bestCost) {
                bestCost = cost;
                best = new Keys(octant);
            }
        }
        // Falling whatever is pressed: then the usual way.
        return bestCost < FELL ? best : null;
    }

    /** One tick of {@code keys}, then sliding to a stop: how far from {@code aim} that is, {@link #FELL} when over an edge. */
    private double slide(Keys keys, boolean sprint, Vec3 aim) {
        MoveSim sim = start();
        double floor = Math.min(body.pos().y, target.y()) - 1.1;
        for (int t = 0; t < 30; t++) {
            sim.tick((t == 0 ? keys : Keys.NONE).sim(sprint && t == 0), body.yaw());
            if (sim.y < floor) {
                return FELL;
            }
            if (sim.onGround && Math.abs(sim.vx) + Math.abs(sim.vz) < 0.01) {
                break;
            }
        }
        return Math.hypot(aim.x - sim.x, aim.z - sim.z);
    }

    private MoveSim start() {
        MoveSim sim = new MoveSim(world, stats, body.pos().x, body.pos().y, body.pos().z);
        sim.velocity(body.velocity().x, body.velocity().y, body.velocity().z);
        sim.onGround = body.onGround();
        sim.sprinting = sprinting;
        return sim;
    }

    /**
     * Holds {@code keys} for {@code ticks} ticks, then lets go, countering in the air. The lower the better: the ticks it
     * takes and how far off the middle it ends; {@link #STAYED} and up when it never leaves the edge, {@link #FELL} and up
     * when it misses. {@code then}, unless null, is tapped once the player has come to rest again.
     */
    private double play(Keys keys, int ticks, boolean sprint, Keys then) {
        MoveSim sim = start();
        boolean usual = ticks >= MAX_TICKS;
        int slopeEnd = usual && !jump ? slopeEnd() : index;
        double lowest = path.get(slopeEnd).y() - 0.6;
        double top = target.y() + 0.6;
        for (int t = 0; t < MAX_TICKS; t++) {
            boolean rests = t > ticks && sim.onGround && sim.vx == 0 && sim.vz == 0;
            Keys now = t < ticks ? keys : sim.onGround ? Keys.NONE : counter(sim);
            if (rests && then != null) {
                now = then;
                then = null;
                rests = false;
            }
            MoveSim.Keys k = now.sim(sprint);
            sim.tick(jump && t == 0 ? new MoveSim.Keys(k.forward(), k.back(), k.left(), k.right(), true, false, k.sprint()) : k,
                    body.yaw());
            if (jump && sim.vy > 0) {
                continue;
            }
            if (jump && sim.onGround && sim.y >= top) {
                double off = off(sim, usual); // on the block beside, higher up: the walk plans again from there
                return (off > 1.2 ? FELL : 200) + off;
            }
            if (sim.y < lowest) {
                return FELL + off(sim, usual);
            }
            if (sim.onGround && sim.y < top) {
                double off = slopeEnd > index ? offSlope(sim, slopeEnd) : off(sim, usual);
                if (off > OFF_PATH && !(usual && goesOn(sim, off))) {
                    return FELL + off;
                }
                for (int s = 0; s < SETTLE; s++) {
                    sim.tick(Keys.NONE.sim(false), body.yaw());
                }
                return sim.y < lowest ? FELL + off : t + 10 * off;
            }
            if (rests && !usual) {
                break;
            }
        }
        if (usual) {
            return 0; // still on its way along the top
        }
        // Short of the edge: the nearer the better.
        return STAYED + 10 * Math.hypot(target.x() + 0.5 - sim.x, target.z() + 0.5 - sim.z);
    }

    /** How far beside the path a player running on may come down, blocks, when the way on is open from there. Further off, the walk misses that it got past the drop. */
    private static final double BESIDE = 1;

    /** Down on the landing's level, beside the path, with a straight walk to it or to what follows: as good as on it. */
    private boolean goesOn(MoveSim sim, double off) {
        if (off > BESIDE || Math.abs(sim.y - target.y()) > 0.6) {
            return false;
        }
        Vec3 at = sim.position();
        for (int i = Math.min(path.size() - 1, index + 3); i >= index; i--) {
            if (path.get(i).y() == target.y() && WalkSteer.clearLine(world, at, path.get(i).center(), target.y())) {
                return true;
            }
        }
        return false;
    }

    /** The last node of the slope the path goes on down from the landing, no further than a run carries; the landing if none. */
    private int slopeEnd() {
        int end = index;
        double way = 0;
        for (int i = index + 1; i < path.size() && WalkSteer.walkLike(path, i) && path.get(i).y() <= path.get(i - 1).y(); i++) {
            way += Math.hypot(path.get(i).x() - path.get(i - 1).x(), path.get(i).z() - path.get(i - 1).z());
            if (way > SLOPE) {
                break;
            }
            end = i;
        }
        return path.get(end).y() < target.y() ? end : index;
    }

    /** How far from the slope between the landing and node {@code end}: coming down further along it is as good. */
    private double offSlope(MoveSim sim, int end) {
        double off = Math.hypot(target.x() + 0.5 - sim.x, target.z() + 0.5 - sim.z);
        for (int i = index + 1; i <= end; i++) {
            Vec3 a = path.get(i - 1).center();
            Vec3 b = path.get(i).center();
            if (sim.y < b.y - 0.6 || sim.y > a.y + 0.6) {
                continue; // that stretch is on another level
            }
            off = Math.min(off, beside(sim, a, b));
        }
        return off;
    }

    /** Blocks between the player and the line from {@code a} to {@code b}. */
    private static double beside(MoveSim sim, Vec3 a, Vec3 b) {
        double dx = b.x - a.x;
        double dz = b.z - a.z;
        double u = Math.clamp(((sim.x - a.x) * dx + (sim.z - a.z) * dz) / Math.max(1.0E-6, dx * dx + dz * dz), 0, 1);
        return Math.hypot(a.x + dx * u - sim.x, a.z + dz * u - sim.z);
    }

    /** How far from the landing, or for a player walking on also from the level stretch of path behind it. */
    private double off(MoveSim sim, boolean walkingOn) {
        double off = Math.hypot(target.x() + 0.5 - sim.x, target.z() + 0.5 - sim.z);
        for (int i = index + 1; walkingOn && i < path.size() && path.get(i).y() == target.y() && WalkSteer.walkLike(path, i); i++) {
            off = Math.min(off, beside(sim, path.get(i - 1).center(), path.get(i).center()));
        }
        return off;
    }

    /** In the air: the keys that bring the end of the fall closest to the middle of the landing. */
    private Keys counter(MoveSim sim) {
        int left = 0;
        double y = sim.y;
        for (double vy = sim.vy; y > target.y() && left < MAX_TICKS; left++) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
        }
        double carry = (1 - Math.pow(0.91, left)) / 0.09;
        double ex = target.x() + 0.5 - (sim.x + sim.vx * carry);
        double ez = target.z() + 0.5 - (sim.z + sim.vz * carry);
        // One tick of a key moves the landing by about this much: less is not worth pressing.
        if (Math.hypot(ex, ez) < 0.02 * carry) {
            return Keys.NONE;
        }
        double heading = Math.toDegrees(Math.atan2(-ex, ez));
        return new Keys(Math.floorMod(Math.round((float) (heading - body.yaw()) / 45f), 8));
    }

    /** The world for one question: the plays read the same few blocks over and over. */
    private static final class Cached implements BlockGetter {
        private final BlockGetter world;
        private final Long2ObjectOpenHashMap<BlockState> states = new Long2ObjectOpenHashMap<>();

        Cached(BlockGetter world) {
            this.world = world;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            long key = pos.asLong();
            BlockState s = states.get(key);
            if (s == null) {
                s = world.getBlockState(pos);
                states.put(key, s);
            }
            return s;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return world.getBlockEntity(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return world.getHeight();
        }

        @Override
        public int getMinY() {
            return world.getMinY();
        }
    }
}
