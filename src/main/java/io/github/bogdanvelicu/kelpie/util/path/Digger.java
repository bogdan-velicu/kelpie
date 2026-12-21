package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Clears the way of a {@link PathExecutor} whose path leads through stone ({@link PathSettings#dig}). The path only says
 * where to stand; which blocks are in the way is read from the world every tick, so it does not matter who removed
 * them or whether they came back. Digging starts as soon as a block in the way is in reach; the player walks up to it
 * meanwhile and looks at it once there.
 */
final class Digger {
    /** Steps dug ahead of the first one that is blocked. */
    static final int AHEAD = 3;
    /** Path nodes looked at for blocks in the way. */
    static final int LOOK = 12;
    static final double REACH = 4.4;
    /** A block that is still there after this many ticks of digging does not break. */
    static final int TOO_LONG = 100;
    static final float TURN = 18f;
    private static final double[][] POINTS = {{0.5, 0.5, 0.5}, {0.5, 0.85, 0.5}, {0.5, 0.15, 0.5}, {0.15, 0.5, 0.5},
            {0.85, 0.5, 0.5}, {0.5, 0.5, 0.15}, {0.5, 0.5, 0.85}};

    private final DigRule rule;
    private BlockPos target;
    private int spent;

    Digger(DigRule rule) {
        this.rule = rule;
    }

    /** The blocks a player's body passes stepping from {@code a} to {@code b}, top first; none for longer strides. */
    static List<BlockPos> cells(PathNode a, PathNode b) {
        int dy = b.y() - a.y();
        if (Math.abs(b.x() - a.x()) + Math.abs(b.z() - a.z()) != 1 || Math.abs(dy) > 1) {
            return List.of();
        }
        List<BlockPos> out = new ArrayList<>(3);
        if (dy == 1) {
            out.add(new BlockPos(a.x(), a.y() + 2, a.z())); // the head goes up before the body goes over
        } else if (dy == -1) {
            out.add(b.pos().above(2));
        }
        out.add(b.pos().above());
        out.add(b.pos());
        return out;
    }

    /** The first node from {@code index} on that cannot be stepped to before something is dug, or the path's size. */
    static int end(BlockGetter level, DigRule rule, List<PathNode> path, int index) {
        for (int j = Math.max(1, index); j < Math.min(path.size(), index + LOOK); j++) {
            for (BlockPos c : cells(path.get(j - 1), path.get(j))) {
                if (rule.kind(level.getBlockState(c))) {
                    return j;
                }
            }
        }
        return path.size();
    }

    /**
     * The first of the next nodes whose floor is gone, or -1. A drill breaks blocks around the one it hits, also the
     * ones the path was going to stand on; without this the player jumps for a ledge that is no longer there.
     */
    static int undercut(BlockGetter level, List<PathNode> path, int index) {
        for (int j = Math.max(1, index); j < Math.min(path.size(), index + LOOK); j++) {
            PathNode n = path.get(j);
            if (n.move() != PathNode.Move.FLIGHT && noFloor(level.getBlockState(n.pos().below()))
                    && !BlockClass.has(BlockClass.of(level.getBlockState(n.pos())), BlockClass.WATER)) {
                return j;
            }
        }
        return -1;
    }

    /** Air, or lava that ran in. */
    private static boolean noFloor(BlockState state) {
        return state.isAir() || BlockClass.has(BlockClass.of(state), BlockClass.LAVA);
    }

    /** Where a way around the gap at {@code path[gap]} may join the path again; empty when it ends before. */
    static List<BlockPos> rejoin(BlockGetter level, List<PathNode> path, int gap) {
        List<BlockPos> out = new ArrayList<>();
        for (int j = gap + 1; j < Math.min(path.size(), gap + 1 + LOOK); j++) {
            if (path.get(j).move() != PathNode.Move.FLIGHT && !noFloor(level.getBlockState(path.get(j).pos().below()))) {
                out.add(path.get(j).pos());
            }
        }
        return out;
    }

    /** {@code way}, then what is left of {@code path} after the node {@code way} ends at. */
    static List<PathNode> join(List<PathNode> way, List<PathNode> path) {
        BlockPos at = way.getLast().pos();
        List<PathNode> out = new ArrayList<>(way);
        for (int j = path.size() - 1; j >= 0; j--) {
            if (path.get(j).pos().equals(at)) {
                out.addAll(path.subList(j + 1, path.size()));
                break;
            }
        }
        return out;
    }

    /**
     * One tick of digging at the step to {@code path[end]} and those after it. {@code waiting}: the player stands in
     * front of it. False when a block in the way does not break: the path is no good.
     */
    boolean tick(Object owner, LocalPlayer p, List<PathNode> path, int end, boolean waiting) {
        settle(p.level());
        List<BlockPos> left = new ArrayList<>();
        for (int j = end; j < Math.min(path.size(), end + AHEAD); j++) {
            for (BlockPos c : cells(path.get(j - 1), path.get(j))) {
                if (rule.kind(p.level().getBlockState(c)) && !left.contains(c)) {
                    if (rule.refused(c)) {
                        stop(owner);
                        return false;
                    }
                    left.add(c);
                }
            }
        }
        Vec3 eye = p.getEyePosition();
        BlockPos next = null;
        Vec3 at = target != null && left.contains(target) ? visible(p.level(), eye, target) : null;
        if (at != null) {
            next = target;
        }
        for (int i = 0; i < left.size() && next == null; i++) {
            at = visible(p.level(), eye, left.get(i));
            next = at == null ? null : left.get(i);
        }
        if (next == null) {
            InputManager.release(owner, InputKey.ATTACK);
            if (waiting && ++spent > TOO_LONG && !left.isEmpty()) {
                rule.refuse(left.getFirst(), 0);
                goAround(left.getFirst(), "out of sight");
                return false;
            }
            return true;
        }
        if (!next.equals(target)) {
            target = next;
            spent = 0;
        } else if (++spent > TOO_LONG) {
            rule.failed(target);
            goAround(target, "it does not break");
            stop(owner);
            return false;
        }
        rule.digging = target;
        int slot = rule.toolSlot();
        if (slot >= 0 && slot != InputManager.selectedHotbar()) {
            InputManager.selectHotbar(slot);
        }
        RotationManager.request(owner, RotationTarget.point(at), RotationManager.PRIORITY_NORMAL, TURN)
                .easing(RotationRequest.Easing.SMOOTH);
        HitResult hit = Raycast.current();
        InputManager.set(owner, InputKey.ATTACK, hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK
                && left.contains(b.getBlockPos()));
        return true;
    }

    /** Notes what became of the blocks dug; also to be called every tick when nothing is left to dig. */
    void settle(BlockGetter level) {
        rule.check(level, Clock.now());
        if (target != null && !rule.kind(level.getBlockState(target))) {
            rule.broke(target, Clock.now());
            target = null;
            spent = 0;
        }
    }

    private void goAround(BlockPos pos, String why) {
        DebugLog.log("path", "digging around " + pos.toShortString() + ": " + why);
        target = null;
        spent = 0;
    }

    static void stop(Object owner) {
        InputManager.release(owner, InputKey.ATTACK);
    }

    /** A point of the block a ray from {@code eye} meets first, or null (hidden or out of reach). */
    static Vec3 visible(BlockGetter level, Vec3 eye, BlockPos pos) {
        for (double[] d : POINTS) {
            Vec3 to = new Vec3(pos.getX() + d[0], pos.getY() + d[1], pos.getZ() + d[2]);
            BlockHitResult hit = level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)
                    && hit.getLocation().distanceTo(eye) <= REACH) {
                return to;
            }
        }
        return null;
    }
}
