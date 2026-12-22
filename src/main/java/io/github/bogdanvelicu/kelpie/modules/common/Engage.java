package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.BlockClass;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.AimPoint;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Hitting or clicking one entity: getting to where the crosshair can reach it, aiming at a point of it the crosshair
 * reaches, and clicking when the crosshair is on it. Shared by everything that attacks or talks to an entity, so they
 * all handle walls, burrows, signs and name tags the same way.
 *
 * <p>"Can be hit from here" is decided by what the crosshair would meet, not by distance: a ray from the eyes to a
 * point of the target's box, stopped by block <i>outlines</i> (what vanilla picks with, so a sign, lantern, fence or
 * carpet in front blocks it too), within entity reach. From where the player stands, with such a point the engage
 * aims and clicks; without one it walks to a spot that has one ({@link #standSpots}). When the camera is on that point
 * but the crosshair still never gets to the target for {@value #STALL_TICKS} ticks, the spot counts as bad and another
 * is tried; after {@value #MAX_SPOTS} the target is {@link Status#UNREACHABLE} and the caller picks another.
 *
 * <p>Distance alone is not enough: walking to "within 3 blocks" and aiming at the centre leaves a Treasure Hoarder in
 * its burrow aimed at for 20 s without a hit, and Emissaries behind whatever stands in front of
 * them.
 */
public final class Engage {
    /** Left click (hit) or right click (talk to an NPC). */
    public enum Kind { ATTACK, INTERACT }

    /** What the engage is doing this tick. */
    public enum Status { MOVING, AIMING, UNREACHABLE }

    /** Ticks with the camera on the aim point but the crosshair never on the target before the spot counts as bad. */
    static final int STALL_TICKS = 40;
    /**
     * Failed spots (a walk that did not get there, or a spot the crosshair never got to the target from) in a row
     * before the target counts as unreachable. Walks cut short because the target came into reach or moved off are
     * not failures, and a hit starts the count again: a goblin that keeps running off is chased until the caller's
     * own time or distance limit (a Golden Goblin hit twice and left after 2 s, its three
     * "spots" used up by re-plans as it ran).
     */
    static final int MAX_SPOTS = 3;
    /** A walk is planned again once the target has moved this far from where it was planned for (blocks). */
    static final double REPLAN_MOVE = 2.5;

    /**
     * How far (blocks) the target may move from where the walk was planned for before it is planned again: {@link
     * #REPLAN_MOVE} close by, a third of the distance further off (a couple of blocks barely changes a walk of 15, and
     * re-planning every half second made the chase stop-and-go).
     */
    public static double replanMove(double distance) {
        return Math.max(REPLAN_MOVE, distance / 3);
    }
    /** Kept short of the full entity reach (blocks): the server checks reach from its own idea of where we are. */
    static final double REACH_MARGIN = 0.3;
    /** A walk to a stand spot may end this far (blocks) from the middle of its block. */
    static final double ARRIVE_TOLERANCE = 0.4;
    /** Stand spots looked for this far sideways of the target's box and this far up or down of its bottom. */
    static final int SPOT_SIDE = 5, SPOT_DOWN = 4, SPOT_UP = 3;
    /** Stand spots offered to the pathfinder at once (it walks to whichever is cheapest to reach). */
    static final int SPOTS = 16;

    private static final double[] SIDE_FRACTIONS = {0.5, 0.3, 0.7, 0.15, 0.85};
    private static final double[] HEIGHT_FRACTIONS = {0.6, 0.8, 0.4, 0.9, 0.25, 0.1};

    private final Object owner;
    private final Entity target;
    private final Kind kind;
    private final float aimSpeed;
    private final int clickGap;
    private PathSettings walkSettings;

    private PathExecutor walker;
    private BlockPos walkFor;
    private RotationRequest aim;
    private final Set<BlockPos> badSpots = new HashSet<>();
    private int failures;
    private int ticks;
    private int lastClick = -1_000;
    private int offTarget;
    private boolean moveOn;
    private boolean clicked;
    private int clicks;

    /**
     * Engages {@code target} for {@code owner} (the module the walks, keys and camera belong to); {@code aimSpeed} is
     * the camera's degrees a tick, {@code clickGap} the ticks between clicks.
     */
    public Engage(Object owner, Entity target, Kind kind, float aimSpeed, int clickGap) {
        this.owner = owner;
        this.target = target;
        this.kind = kind;
        this.aimSpeed = aimSpeed;
        this.clickGap = clickGap;
        this.attempt = io.github.bogdanvelicu.kelpie.util.feedback.Attempts.begin(
                owner instanceof io.github.bogdanvelicu.kelpie.module.Module m ? m.getName() : String.valueOf(owner),
                "engage", kind + " " + EntityUtil.name(target));
    }

    /** This engage's outcome record: ended at the first click, when it gives up, or when cancelled. */
    private final io.github.bogdanvelicu.kelpie.util.feedback.Attempt attempt;

    private Status unreachable(String why) {
        if (!attempt.ended()) {
            attempt.count("spots_failed", failures);
            io.github.bogdanvelicu.kelpie.util.feedback.Incidents.report("unreachable", EntityUtil.name(target) + ": " + why, attempt);
            attempt.end(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.FAILED, "unreachable: " + why);
        }
        return Status.UNREACHABLE;
    }

    /** Settings for the walks to a stand spot (travel modes); the pathfinder's defaults when not set. */
    public Engage walkWith(PathSettings settings) {
        this.walkSettings = settings;
        return this;
    }

    public Entity target() {
        return target;
    }

    /** Whether a click went out this tick. */
    public boolean clicked() {
        return clicked;
    }

    public int clicks() {
        return clicks;
    }

    /** Whether the engage is walking to a stand spot (the walk owns the camera then). */
    public boolean moving() {
        return walker != null;
    }

    /** One tick: walk, aim or click. Client thread, every tick while engaged. */
    public Status tick(LocalPlayer p) {
        ticks++;
        clicked = false;
        double reach = Raycast.entityReach() - REACH_MARGIN;
        Vec3 point = visiblePoint(p.level(), p.getEyePosition(), target.getBoundingBox(), reach);
        if (walker != null) {
            if (point != null && !moveOn && (p.onGround() || p.isInWater())) {
                // In reach and in sight on the way: stop here rather than walk on to the planned spot.
                walker.cancel();
                walker = null;
            } else if (walker.isDone()) {
                // Arrived where it should be hit from, and it still cannot be: walking there again would change nothing.
                boolean outOfReach = point == null && target.blockPosition().closerThan(walkFor, 1.5);
                if (!walker.hasArrived() || outOfReach) {
                    badSpots.add(p.blockPosition());
                    failures++;
                }
                walker = null;
                moveOn = false;
            } else if (walkFor != null && !target.blockPosition().closerThan(walkFor, replanMove(p.distanceTo(target)))) {
                // The target moved off: walk on toward where it is now, swapping the path in without stopping.
                List<BlockPos> spots = walkSpots(p.level(), target.getBoundingBox(), reach, badSpots, p.blockPosition());
                if (spots.isEmpty()) {
                    walker.cancel();
                    walker = null;
                } else {
                    walkFor = target.blockPosition();
                    walker.retarget(Goal.oneOf(spots));
                    return Status.MOVING;
                }
            } else {
                return Status.MOVING;
            }
        }
        if (point == null || moveOn) {
            if (failures >= MAX_SPOTS) {
                return unreachable(failures + " stand spots failed");
            }
            List<BlockPos> spots = walkSpots(p.level(), target.getBoundingBox(), reach, badSpots, p.blockPosition());
            if (spots.isEmpty()) {
                DebugLog.log("engage", "no spot reaches " + EntityUtil.name(target) + " at "
                        + target.blockPosition().toShortString());
                return unreachable("no spot reaches it");
            }
            releaseAim();
            offTarget = 0;
            walkFor = target.blockPosition();
            Goal goal = Goal.oneOf(spots);
            walker = (walkSettings == null ? PathExecutor.walkTo(owner, goal)
                    : PathExecutor.walkTo(owner, goal, walkSettings)).arriveTolerance(ARRIVE_TOLERANCE);
            return Status.MOVING;
        }
        if (aim == null || !aim.isActive()) {
            aim = RotationManager.request(owner, RotationTarget.tracking(() -> aimPoint(p)), RotationManager.PRIORITY_AIM,
                    aimSpeed);
        }
        HitResult hit = Raycast.current();
        if (partOf(hit, target)) {
            offTarget = 0;
            if (ticks - lastClick >= clickGap) {
                if (kind == Kind.ATTACK) {
                    InputManager.leftClick(owner);
                } else {
                    InputManager.rightClick(owner);
                }
                lastClick = ticks;
                if (!attempt.ended()) {
                    attempt.count("spots_failed", failures);
                    attempt.end(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.OK, "");
                }
                failures = 0;
                clicked = true;
                clicks++;
            }
        } else if (aim.isOnTarget(2f) && ++offTarget > STALL_TICKS) {
            DebugLog.log("engage", String.format(Locale.ROOT, "%s at %s: aimed %d ticks from %s, crosshair on %s; trying"
                            + " another spot", EntityUtil.name(target), target.blockPosition().toShortString(), STALL_TICKS,
                    p.blockPosition().toShortString(), describe(hit)));
            badSpots.add(p.blockPosition());
            failures++;
            moveOn = true;
        }
        return Status.AIMING;
    }

    /** Stops walking and aiming (the caller's keys are its own). */
    public void cancel() {
        attempt.end(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.ABANDONED, "cancelled");
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
        releaseAim();
    }

    private void releaseAim() {
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
    }

    /** The point of the target nearest the crosshair (not its middle), in sight and reach: {@link AimPoint#on}. */
    private Vec3 aimPoint(LocalPlayer p) {
        return target.isRemoved() ? null : AimPoint.on(p, target, Raycast.entityReach() - REACH_MARGIN);
    }

    // ------------------------------------------------------------------ geometry (no game state: tested offline)

    /**
     * The point of {@code box} to aim at from {@code eye}: nearest its middle among those within {@code reach} that a
     * ray from the eyes reaches without meeting a block outline. Null when there is none.
     */
    public static Vec3 visiblePoint(BlockGetter level, Vec3 eye, AABB box, double reach) {
        if (distance(eye, box) > reach) {
            return null;
        }
        for (double fy : HEIGHT_FRACTIONS) {
            for (double fx : SIDE_FRACTIONS) {
                for (double fz : SIDE_FRACTIONS) {
                    Vec3 pt = new Vec3(box.minX + box.getXsize() * fx, box.minY + box.getYsize() * fy,
                            box.minZ + box.getZsize() * fz);
                    if (pt.distanceTo(eye) <= reach && clear(level, eye, pt)) {
                        return pt;
                    }
                }
            }
        }
        return null;
    }

    private static boolean clear(BlockGetter level, Vec3 from, Vec3 to) {
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        return hit.getType() == HitResult.Type.MISS;
    }

    /** Distance from {@code eye} to the nearest point of {@code box}. */
    static double distance(Vec3 eye, AABB box) {
        double dx = Math.max(Math.max(box.minX - eye.x, 0), eye.x - box.maxX);
        double dy = Math.max(Math.max(box.minY - eye.y, 0), eye.y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - eye.z, 0), eye.z - box.maxZ);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Feet blocks near {@code box} the player can stand in and hit it from ({@link #visiblePoint} from the eyes there),
     * nearest {@code from} first, at most {@value #SPOTS}; {@code exclude} are left out.
     */
    public static List<BlockPos> standSpots(BlockGetter level, AABB box, double reach, Set<BlockPos> exclude, BlockPos from) {
        List<BlockPos> out = new ArrayList<>();
        int x0 = (int) Math.floor(box.minX) - SPOT_SIDE, x1 = (int) Math.floor(box.maxX) + SPOT_SIDE;
        int z0 = (int) Math.floor(box.minZ) - SPOT_SIDE, z1 = (int) Math.floor(box.maxZ) + SPOT_SIDE;
        int y0 = (int) Math.floor(box.minY) - SPOT_DOWN, y1 = (int) Math.floor(box.minY) + SPOT_UP;
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    BlockPos c = new BlockPos(x, y, z);
                    if (exclude.contains(c) || !standable(level, c)
                            || box.intersects(x + 0.2, y, z + 0.2, x + 0.8, y + 1.8, z + 0.8)) { // not in the target
                        continue;
                    }
                    Vec3 eye = new Vec3(x + 0.5, y + 1.62, z + 0.5);
                    if (visiblePoint(level, eye, box, reach) != null) {
                        out.add(c);
                    }
                }
            }
        }
        out.sort(java.util.Comparator.comparingDouble(c -> c.distSqr(from)));
        return out.size() > SPOTS ? new ArrayList<>(out.subList(0, SPOTS)) : out;
    }

    /**
     * The {@link #standSpots} to walk to: those that still reach when the walk ends {@link #ARRIVE_TOLERANCE} short of
     * the middle of the block, and only when there are none the ones at the very edge of the reach. Nearest first alone
     * is always the edge, and from a little short of it the target is out of reach.
     */
    static List<BlockPos> walkSpots(BlockGetter level, AABB box, double reach, Set<BlockPos> exclude, BlockPos from) {
        List<BlockPos> sure = standSpots(level, box, reach - ARRIVE_TOLERANCE, exclude, from);
        return sure.isEmpty() ? standSpots(level, box, reach, exclude, from) : sure;
    }

    /** Feet block {@code c} has room for the player (feet and head passable) and a floor, and is not lava or harmful. */
    public static boolean standable(BlockGetter level, BlockPos c) {
        int feet = BlockClass.of(level.getBlockState(c));
        int head = BlockClass.of(level.getBlockState(c.above()));
        int below = BlockClass.of(level.getBlockState(c.below()));
        return (feet & BlockClass.PASSABLE) != 0 && (head & BlockClass.PASSABLE) != 0 && (below & BlockClass.STANDABLE) != 0
                && ((feet | head) & (BlockClass.LAVA | BlockClass.DANGER)) == 0;
    }

    /**
     * Whether the crosshair is on {@code target} or on an entity that is part of it: Hypixel NPCs and mobs carry
     * name-tag stands and other entities overlapping the body, and the crosshair picks whichever is nearest. Clicking
     * those is clicking the target.
     */
    public static boolean partOf(HitResult hit, Entity target) {
        if (!(hit instanceof EntityHitResult eh)) {
            return false;
        }
        Entity e = eh.getEntity();
        return e == target || e.getBoundingBox().intersects(target.getBoundingBox().inflate(0.3, 0.6, 0.3));
    }

    /** What the crosshair is on, for the logs. */
    public static String describe(HitResult hit) {
        if (hit instanceof EntityHitResult eh) {
            Entity e = eh.getEntity();
            return e.getType().toShortString() + " '" + EntityUtil.name(e) + "' at " + e.blockPosition().toShortString();
        }
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            var level = Minecraft.getInstance().level;
            return "block " + (level == null ? "?" : level.getBlockState(bh.getBlockPos()).getBlock().getName().getString())
                    + " at " + bh.getBlockPos().toShortString();
        }
        return "nothing";
    }
}
