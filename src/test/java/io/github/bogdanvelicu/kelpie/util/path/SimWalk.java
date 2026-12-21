package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Walks a path the way {@link PathExecutor} does ({@link WalkSteer} decides the keys, the camera turns at the
 * executor's speed) with {@link MoveSim} as the player: a whole walk in milliseconds, no game.
 */
final class SimWalk {
    /** How a walk went: arrived or not, in how many ticks, why not, and the player's track (one point per tick). */
    record Result(boolean arrived, int ticks, String why, List<Vec3> track) {
        @Override
        public String toString() {
            Vec3 end = track.isEmpty() ? null : track.get(track.size() - 1);
            return String.format(Locale.ROOT, "%s after %d ticks%s, ended at %s", arrived ? "arrived" : "FAILED", ticks,
                    why.isEmpty() ? "" : " (" + why + ")", end == null ? "-" : String.format(Locale.ROOT, "%.2f %.2f %.2f", end.x, end.y, end.z));
        }
    }

    /** Degrees per tick the camera turns (the executor's default rotation speed). */
    static final float TURN = 14f;
    /** Ticks without getting 0.6 blocks further from an anchor before it counts as stuck (the executor's default). */
    static final int STUCK = 40;

    private SimWalk() {
    }

    /** Called every tick with the steering's view: (path, index, step, steer, camera yaw change this tick, position). */
    interface Observer {
        void tick(List<PathNode> path, int index, WalkSteer.Step step, WalkSteer steer, float turned, Vec3 pos);
    }

    static final ThreadLocal<Boolean> LANDS = ThreadLocal.withInitial(() -> true);
    static Observer OBSERVER;

    /** Print every tick of the next walk (set by a test for one route). */
    static boolean TRACE;

    static Result walk(BlockGetter world, List<PathNode> path, MoveSim.Stats stats, int maxTicks) {
        PathNode first = path.get(0);
        float yaw = path.size() > 1 ? Rotation.between(first.center(), path.get(1).center()).yaw() : 0;
        return walk(world, path, stats, maxTicks, new Vec3(first.x() + 0.5, first.y(), first.z() + 0.5), yaw);
    }

    /** A new plan from where the sim stands to {@code last} (as the walker's re-plan), or null. */
    static List<PathNode> plan(BlockGetter world, MoveSim.Stats stats, MoveSim sim, PathNode last) {
        int x = (int) Math.floor(sim.x), y = (int) Math.floor(sim.y + 0.5), z = (int) Math.floor(sim.z);
        BlockSnapshot snap = BlockSnapshot.of((bx, by, bz) -> world.getBlockState(new net.minecraft.core.BlockPos(bx, by, bz)),
                Math.min(x, last.x()) - 24, Math.min(y, last.y()) - 12, Math.min(z, last.z()) - 24,
                Math.max(x, last.x()) + 24, Math.max(y, last.y()) + 12, Math.max(z, last.z()) + 24);
        PathResult r = Pathfinder.search(snap, new net.minecraft.core.BlockPos(x, y, z),
                Goal.block(new net.minecraft.core.BlockPos(last.x(), last.y(), last.z())),
                new PathSettings().allowWater(false).applyJumpBoost(stats.jumpBoost() - 1).stepHeight(stats.stepHeight()), () -> false, System.nanoTime());
        return r.usable() ? r.nodes() : null;
    }

    /**
     * Same, from an exact start (a bug report's player position and facing, which is rarely the middle of a block:
     * an off-centre player catches corners a centred one does not).
     */
    static Result walk(BlockGetter world, List<PathNode> path, MoveSim.Stats stats, int maxTicks, Vec3 start, float startYaw) {
        MoveSim sim = new MoveSim(world, stats, start.x, start.y, start.z);
        float yaw = startYaw;
        WalkSteer steer = new WalkSteer().stats(LANDS.get() ? stats : null);
        WalkSteer.Progress progress = new WalkSteer.Progress();
        List<Vec3> track = new ArrayList<>();
        int index = 1;
        int replans = 0;
        int jumpHold = 0;
        Vec3 anchor = sim.position();
        int still = 0;
        PathNode last = path.get(path.size() - 1);
        for (int t = 1; t <= maxTicks; t++) {
            WalkSteer.Body body = new WalkSteer.Body(sim.position(), new Vec3(sim.vx, sim.vy, sim.vz), yaw, sim.onGround,
                    false, sim.horizontalCollision);
            if (sim.onGround && WalkSteer.reached(body, last, true)
                    && Math.hypot(last.x() + 0.5 - sim.x, last.z() + 0.5 - sim.z) <= 0.5) {
                return new Result(true, t - 1, "", track);
            }
            int advanced = WalkSteer.advance(body, path, index);
            if (advanced != index) {
                PathNode made = path.get(advanced - 1);
                // As PathExecutor: a climb that landed well above its ledge plans again from there.
                if (made.move() == PathNode.Move.ASCEND && sim.onGround && sim.y - made.y() > PathExecutor.HIGH_LANDING
                        && replans < PathExecutor.MAX_HIGH_LANDINGS) {
                    replans++;
                    List<PathNode> again = plan(world, stats, sim, last);
                    if (again != null && again.size() >= 2) {
                        path = again;
                        advanced = 1;
                        progress = new WalkSteer.Progress();
                    }
                }
            }
            index = advanced;
            if (index >= path.size()) {
                index = path.size() - 1; // walk onto the last node itself
            }
            if (path.get(index).move() == PathNode.Move.FLIGHT) {
                return new Result(false, t, "the path has a flight; SimWalk walks only", track);
            }
            WalkSteer.Step step = steer.steer(body, world, path, index, true);
            float turned = 0;
            if (step.distance() > 0.2) {
                turned = Math.clamp(Rotation.wrap(step.cameraYaw() - yaw), -TURN, TURN);
                yaw += turned;
            }
            if (OBSERVER != null) {
                OBSERVER.tick(path, index, step, steer, turned, sim.position());
            }
            if (step.jump() == WalkSteer.Jump.PRESS) {
                jumpHold = 2;
            } else if (step.jump() == WalkSteer.Jump.LET_GO_ON_GROUND && sim.onGround) {
                jumpHold = 0;
            }
            MoveSim.Keys keys = new MoveSim.Keys(step.forward(), step.back(), step.left(), step.right(), jumpHold > 0,
                    step.sneak(), step.sprint());
            if (jumpHold > 0) {
                jumpHold--;
            }
            sim.tick(keys, yaw);
            track.add(sim.position());
            if (TRACE) {
                System.out.printf(java.util.Locale.ROOT, "    t%d i%d %s pos %.2f %.2f %.2f v %.2f %.2f %s yaw %.0f head %.0f%s%s%s%s%s%s%s%n",
                        t, index, path.get(index).move(), sim.x, sim.y, sim.z, sim.vx, sim.vz, sim.onGround ? "G" : "A",
                        yaw, step.headingYaw(), step.forward() ? " W" : "", step.back() ? " S" : "", step.left() ? " A" : "",
                        step.right() ? " D" : "", jumpHold > 0 || step.jump() == WalkSteer.Jump.PRESS ? " JUMP" : "",
                        step.sneak() ? " SNEAK" : "", step.sprint() ? " SPRINT" : "");
                System.out.printf(java.util.Locale.ROOT, "        aim %.2f %.2f (%s) node %d,%d,%d%n",
                        steer.lastAim == null ? 0 : steer.lastAim.x, steer.lastAim == null ? 0 : steer.lastAim.z,
                        steer.lastBranch, path.get(index).x(), path.get(index).y(), path.get(index).z());
            }
            if (sim.position().distanceToSqr(anchor) > PathExecutor.PROGRESS_SQ) {
                anchor = sim.position();
                still = 0;
            } else if (++still > STUCK) {
                return new Result(false, t, "stuck near node " + index + " " + path.get(index), track);
            }
            PathNode target = path.get(index);
            if (progress.stalled(index, Math.hypot(target.center().x - sim.x, target.center().z - sim.z), STUCK * 2)) {
                return new Result(false, t, "not getting further along the path near node " + index + " " + target, track);
            }
            if (sim.y < Math.min(path.get(index - 1).y(), target.y()) - 4) {
                return new Result(false, t, "fell off the path near node " + index, track);
            }
        }
        return new Result(false, maxTicks, "out of time", track);
    }
}
