package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * How to walk a path, tick by tick: which node is reached, where to head, which movement keys to hold, when to
 * sprint and jump. Pure: it reads the player's state ({@link Body}) and the blocks, and answers with a {@link Step};
 * {@link PathExecutor} applies it to the real player, tests apply it to {@link MoveSim}. Keeps the little state that
 * makes the walk smooth (the eased aim point, the key combo held).
 */
public final class WalkSteer {
    /** How far ahead along flat path the heading aims, blocks. */
    static final double LOOK_AHEAD = 20.0;
    /** Ticks settled near (within 0.35 of) a tall climb's launch centre before jumping from where the player is. */
    static final int LAUNCH_SETTLE_TICKS = 10;
    private int launchTicks;
    private Vec3 lastLaunchPos;

    /** The player as the steering sees it. */
    public record Body(Vec3 pos, Vec3 velocity, float yaw, boolean onGround, boolean inWater,
                       boolean horizontalCollision) { }

    /** What to do with the jump key this tick. */
    public enum Jump { PRESS, LET_GO_ON_GROUND, KEEP }

    /**
     * One tick's walking: the direction to head ({@code headingYaw}), the camera yaw to turn to ({@code cameraYaw}:
     * along the path segment when lining up a jump), whether that aim must be exact, and the keys.
     */
    public record Step(float headingYaw, float cameraYaw, boolean precise, double distance, boolean forward,
                       boolean back, boolean left, boolean right, boolean sprint, Jump jump, boolean sneak) { }

    /**
     * True when node {@code k} is entered by walking: flat, diagonal, a half-block step up, or a drop of a block at
     * most. Jumps, deeper drops, swimming and flights are lined up instead.
     */
    static boolean walkLike(List<PathNode> path, int k) {
        PathNode n = path.get(k);
        return switch (n.move()) {
            case WALK, DIAGONAL, STEP -> true;
            case DESCEND -> gentle(path, k);
            default -> false;
        };
    }

    /** True when node {@code k} is one level down: part of a slope, run down as it is run up, not a drop to line up. */
    static boolean gentle(List<PathNode> path, int k) {
        return k > 0 && path.get(k).move() == PathNode.Move.DESCEND && path.get(k - 1).y() - path.get(k).y() <= 1;
    }

    /** True when nodes {@code i}..{@code i+2} are all {@link #walkLike}: no jump or drop to line up soon. */
    static boolean walkingOn(List<PathNode> path, int i) {
        for (int k = i; k <= Math.min(path.size() - 1, i + 2); k++) {
            if (!walkLike(path, k)) {
                return false;
            }
        }
        return true;
    }

    /** The camera turns only toward an aim at least this far away (blocks, on the ground)... */
    static final double CAMERA_MIN_AIM = 1.5;
    /** ...or this far while airborne (a jump arc passes over the point it was aimed at). */
    static final double CAMERA_MIN_AIM_AIR = 1.5;

    private Vec3 smoothAim;
    private int octant;
    /** The camera is this near (degrees) to the way ahead, and turning there: W will do, for so many ticks. */
    private static final float TURN_IN = 45;
    private static final int TURN_TICKS = 4;
    private int turnTicks;
    /** How the last {@link #steer} picked its aim (diagnostics: tests attribute camera turning to it). */
    String lastBranch = "";
    /** The point the last {@link #steer} aimed at (diagnostics). */
    Vec3 lastAim;

    /**
     * The eased aim, or the aim itself once the eased one is close by or behind the player while the aim is not: easing takes
     * several ticks, in which a fast player runs past it and would turn back for it.
     */
    private static Vec3 ahead(Vec3 pos, Vec3 eased, Vec3 aim) {
        double ex = eased.x - pos.x;
        double ez = eased.z - pos.z;
        double ax = aim.x - pos.x;
        double az = aim.z - pos.z;
        double far = Math.hypot(ax, az);
        return far >= CAMERA_MIN_AIM && ex * ax + ez * az < CAMERA_MIN_AIM * far ? aim : eased;
    }

    /** Whether the path goes down within the next nodes: an edge is walked up to gently. */
    private static boolean dropsSoon(List<PathNode> path, int index) {
        for (int k = index; k < Math.min(path.size(), index + 4); k++) {
            if (path.get(k).y() < path.get(k - 1).y()) {
                return true;
            }
        }
        return false;
    }

    private static boolean onLevel(Vec3 pos, PathNode n) {
        return Math.abs(pos.y - n.y()) < 0.05;
    }

    /** Whether the player can walk straight to {@code n}, also from a slab or a step below its level. */
    private static boolean straightOn(BlockGetter level, Vec3 pos, PathNode n, float stepHeight) {
        return onLevel(pos, n) ? clearLine(level, pos, n.center(), n.y())
                : clearSlope(level, pos, (int) Math.floor(pos.y + 0.01), n.center(), n.y(), stepHeight);
    }

    /** Forget the eased aim (a new path, or after a flight). */
    public void reset() {
        smoothAim = null;
    }

    /**
     * The index to walk on from: past the farthest node up to the look-ahead that is already reached (the steering
     * cuts straight lines that skip whole runs of nodes), never past a flight's landing (only flying reaches it).
     */
    public static int advance(Body b, List<PathNode> path, int index) {
        int lookEnd = Math.min(path.size() - 1, index + (int) LOOK_AHEAD + 4);
        for (int j = index; j <= lookEnd; j++) {
            if (path.get(j).teleport()) {
                lookEnd = j - 1;
                break;
            }
        }
        for (int look = lookEnd; look >= index; look--) {
            if (reached(b, path.get(look), look == path.size() - 1) || passed(b, path, look)) {
                return look + 1;
            }
        }
        // Over the edge before the last node on top was reached: what counts now is where the drop ends.
        for (int j = index; !b.onGround() && !b.inWater() && b.velocity().y < 0 && j <= lookEnd; j++) {
            if (path.get(j).move() == PathNode.Move.DESCEND) {
                double dx = path.get(j).x() + 0.5 - b.pos().x;
                double dz = path.get(j).z() + 0.5 - b.pos().z;
                return j > index && b.pos().y > path.get(j).y() && b.pos().y < path.get(j - 1).y() - 0.05
                        && dx * dx + dz * dz < 3 * 3 ? j : index;
            }
            if (!walkLike(path, j)) {
                break;
            }
        }
        return index;
    }

    /**
     * True when the player is already on the way from straight-walk node {@code j} to the next one: within half a
     * block of that segment, a little along it, on its level. Cutting a corner passes a node without coming near its centre; without this the
     * aim would keep pulling back to it.
     */
    static boolean passed(Body b, List<PathNode> path, int j) {
        if (j >= path.size() - 1) {
            return false;
        }
        PathNode n = path.get(j);
        PathNode next = path.get(j + 1);
        // Diagonals cut between two cells that need not have a floor: being beside one is not being on the way.
        // A step up or a drop counts once stood on its level, a little past it.
        boolean flat = n.move() == PathNode.Move.WALK || n.move() == PathNode.Move.START
                || b.onGround() && (n.move() == PathNode.Move.DESCEND || n.move() == PathNode.Move.STEP);
        if (!flat || next.y() != n.y() || next.teleport() || Math.abs(b.pos().y - n.y()) > 0.6) {
            return false;
        }
        double ax = n.x() + 0.5;
        double az = n.z() + 0.5;
        double abx = next.x() + 0.5 - ax;
        double abz = next.z() + 0.5 - az;
        double len2 = abx * abx + abz * abz;
        if (len2 < 1e-6) {
            return false;
        }
        double t = ((b.pos().x - ax) * abx + (b.pos().z - az) * abz) / len2;
        double cx = ax + abx * t - b.pos().x;
        double cz = az + abz * t - b.pos().z;
        // within half a block of the line: still over the path's own cells
        return t > 0 && t < 1 && t * Math.sqrt(len2) > 0.3 && cx * cx + cz * cz < 0.5 * 0.5;
    }

    /**
     * Progress along a path, to tell walking on from shuffling in place: the node index, and the best distance to the
     * node being walked to. {@link #stalled} once neither has improved for a while.
     */
    public static final class Progress {
        private int index = -1;
        private double best;
        private int since;

        /** Feeds one tick; true when the walk has gone {@code ticks} ticks without getting on. */
        public boolean stalled(int index, double distance, int ticks) {
            if (index > this.index || distance < best - 0.5) {
                this.index = Math.max(index, this.index);
                best = distance;
                since = 0;
                return false;
            }
            return ++since > ticks;
        }

        public void reset() {
            index = -1;
            since = 0;
        }
    }

    /**
     * True when the player is at node {@code n}: flat nodes are passed on a cut line, not through their centre, and
     * a jump counts once landed on its level; only the final node (and a jump still in the air) needs the exact spot.
     */
    public static boolean reached(Body b, PathNode n, boolean last) {
        double dx = n.x() + 0.5 - b.pos().x;
        double dz = n.z() + 0.5 - b.pos().z;
        double dy = b.pos().y - n.y();
        boolean flat = n.move() == PathNode.Move.WALK || n.move() == PathNode.Move.DIAGONAL;
        boolean landed = b.onGround() && Math.abs(dy) < 0.6;
        double r = !last && (flat || landed) ? 0.85 : 0.45;
        // In the air well above a node is not being at it: a Jump Boost jump up a one-block step rises five blocks
        // past the step's level, and taking the step as reached there steers on toward the next node mid-air and
        // lands wherever that carries the player (on a bedrock ledge 5 blocks above the path).
        double above = !b.onGround() && !b.inWater() && b.velocity().y > 0 ? 0.6 : 1.25;
        // Standing on something higher over a climb's cell is having made the climb: a Jump Boost arc that lands a
        // little off-centre stands on the taller block beside it (at 134 over a ledge planned at
        // 132, on the corner of the neighbour), and not counting it walked back to the launch spot, off the ledge,
        // and up again, over and over.
        if (n.move() == PathNode.Move.ASCEND && b.onGround() && dy >= -0.05 && dy < CLIMB_LANDED_ABOVE) {
            above = CLIMB_LANDED_ABOVE;
        } else if (last && b.onGround()) {
            // On the rim of the block beside it, one up, the end is still a step down: taken as reached, the walk was
            // over but not at its goal, and the same path was planned again until it gave up.
            above = 0.6;
        }
        return dx * dx + dz * dz < r * r && dy > -0.75 && dy < above;
    }

    /** Degrees off a straight key at which, pressed against a block, the walker takes the diagonal instead. */
    static final float BLOCKED_SIDE = 8f;
    /** Ticks pressed against a block without moving before the diagonal is taken (brushing one on a step is normal). */
    static final int BLOCKED_TICKS = 3;
    private int blockedTicks;

    /** How far above a climb's node (blocks) the player may stand, on the ground over its cell, and have made it. */
    static final double CLIMB_LANDED_ABOVE = 3.0;

    /**
     * How far below its node (blocks) the player may stand on a climb's launch spot: a node is the block over its floor,
     * and that floor may be a slab, the low half of a stair or snow layers. Lower is a hole beside it.
     */
    static final double LOW_FLOOR = 0.8;

    /** Blocks off the line of a climb at which lining it up strafes back onto the line (see {@link #steer}). */
    static final double SIDE_NUDGE = 0.12;

    /** How far {@code pos} is to the side of the line from {@code a}'s centre to {@code b}'s (blocks, signed). */
    static double lateral(PathNode a, PathNode b, Vec3 pos) {
        double dx = b.x() - a.x(), dz = b.z() - a.z();
        double len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            return 0;
        }
        return ((pos.x - (b.x() + 0.5)) * dz - (pos.z - (b.z() + 0.5)) * dx) / len;
    }

    /** The walking for this tick toward {@code path[index]}. */
    public Step steer(Body b, BlockGetter level, List<PathNode> path, int index, boolean sprint) {
        PathNode target = path.get(index);
        PathNode prev = path.get(index - 1);
        Vec3 pos = b.pos();
        float stepHeight = stats == null ? PathSettings.STEP_HEIGHT : stats.stepHeight();
        // A climb of more than one block (Jump Boost) is planned from the launch node's column only: stand on its
        // centre, jump straight up, and head for the ledge once the feet are above it. Drifting toward the ledge
        // early walks off the launch spot or clips the blocks beside the column.
        boolean tall = target.move() == PathNode.Move.ASCEND && target.y() - prev.y() > 1 && !b.inWater();
        Vec3 goal = target.center();
        boolean hold = false;
        boolean tallJump = false;
        boolean toLaunch = false;
        if (tall) {
            double ld = Math.hypot(prev.center().x - pos.x, prev.center().z - pos.z);
            double hs = Math.hypot(b.velocity().x, b.velocity().z);
            if (b.onGround()) {
                // Settled close to the centre but kept off the last bit (an overhang, a block edge): jump from there
                // after half a second rather than nudging forever.
                // Settled by position, not velocity: sneaking against a ledge edge, the edge guard stops the movement
                // and leaves the velocity up (14 s standing still at 0.21 from the centre).
                boolean still = hs < 0.06 || lastLaunchPos != null && pos.distanceToSqr(lastLaunchPos) < 0.03 * 0.03;
                lastLaunchPos = pos;
                launchTicks = ld < 0.35 && still ? launchTicks + 1 : 0;
                if ((ld < 0.2 || launchTicks > LAUNCH_SETTLE_TICKS) && still && pos.y > prev.y() - LOW_FLOOR) {
                    tallJump = true;
                    hold = true;
                    launchTicks = 0;
                } else {
                    goal = prev.center();
                    toLaunch = true;
                }
            } else if (pos.y < target.y() - 0.05) {
                hold = true;
            }
        }
        // Precise moves (jumps, climbs, swimming) aim at their node; flat walking aims ahead along the path, so the
        // block-grid staircase becomes a straight line and corners are cut like a player would.
        double toTarget = Math.hypot(target.center().x - pos.x, target.center().z - pos.z);
        boolean special = target.move().needsJump() || target.move() == PathNode.Move.SWIM_UP
                || target.move() == PathNode.Move.SWIM_DOWN || b.inWater();
        // Exact aim only for the last couple of blocks before a jump (or in water); a jump further away is walked
        // to in a straight line like any other point.
        boolean precise = special && (toTarget < 2.2 || b.inWater() || !b.onGround());
        Vec3 aim = special ? goal : lookAhead(level, path, index, pos, stepHeight);
        // Off the path's line with no straight walk to the node (a corner cell without floor in between): follow
        // the segment from the previous node instead, a little ahead of where the player is along it.
        Vec3 onLine = special || !b.onGround() || prev.y() != target.y()
                || straightOn(level, pos, target, stepHeight) ? null : joinSegment(level, prev, target, pos);
        lastBranch = tall ? "tall climb" : precise ? "precise (jump/water)" : special ? "jump node, far" : "look-ahead";
        if (onLine != null) {
            lastBranch = "on segment";
            aim = onLine;
            smoothAim = aim;
        } else {
            // Ease the aim point too: it jumps from node to node, the heading shouldn't.
            smoothAim = precise || smoothAim == null || smoothAim.distanceToSqr(aim) > 64 ? aim
                    : dropsSoon(path, index) ? smoothAim.lerp(aim, 0.25) : ahead(pos, smoothAim.lerp(aim, 0.25), aim);
            aim = smoothAim;
        }
        lastAim = aim;
        double dx = goal.x - pos.x;
        double dz = goal.z - pos.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float heading = Rotation.between(pos, new Vec3(aim.x, pos.y, aim.z)).yaw();
        // Lining up a jump, look along the path segment (prev -> jump node): steady, unlike the direction to the
        // node's centre, which spins as the player passes close to it. The keys do the fine positioning.
        float camera = precise && (prev.x() != target.x() || prev.z() != target.z())
                ? Rotation.between(prev.center(), new Vec3(target.center().x, prev.y(), target.center().z)).yaw()
                : heading;
        // The direction to a point close by swings wildly as the player moves past or over it (a Jump Boost arc
        // carries them over its aim; landing, a node is passed at half a block): the camera holds its heading then
        // and the keys, relative to it, do the steering. It turns only toward an aim that is a real direction.
        // Lining up a one-block step the camera looks along the segment, so a node a little to one side stays less
        // than half an octant off and W alone never gets there: the player runs at the step off-centre and the
        // hitbox catches the block beside the ledge (0.23 off, a tree trunk beside the step,
        // the same jump 3 re-paths in a row). Off the line, look at the node itself, as a player would.
        if (precise && !tall && !b.inWater() && target.move() == PathNode.Move.ASCEND && toTarget > 0.6
                && Math.abs(lateral(prev, target, pos)) > SIDE_NUDGE) {
            camera = heading;
        }
        double aimDist = Math.hypot(aim.x - pos.x, aim.z - pos.z);
        if (!precise && aimDist < (b.onGround() ? CAMERA_MIN_AIM : CAMERA_MIN_AIM_AIR)) {
            camera = resting(b, path, index);
        }

        // Keys from the wanted direction relative to wherever the camera is: the best of the eight combos (W, W+D,
        // D, S+D, S, S+A, A, W+A), kept while it is within 30 degrees so it doesn't flicker. Walking starts at
        // once, whatever the camera is doing, and works the same when another module holds the camera.
        float rel = Rotation.wrap(heading - b.yaw());
        int best = Math.floorMod(Math.round(rel / 45f), 8);
        float keptErr = Math.abs(Rotation.wrap(rel - octant * 45f));
        // Running with the camera about to face the way: W alone, and the turn does the rest. A side key pressed for the
        // tick or two until the camera is there is a flicker no player makes.
        turnTicks = Math.abs(rel) > 22.5f ? turnTicks + 1 : 0;
        if (camera == heading && !precise && b.onGround() && Math.abs(rel) < TURN_IN && turnTicks <= TURN_TICKS && walkingOn(path, index)) {
            octant = 0;
        } else if (keptErr > 30f) {
            octant = best;
        }
        // Pressed against a block with the aim a little to one side, W alone pushes into it forever: on a block's edge
        // with a hole beside, the way on was half a block over past a wool block the body overlapped, 16 degrees off,
        // and W+sneak stood there for half a minute. Take the diagonal toward the aim.
        float offKey = Rotation.wrap(rel - octant * 45f);
        boolean pinned = b.onGround() && b.horizontalCollision()
                && Math.hypot(b.velocity().x, b.velocity().z) < 0.03;
        blockedTicks = pinned ? blockedTicks + 1 : 0;
        if (blockedTicks >= BLOCKED_TICKS && octant % 2 == 0 && Math.abs(offKey) > BLOCKED_SIDE
                && Math.abs(offKey) < 45f) {
            octant = Math.floorMod(octant + (offKey > 0 ? 1 : -1), 8);
        }
        // Horizontal speed (blocks/tick; vanilla sprint ~0.28, much more with SkyBlock Speed): jump timing and
        // braking scale with it.
        double speed = Math.hypot(b.velocity().x, b.velocity().z);
        // Brake for the final node: ground friction stops the player within about 1.6 ticks' worth of speed. At
        // SkyBlock speeds (a block a tick) also before a jump or a drop, or the momentum carries well past it. A bend on
        // open ground is run through: a little wide of the path is fine, and edges are kept to by stayOn.
        boolean onLaunch = toLaunch;
        boolean braking = index == path.size() - 1 && dist < speed * 1.6 && speed > 0.15
                || corner(path, index) && speed > 0.45 && dist < speed * 2.5 && !walkingOn(path, index)
                || onLaunch && dist < speed * 2.0;
        boolean moving = (onLaunch ? dist > 0.12 : dist > 0.1) && !braking && !hold;
        boolean forward = moving && (octant == 7 || octant == 0 || octant == 1);
        boolean back = moving && (octant == 3 || octant == 4 || octant == 5);
        boolean right = moving && (octant == 1 || octant == 2 || octant == 3);
        boolean left = moving && (octant == 5 || octant == 6 || octant == 7);

        boolean straight = forward && !back;
        boolean wantSprint = sprint && straight && !b.inWater() && !onLaunch && !tall
                && (dist > 1.2 || target.move() == PathNode.Move.GAP_JUMP);

        boolean jump = false;
        if (b.inWater()) {
            jump = target.y() >= Math.floor(pos.y) || target.move() == PathNode.Move.SWIM_UP;
        } else if (b.onGround()) {
            if (tall) {
                // on the launch centre: up; below it (fell into a hole beside): step back up onto it
                jump = tallJump || pos.y < prev.y() - 0.5 && b.horizontalCollision();
            } else if (target.move() == PathNode.Move.ASCEND && target.y() > Math.floor(pos.y + 0.01) && dist < 1.0 + 1.2 * speed) {
                jump = true;
            } else if (target.move() == PathNode.Move.GAP_JUMP && dist < 1.45 + 1.1 * speed && dist > 0.6) {
                jump = true;
            } else if (b.horizontalCollision() && target.y() >= Math.floor(pos.y + 0.01)
                    && (dist < 1.5 || pos.y < target.y() - 0.5) && lowStep(level, pos, heading, stepHeight)) {
                jump = true; // nudged into a low obstacle too high to walk up, never a wall: with Jump Boost
                             // a jump is several blocks high and lands wherever it can
            }
        }
        Jump j = jump ? Jump.PRESS : b.inWater() ? Jump.KEEP : Jump.LET_GO_ON_GROUND;
        // Sneak for the last stretch onto a tall climb's launch centre: at SkyBlock speed one tap carries ~0.3 blocks.
        boolean sneak = onLaunch && dist < 1.0 && pos.y > prev.y() - LOW_FLOOR || tallJump;
        Step step = new Step(heading, camera, precise, dist, forward, back, left, right, wantSprint, j, sneak);
        if (stats != null && !jump && !sneak) {
            step = land(b, level, path, index, step, moving ? octant : -1);
        } else if (stats != null && jump && b.onGround() && !tall && target.move() == PathNode.Move.ASCEND
                && target.y() > pos.y + 0.05) {
            step = takeoff(b, level, path, index, step, moving ? octant : -1);
        }
        sprinting = step.forward() && (step.sprint() || sprinting) && !step.sneak();
        return step;
    }

    /** The player's movement, to play a drop through before taking it; null (the default) takes drops as they come. */
    public WalkSteer stats(MoveSim.Stats stats) {
        this.stats = stats;
        return this;
    }

    private MoveSim.Stats stats;
    private boolean sprinting;
    /** Ticks on the ground, times five at rest, looking for a safe key to node {@code waitedAt}, and how many are allowed. */
    private int waited;
    private int waitedAt;
    private static final int MAX_WAIT = 30;

    /** {@code step}, or when that jump would overshoot, one that doesn't, or slowing down for it. */
    private Step takeoff(Body b, BlockGetter level, List<PathNode> path, int index, Step step, int octant) {
        Landing.Takeoff t = Landing.takeoff(level, stats, b, sprinting, path, index, new Landing.Keys(octant), step.sprint());
        boolean rests = Math.hypot(b.velocity().x, b.velocity().z) < 0.01;
        if (t == null || !t.jump() && rests) {
            return step;
        }
        lastBranch = "take-off";
        MoveSim.Keys k = t.keys().sim(false);
        return new Step(step.headingYaw(), resting(b, path, index), true, step.distance(), k.forward(), k.back(), k.left(), k.right(), false,
                t.jump() ? Jump.PRESS : Jump.LET_GO_ON_GROUND, false);
    }

    /**
     * The first node from {@code index} on that is not behind the player: walked past on the way to the next one, however
     * far beside it. For looking ahead only, nothing says that there is a straight way on.
     */
    static int ahead(Vec3 pos, List<PathNode> path, int index) {
        int i = index;
        while (behind(pos, path, i)) {
            i++;
        }
        return i;
    }

    private static boolean behind(Vec3 pos, List<PathNode> path, int i) {
        if (i + 1 >= path.size() || !walkLike(path, i) || !walkLike(path, i + 1)) {
            return false;
        }
        Vec3 a = path.get(i).center();
        Vec3 b = path.get(i + 1).center();
        return (pos.x - a.x) * (b.x - a.x) + (pos.z - a.z) * (b.z - a.z) > 0;
    }

    /** Where to go on along a new {@code path} that was planned from where the player was a moment ago. */
    static int join(BlockGetter level, Body b, List<PathNode> path, float stepHeight) {
        int i = advance(b, path, 1);
        while (behind(b.pos(), path, i) && Math.abs(b.pos().y - path.get(i).y()) <= 1.25
                && clearSlope(level, b.pos(), (int) Math.floor(b.pos().y + 0.01), path.get(i + 1).center(), path.get(i + 1).y(), stepHeight)) {
            i++;
        }
        return i;
    }

    /** Up to this far (degrees) off the way a resting camera stays where it is. */
    private static final float REST_WITHIN = 40f;
    /** Which way the path leads is taken from where it is this far (blocks) from the player. */
    private static final double WAY_AHEAD = 3;

    /**
     * The camera while there is no steady point to look at: the aim is too close, or the keys, relative to the camera,
     * are chosen to bring the player down on a landing. It rests, unless it looks somewhere else than the way goes. On
     * ground that falls every few steps one or the other is always the case, and a camera that rested through all of
     * them had the player run whole slopes backwards.
     */
    private static float resting(Body b, List<PathNode> path, int index) {
        for (int i = ahead(b.pos(), path, index); i < path.size() && !path.get(i).teleport(); i++) {
            Vec3 c = path.get(i).center();
            if (Math.hypot(c.x - b.pos().x, c.z - b.pos().z) >= WAY_AHEAD) {
                float way = Rotation.between(b.pos(), new Vec3(c.x, b.pos().y, c.z)).yaw();
                return Math.abs(Rotation.wrap(way - b.yaw())) <= REST_WITHIN ? b.yaw() : way;
            }
        }
        return b.yaw();
    }

    /** {@code step}, or with a drop close by that it would overshoot, the keys that come down on it. */
    private Step land(Body b, BlockGetter level, List<PathNode> path, int index, Step step, int octant) {
        int drop = Landing.drop(b, path, index);
        Landing.Keys usual = new Landing.Keys(octant);
        Landing.Keys keys = drop >= 0 ? Landing.choose(level, stats, b, sprinting, path, drop, usual, step.sprint())
                : b.onGround() && walkLike(path, index) ? Landing.stayOn(level, stats, b, sprinting, path, index, usual, step.sprint(), lastAim)
                : null;
        if (keys == null) {
            return step;
        }
        // Nothing it could press looks good, for a while now: the usual way then, rather than standing here.
        boolean rests = Math.hypot(b.velocity().x, b.velocity().z) < 0.01;
        waited = index != waitedAt ? 0 : !b.onGround() ? waited : rests ? waited + 5 : waited + 1;
        waitedAt = index;
        if (waited > MAX_WAIT) {
            return step;
        }
        lastBranch = "landing";
        MoveSim.Keys k = keys.sim(false);
        return new Step(step.headingYaw(), resting(b, path, index), true, step.distance(), k.forward(), k.back(), k.left(), k.right(), false,
                step.jump(), false);
    }

    /** True when the block just ahead (along {@code yaw}) is a one-high step that takes a jump: solid at the feet, free above. */
    static boolean lowStep(BlockGetter level, Vec3 pos, float yaw, float stepHeight) {
        double r = Math.toRadians(yaw);
        int x = (int) Math.floor(pos.x - Math.sin(r) * 0.6);
        int z = (int) Math.floor(pos.z + Math.cos(r) * 0.6);
        int y = (int) Math.floor(pos.y + 0.01);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockState ahead = level.getBlockState(m.set(x, y, z));
        boolean feet = BlockClass.has(BlockClass.of(ahead), BlockClass.PASSABLE) || y + BlockClass.top(ahead) - pos.y <= stepHeight;
        boolean above = BlockClass.has(BlockClass.of(level.getBlockState(m.set(x, y + 1, z))), BlockClass.PASSABLE)
                && BlockClass.has(BlockClass.of(level.getBlockState(m.set(x, y + 2, z))), BlockClass.PASSABLE);
        return !feet && above;
    }

    /**
     * Where to get back onto the segment from {@code a} to {@code b}: the further beside it, the further on, as far as the
     * player can walk to in a straight line. Aimed right beside them, a fast player swings round toward the line and back.
     */
    private static Vec3 joinSegment(BlockGetter level, PathNode a, PathNode b, Vec3 pos) {
        for (double on = JOIN_SLANT * Math.abs(lateral(a, b, pos)); on > JOIN_NEAREST; on -= 0.5) {
            Vec3 to = alongSegment(a, b, pos, on);
            if (clearLine(level, pos, to, b.y())) {
                return to;
            }
        }
        return alongSegment(a, b, pos, JOIN_NEAREST);
    }

    private static final double JOIN_NEAREST = 0.6;
    private static final double JOIN_SLANT = 3;

    /** The point {@code on} blocks ahead of the player's projection onto the segment from {@code a} to {@code b}. */
    static Vec3 alongSegment(PathNode a, PathNode b, Vec3 pos, double on) {
        double ax = a.x() + 0.5;
        double az = a.z() + 0.5;
        double sx = b.x() + 0.5 - ax;
        double sz = b.z() + 0.5 - az;
        double len = Math.hypot(sx, sz);
        if (len < 1e-6) {
            return b.center();
        }
        double u = ((pos.x - ax) * sx + (pos.z - az) * sz) / (len * len) + on / len;
        u = Math.max(0, Math.min(1, u));
        return new Vec3(ax + sx * u, b.y(), az + sz * u);
    }

    /** True when the path turns or changes level at node {@code i}: where speed must be down to follow it. */
    static boolean corner(List<PathNode> path, int i) {
        if (i <= 0 || i >= path.size() - 1) {
            return false;
        }
        PathNode n = path.get(i);
        for (int k = i; k <= Math.min(path.size() - 1, i + 2); k++) {
            if (!walkLike(path, k)) {
                return true; // a jump or a drop here or within the next two nodes: speed down in time
            }
        }
        PathNode c;
        // The direction over two nodes each way: a staircase of one-axis steps up a slope heads one way, not around
        // a corner at every block.
        PathNode a = path.get(Math.max(0, i - 2));
        c = path.get(Math.min(path.size() - 1, i + 2));
        double inX = n.x() - a.x();
        double inZ = n.z() - a.z();
        double outX = c.x() - n.x();
        double outZ = c.z() - n.z();
        double cos = (inX * outX + inZ * outZ) / Math.sqrt((inX * inX + inZ * inZ) * (outX * outX + outZ * outZ) + 1e-9);
        return cos < 0.7; // more than ~45 degrees
    }

    /**
     * The farthest point up to {@link #LOOK_AHEAD} blocks along the path from the current node that the player can
     * walk to in a straight line: level or sloping nodes (no jumps or real drops in between), with a clear, floored corridor
     * as wide as the player. Around a bend it only skips path nodes while the line keeps {@link #ROOM} from walls and
     * drops ({@link #keepsRoom}). Falls back to the path just ahead ({@link #rejoin}), or the current node.
     */
    static Vec3 lookAhead(BlockGetter level, List<PathNode> path, int index, Vec3 pos, float stepHeight) {
        PathNode first = path.get(index);
        Vec3 best = first.center();
        boolean above = first.move() == PathNode.Move.DESCEND && pos.y > first.y() + 0.5;
        if (above && !gentle(path, index)) {
            // Still above the cell being dropped into: aim into it. The edge rule below would shift the aim toward
            // the node after the landing, and where that one lies back under the ledge (a drop into a one-wide hole,
            // then out the side) the aim sits on the lip and the player shuffles there forever (random walk
            // 43,142,174: 70 ticks at 0.25 from the middle).
            return best;
        }
        double travelled = Math.sqrt(Math.pow(first.center().x - pos.x, 2) + Math.pow(first.center().z - pos.z, 2));
        for (int j = index + 1; j < path.size(); j++) {
            PathNode a = path.get(j - 1);
            PathNode n = path.get(j);
            if (n.teleport()) {
                break; // a flight starts exactly on its launch spot (the node before it): walk there, not beyond
            }
            if (!walkLike(path, j)) {
                // A drop or a gap ahead: head for the edge it starts from, so the approach is one straight line. Before a
                // climb that edge is the wall climbed: aimed into it, the player slides along whatever is beside the step.
                if (n.y() <= a.y() && (!above && best == a.center() || best.equals(a.center()))) {
                    best = a.center().add((n.x() - a.x()) * 0.4, 0, (n.z() - a.z()) * 0.4);
                }
                break;
            }
            travelled += Math.sqrt(Math.pow(n.x() - a.x(), 2) + Math.pow(n.z() - a.z(), 2));
            if (travelled > LOOK_AHEAD) {
                break;
            }
            // Steps (slabs, stairs) planned along one axis zigzag on a slope taken at an angle: walk it straight.
            // On one level only when the player stands on it already: below a step the line at its level has no floor yet, and
            // aimed at every step by itself the player went up them in a zigzag.
            boolean flat = n.y() == first.y() && !above && onLevel(pos, n);
            if (flat ? !clearLine(level, pos, n.center(), n.y())
                    : !clearSlope(level, pos, (int) Math.floor(pos.y + 0.01), n.center(), n.y(), stepHeight)) {
                break;
            }
            if (Math.hypot(n.center().x - pos.x, n.center().z - pos.z) > FITS_NEAR && !keepsRoom(level, path, index, j, pos)) {
                break;
            }
            best = n.center();
        }
        if (!above && best.equals(first.center())) {
            Vec3 ahead = rejoin(level, path, index, pos);
            return ahead != null ? ahead : best;
        }
        return best;
    }

    /** How far along the path {@link #rejoin} aims, and how far beside it the player may be for that. */
    private static final double REJOIN_AHEAD = 3.0;
    private static final double REJOIN_BESIDE = 2.5;

    /**
     * Where to get back onto the path once the current node is a corner already left behind: a point on the stretch
     * after it, a little ahead of the player, that can be walked to straight. Null while the corner is still ahead.
     * Aiming at the corner itself then would turn the player around, and around again as soon as the way on is clear.
     */
    private static Vec3 rejoin(BlockGetter level, List<PathNode> path, int index, Vec3 pos) {
        if (index + 1 >= path.size()) {
            return null;
        }
        PathNode a = path.get(index);
        PathNode b = path.get(index + 1);
        if (a.move() != PathNode.Move.WALK && a.move() != PathNode.Move.STEP || b.move() != PathNode.Move.WALK || a.y() != b.y()
                || Math.abs(pos.y - a.y()) > 0.6) {
            return null;
        }
        Vec3 from = a.center();
        double dx = b.x() - a.x();
        double dz = b.z() - a.z();
        double len = Math.hypot(dx, dz);
        double along = ((pos.x - from.x) * dx + (pos.z - from.z) * dz) / len;
        double beside = Math.abs((pos.x - from.x) * dz - (pos.z - from.z) * dx) / len;
        if (along <= 0 || beside > REJOIN_BESIDE) {
            return null;
        }
        for (double d = Math.min(len, along + REJOIN_AHEAD); d > along; d -= 0.5) {
            Vec3 p = from.add(dx * d / len, 0, dz * d / len);
            if (clearLine(level, pos, p, a.y())) {
                return p;
            }
        }
        return null;
    }

    /**
     * Up to this far (blocks) a straight line only has to fit the player. Held to the path's every node for want of room, the
     * aim was right at the feet of a fast player, and the way there swung round as they ran past it.
     */
    static final double FITS_NEAR = 4;
    /** Room (blocks) kept to each side of a line that leaves the path to cut a bend. */
    static final double ROOM = 1.3;
    /** A line this close (blocks) to the nodes it skips is the path itself, however narrow that is. */
    static final double ON_PATH = 0.6;

    /**
     * Whether walking straight from {@code pos} to node {@code j} is fine for what it skips: it stays on the path, or it
     * has {@link #ROOM} on both sides. The path keeps to the middle of a corridor; the shortest line the body fits
     * through would leave it for the inner wall at every bend.
     */
    private static boolean keepsRoom(BlockGetter level, List<PathNode> path, int index, int j, Vec3 pos) {
        Vec3 to = path.get(j).center();
        double dx = to.x - pos.x;
        double dz = to.z - pos.z;
        double len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            return true;
        }
        boolean on = true;
        for (int i = index; i < j && on; i++) {
            Vec3 c = path.get(i).center();
            on = Math.abs((c.x - pos.x) * dz - (c.z - pos.z) * dx) / len <= ON_PATH;
        }
        if (on) {
            return true;
        }
        // Down a level the end counts too: a landing with nothing beside it is reached along the path, not across the edge.
        double until = path.get(j).y() < pos.y - 0.6 ? len + 0.25 : len - 0.5;
        for (double t = 1; t < until; t += 0.5) {
            int y = (int) Math.floor(pos.y + (to.y - pos.y) * t / len + 0.5);
            for (int side = -1; side <= 1; side += 2) {
                int x = (int) Math.floor(pos.x + (dx * t + side * dz * ROOM) / len);
                int z = (int) Math.floor(pos.z + (dz * t - side * dx * ROOM) / len);
                if (wallOrDrop(level, x, y, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Something at head height beside feet level {@code y}, or no floor for three blocks down. */
    private static boolean wallOrDrop(BlockGetter level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        if (!BlockClass.has(BlockClass.of(level.getBlockState(m.set(x, y + 1, z))), BlockClass.PASSABLE)) {
            return true;
        }
        for (int d = 0; d <= 4; d++) {
            int f = BlockClass.of(level.getBlockState(m.set(x, y - d, z)));
            if (!BlockClass.has(f, BlockClass.PASSABLE) || BlockClass.has(f, BlockClass.WATER)) {
                return false;
            }
        }
        return true;
    }

    /**
     * True when a 0.6-wide player can walk straight from {@code from} (feet block {@code fromY}) to {@code to} (feet
     * block {@code toY}) over ground that rises or falls gently: along the line the floor under the player never
     * rises by more than {@code stepHeight} or falls by more than a block between samples a quarter block apart, with
     * room for the body above it.
     */
    static boolean clearSlope(BlockGetter level, Vec3 from, int fromY, Vec3 to, int toY, float stepHeight) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(len / 0.25));
        int lo = Math.min(fromY, toY) - 1;
        int hi = Math.max(fromY, toY) + 1;
        double last = Double.NaN;
        int lastY = fromY;
        for (int i = 0; i <= steps; i++) {
            double x = from.x + dx * i / steps;
            double z = from.z + dz * i / steps;
            int feet = feetLevel(level, x, z, lastY, lo, hi);
            if (feet == Integer.MIN_VALUE) {
                return false;
            }
            double surface = surface(level, x, z, feet);
            if (!Double.isNaN(last) && (surface - last > stepHeight || last - surface > 1.05)) {
                return false;
            }
            // Up a whole block the body rises before it is over it: the head needs the room where it stood, too.
            if (surface - last > PathSettings.STEP_HEIGHT && !headroom(level, x - dx / steps, z - dz / steps, feet + 1)) {
                return false;
            }
            for (double ox = -0.3; ox <= 0.3; ox += 0.6) {
                for (double oz = -0.3; oz <= 0.3; oz += 0.6) {
                    int bx = (int) Math.floor(x + ox);
                    int bz = (int) Math.floor(z + oz);
                    // the body clears from the floor surface up: the block above the feet must be open at each corner
                    int head = BlockClass.of(level.getBlockState(new BlockPos(bx, feet + 1, bz)));
                    if (!BlockClass.has(head, BlockClass.PASSABLE) || BlockClass.has(
                            BlockClass.of(level.getBlockState(new BlockPos(bx, feet, bz))), BlockClass.DANGER)) {
                        return false;
                    }
                }
            }
            last = surface;
            lastY = feet;
        }
        return true;
    }

    /** True when nothing is in the way of a player's body at (x, z) in the blocks at height {@code y}. */
    private static boolean headroom(BlockGetter level, double x, double z, int y) {
        for (double ox = -0.3; ox <= 0.3; ox += 0.6) {
            for (double oz = -0.3; oz <= 0.3; oz += 0.6) {
                BlockPos p = new BlockPos((int) Math.floor(x + ox), y, (int) Math.floor(z + oz));
                if (!BlockClass.has(BlockClass.of(level.getBlockState(p)), BlockClass.PASSABLE)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The feet block a player standing at (x, z) has, nearest {@code near}, within {@code lo..hi}; MIN_VALUE if none. */
    private static int feetLevel(BlockGetter level, double x, double z, int near, int lo, int hi) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        for (int d = 0; d <= hi - lo; d++) {
            for (int y : new int[] {near + d, near - d}) {
                if (y < lo || y > hi || d == 0 && y != near) {
                    continue;
                }
                BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
                if (BlockClass.has(BlockClass.of(level.getBlockState(m.set(bx, y, bz))), BlockClass.PASSABLE)
                        && BlockClass.has(BlockClass.of(level.getBlockState(m.set(bx, y + 1, bz))), BlockClass.PASSABLE)
                        && BlockClass.has(BlockClass.of(level.getBlockState(m.set(bx, y - 1, bz))), BlockClass.STANDABLE)) {
                    return y;
                }
                if (d == 0) {
                    break;
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    /** Height the feet rest at, standing at (x, z) on feet block {@code feet}: the top of the block below it. */
    private static double surface(BlockGetter level, double x, double z, int feet) {
        BlockPos below = new BlockPos((int) Math.floor(x), feet - 1, (int) Math.floor(z));
        return feet - 1 + BlockClass.top(level.getBlockState(below));
    }

    /** True when a 0.6-wide player can walk straight from {@code from} to {@code to} at feet height {@code y}. */
    static boolean clearLine(BlockGetter level, Vec3 from, Vec3 to, int y) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(len / 0.25));
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= steps; i++) {
            double x = from.x + dx * i / steps;
            double z = from.z + dz * i / steps;
            if (!BlockClass.has(BlockClass.of(level.getBlockState(m.set(Math.floor(x), y - 1, Math.floor(z)))), BlockClass.STANDABLE)) {
                return false; // no floor under the line
            }
            for (double ox = -0.3; ox <= 0.3; ox += 0.6) {
                for (double oz = -0.3; oz <= 0.3; oz += 0.6) {
                    int bx = (int) Math.floor(x + ox);
                    int bz = (int) Math.floor(z + oz);
                    int feet = BlockClass.of(level.getBlockState(m.set(bx, y, bz)));
                    int head = BlockClass.of(level.getBlockState(m.set(bx, y + 1, bz)));
                    if (!BlockClass.has(feet, BlockClass.PASSABLE) || !BlockClass.has(head, BlockClass.PASSABLE)
                            || BlockClass.has(feet, BlockClass.DANGER)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
