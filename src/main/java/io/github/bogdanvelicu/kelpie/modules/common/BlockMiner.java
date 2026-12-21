package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import io.github.bogdanvelicu.kelpie.util.world.BreakProgress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;

/**
 * The block-mining core the mining macros share: among the target blocks
 * in reach, pick the one with the highest rank (ties: the smallest turn from the current view), find a
 * point on it the crosshair can actually reach, turn to it and hold attack until the block changes, then
 * pick the next one.
 *
 * <p>A block whose crack stops growing (see {@link BreakProgress}) for {@link #STALL_MS}, or whose crack starts over
 * while it stays, is stalled: the server is not breaking it. The first stall lets go of attack for
 * {@link #STALL_RELEASE} ticks and clicks afresh; a second one skips the block. A block that does not break within
 * {@link #BREAK_TIMEOUT} ticks, or that cannot be seen from here, is skipped for {@link #SKIP_MS}. Turns go at
 * {@link #speed} degrees a tick.
 */
public final class BlockMiner {
    static final int BREAK_TIMEOUT = 120;
    /** No crack stage gained for this long while attacking means the block is not breaking (ms). */
    static final long STALL_MS = 1_000;
    /** Ticks attack is let go after the first stall, before the fresh click. */
    static final int STALL_RELEASE = 10;
    static final long SKIP_MS = 10_000;
    /** At most this many nearest candidates are ray-tested per pick. */
    static final int MAX_TESTS = 48;
    /** Degrees of extra turn a block "costs" per unit of {@link MiningHeat} around it, with spread on. */
    static final float SPREAD_DEGREES = 30f;
    /** A target in a spot broken within this long gets a fresh attack press. */
    static final long REPRESS_WINDOW_MS = 120_000;
    private BlockPos pressedOn;

    private final Object owner;
    private BlockScanner.Scan scan;
    /** Optional local candidate source used instead of a world scan (tunnels: every solid block). */
    private java.util.function.Function<Double, Iterable<BlockPos>> source;
    private Predicate<BlockState> matcher = s -> false;
    private ToIntBiFunction<BlockPos, BlockState> rank = (p, s) -> 0;
    /** Among equal ranks, prefer blocks away from fresh holes ({@link MiningHeat}). */
    private boolean spread;
    /** Blocks broken lately (time), to notice a new target appearing in the same spot. */
    private final Map<BlockPos, Long> brokenAt = new HashMap<>();
    /** Ticks left with attack let go, so the game starts breaking afresh (see {@link #tick}). */
    private int repress;
    private Predicate<BlockPos> filter = p -> true;
    private Consumer<BlockPos> onBroken = p -> {
    };

    public double reach = 4.5;
    public float speed = 18f;
    public boolean sneak;
    int targetColor = 0xFF55FF55;
    boolean render = true;

    private BlockPos target;
    private BlockState targetState;
    private Vec3 aimPoint;
    private Vec3 aimedAt;
    private RotationRequest aim;
    private int ticksOnTarget;
    /** When attack started landing on the target (ms; 0: not yet), and its stalls so far. */
    private long attackingSince;
    private int stalls;
    private int resetsSeen;
    private final Map<BlockPos, Long> skipped = new HashMap<>();
    /** Blocks broken since {@link #start}. */
    public int broken;
    /** A reason line when the last pick found nothing usable (HUD/debug). */
    public String idleReason = "";

    public BlockMiner(Object owner) {
        this.owner = owner;
    }

    public BlockMiner targets(Predicate<BlockState> matcher, ToIntFunction<BlockState> rank) {
        return targetsAt(matcher, rank == null ? null : (p, s) -> rank.applyAsInt(s));
    }

    /** Like {@link #targets} with a rank that also sees the position (anchor priorities). */
    public BlockMiner targetsAt(Predicate<BlockState> matcher, ToIntBiFunction<BlockPos, BlockState> rank) {
        this.matcher = matcher;
        this.rank = rank == null ? (p, s) -> 0 : rank;
        if (scan != null) {
            scan.close();
            scan = BlockScanner.register(owner, matcher);
        }
        target = null;
        return this;
    }

    /** Candidates come from {@code source} (radius → positions) instead of a world scan. */
    public BlockMiner localSource(java.util.function.Function<Double, Iterable<BlockPos>> source) {
        this.source = source;
        return this;
    }

    public BlockMiner filter(Predicate<BlockPos> filter) {
        this.filter = filter == null ? p -> true : filter;
        return this;
    }

    /** Among equally ranked blocks, take the ones away from recent mining first (see {@link MiningHeat}). */
    public BlockMiner spread(boolean v) {
        spread = v;
        return this;
    }

    public BlockMiner onBroken(Consumer<BlockPos> c) {
        this.onBroken = c == null ? p -> {
        } : c;
        return this;
    }

    public void start() {
        stop();
        broken = 0;
        skipped.clear();
        brokenAt.clear();
        pressedOn = null;
        repress = 0;
        if (source == null) {
            scan = BlockScanner.register(owner, matcher);
        }
    }

    /** Lets go of attack/sneak and the aim; the scan stays (cheap) until {@link #close}. */
    public void stop() {
        target = null;
        aimPoint = null;
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        InputManager.release(owner, InputKey.ATTACK);
        InputManager.release(owner, InputKey.SNEAK);
    }

    public void close() {
        stop();
        if (scan != null) {
            scan.close();
            scan = null;
        }
    }

    public BlockPos target() {
        return target;
    }

    boolean isTarget(BlockState s) {
        return matcher.test(s);
    }

    public BlockScanner.Scan scan() {
        return scan;
    }

    /** Target blocks within {@code radius} (nearest first), excluding skipped ones. */
    public List<BlockPos> candidates(double radius) {
        List<BlockPos> out = new ArrayList<>();
        if (scan == null && source == null) {
            return out;
        }
        long now = Clock.now();
        skipped.values().removeIf(t -> now - t > SKIP_MS);
        if (source != null) {
            var level = Minecraft.getInstance().level;
            for (BlockPos p : source.apply(radius)) {
                if (!skipped.containsKey(p) && filter.test(p) && level != null && matcher.test(level.getBlockState(p))) {
                    out.add(p.immutable());
                }
            }
            return out;
        }
        for (BlockPos p : scan.within(radius)) {
            if (!skipped.containsKey(p) && filter.test(p)) {
                out.add(p);
            }
        }
        return out;
    }

    public void skip(BlockPos p) {
        skipped.put(p.immutable(), Clock.now());
    }

    /**
     * One tick: keeps mining the current block or picks the next one. Returns true while something in
     * reach is being mined, false when nothing minable is in reach (attack released).
     */
    public boolean tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || (scan == null && source == null)) {
            return false;
        }
        if (target != null) {
            BlockState now = mc.level.getBlockState(target);
            if (now != targetState) {
                BlockPos done = target;
                broken++;
                target = null;
                MiningHeat.record(done);
                brokenAt.put(done, Clock.now());
                pressedOn = null;
                onBroken.accept(done);
                if (matcher.test(now) && filter.test(done)) {
                    // A tier change in place (e.g. a gemstone or ore that turns into its next state): keep going.
                    select(done, now);
                }
            } else if (++ticksOnTarget > BREAK_TIMEOUT) {
                skip(target);
                DebugLog.log("mining", "gave up on " + target.toShortString() + " after " + BREAK_TIMEOUT + " ticks");
                target = null;
            } else if (stalled()) {
                if (++stalls >= 2) {
                    DebugLog.log("mining", "crack stalled again on " + target.toShortString() + ", mining another block");
                    skip(target);
                    target = null;
                } else {
                    DebugLog.log("mining", "crack stalled on " + target.toShortString() + ", letting go and clicking again");
                    repress = STALL_RELEASE;
                    attackingSince = 0;
                    BreakProgress.forget(target);
                }
            }
        }
        if (target == null && !pick(p)) {
            InputManager.release(owner, InputKey.ATTACK);
            if (aim != null) {
                aim.cancel();
                aim = null;
            }
            return false;
        }
        InputManager.set(owner, InputKey.SNEAK, sneak);
        // Ore that grows back in a spot just broken (titanium replacing mithril, a tier change in place): the game
        // still has that spot as its breaking target, and holding attack on it only advances its own progress; it
        // tells the server to start breaking only on a fresh click. Let go for a moment and click again, like a
        // player would.
        if (target != null && target != pressedOn) {
            Long t = brokenAt.get(target);
            if (t != null && Clock.now() - t < REPRESS_WINDOW_MS) {
                repress = 2;
            }
            pressedOn = target;
        }
        if (brokenAt.size() > 64) {
            long now = Clock.now();
            brokenAt.values().removeIf(t -> now - t > REPRESS_WINDOW_MS);
        }
        if (aim == null || !aim.isActive() || aimPoint != aimedAt) {
            aimedAt = aimPoint;
            aim = RotationManager.request(owner, RotationTarget.point(aimPoint), RotationManager.PRIORITY_NORMAL, speed);
        }
        boolean onIt = Raycast.isLookingAt(target);
        if (repress > 0 && startedAfresh()) {
            repress = 0; // the game already started breaking the new block by itself: no re-click needed
        }
        if (repress > 0) {
            if (repress > 1 || onIt) {
                repress--;
            }
            if (repress == 0) {
                // The press that makes the game start breaking anew: a click with the key held in the same tick.
                // After an abort the game never restarts a block it still remembers just because attack is held;
                // only a click starts it, and a click on a tick the key is up is aborted again within that tick.
                InputManager.click(owner, InputKey.ATTACK);
                InputManager.set(owner, InputKey.ATTACK, true);
                attackingSince = Clock.now();
            } else {
                InputManager.release(owner, InputKey.ATTACK);
            }
        } else {
            InputManager.set(owner, InputKey.ATTACK, onIt);
            if (onIt && attackingSince == 0) {
                attackingSince = Clock.now();
            }
        }
        if (!onIt && ticksOnTarget > 20 && aim.isOnTarget(1.5f)) {
            // Settled on the point but something else is under the crosshair: look for another point.
            Vec3 other = aimPointFor(p, target);
            if (other == null) {
                skip(target);
                target = null;
            } else if (other.distanceTo(aimPoint) > 0.05) {
                aimPoint = other;
            } else {
                skip(target);
                target = null;
            }
        }
        if (render && target != null) {
            Render3D.blockBox(target, targetColor, Render3D.withAlpha(targetColor, 50), true);
        }
        return true;
    }

    /**
     * Whether the game is breaking the target and told the server so after the block last broke there. Then the
     * re-click for ore that grew back in place is not needed (it would only abort that start and start again). On
     * Hypixel the client never breaks the block itself, keeps "breaking" the old one and sends no start: re-click.
     */
    private boolean startedAfresh() {
        Long broke = brokenAt.get(target);
        net.minecraft.client.multiplayer.MultiPlayerGameMode gm = Minecraft.getInstance().gameMode;
        return broke != null && gm != null && gm.isDestroying()
                && io.github.bogdanvelicu.kelpie.util.client.MiningTrace.startedSince(target, broke);
    }

    private void select(BlockPos pos, BlockState state) {
        Vec3 pt = aimPointFor(Minecraft.getInstance().player, pos);
        if (pt == null) {
            return;
        }
        target = pos.immutable();
        targetState = state;
        aimPoint = pt;
        newTarget();
    }

    private void newTarget() {
        ticksOnTarget = 0;
        attackingSince = 0;
        stalls = 0;
        BreakProgress.forget(target);
        resetsSeen = 0;
    }

    /**
     * Whether the target is not breaking although attack has been landing on it: no crack stage gained for
     * {@link #STALL_MS}, or the crack started over without the block changing. Only while attack is held on it.
     */
    private boolean stalled() {
        if (attackingSince == 0 || repress > 0) {
            return false;
        }
        long now = Clock.now();
        BreakProgress.Crack c = BreakProgress.at(target);
        if (c != null && c.resets > resetsSeen) {
            resetsSeen = c.resets;
            return true;
        }
        long since = Math.max(attackingSince, c == null ? 0 : c.advancedAt);
        return now - since > STALL_MS;
    }

    /** Picks the best block in reach; false when there is none. */
    private boolean pick(LocalPlayer p) {
        Minecraft mc = Minecraft.getInstance();
        List<BlockPos> cands = candidates(reach + 1.0);
        if (cands.isEmpty()) {
            idleReason = "nothing in reach";
            return false;
        }
        Rotation view = Rotation.player();
        long now = Clock.now();
        BlockPos best = null;
        Vec3 bestPt = null;
        int bestRank = Integer.MIN_VALUE;
        float bestTurn = Float.MAX_VALUE;
        int tested = 0;
        for (BlockPos c : cands) {
            if (tested++ >= MAX_TESTS) {
                break;
            }
            BlockState s = mc.level.getBlockState(c);
            int r = rank.applyAsInt(c, s);
            if (r < bestRank) {
                continue;
            }
            Vec3 pt = aimPointFor(p, c);
            if (pt == null) {
                continue;
            }
            float turn = view.distanceTo(Rotation.toward(pt));
            if (spread) {
                turn += SPREAD_DEGREES * (float) MiningHeat.heat(c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5, 1.8, now);
            }
            if (r > bestRank || turn < bestTurn) {
                best = c;
                bestPt = pt;
                bestRank = r;
                bestTurn = turn;
            }
        }
        if (best == null) {
            idleReason = "not visible";
            return false;
        }
        target = best.immutable();
        targetState = mc.level.getBlockState(best);
        aimPoint = bestPt;
        newTarget();
        return true;
    }

    /**
     * A point on the block the crosshair can reach from here: the shape centre, then the centres of its
     * faces, then points inset on each face; the one needing the smallest turn wins. Null when none.
     */
    public Vec3 aimPointFor(LocalPlayer p, BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        BlockState s = mc.level.getBlockState(pos);
        VoxelShape shape = s.getShape(mc.level, pos);
        AABB box = shape.isEmpty() ? new AABB(0, 0, 0, 1, 1, 1) : shape.bounds();
        box = box.move(pos.getX(), pos.getY(), pos.getZ());
        Vec3 eye = p.getEyePosition();
        Vec3 c = box.getCenter();
        if (eye.distanceTo(c) > reach + 0.9) {
            return null;
        }
        Rotation view = Rotation.player();
        Vec3 best = null;
        float bestTurn = Float.MAX_VALUE;
        for (Vec3 pt : samplePoints(box)) {
            if (eye.distanceTo(pt) > reach) {
                continue;
            }
            Rotation r = Rotation.toward(pt);
            if (!Raycast.wouldHit(r, pos, reach + 0.25)) {
                continue;
            }
            float turn = view.distanceTo(r);
            if (turn < bestTurn) {
                best = pt;
                bestTurn = turn;
            }
            if (pt == c && best != null) {
                return best; // the centre is visible: use it
            }
        }
        return best;
    }

    private static List<Vec3> samplePoints(AABB b) {
        List<Vec3> pts = new ArrayList<>();
        Vec3 c = b.getCenter();
        pts.add(c);
        double ex = b.getXsize() * 0.49;
        double ey = b.getYsize() * 0.49;
        double ez = b.getZsize() * 0.49;
        double[][] faces = {{ex, 0, 0}, {-ex, 0, 0}, {0, ey, 0}, {0, -ey, 0}, {0, 0, ez}, {0, 0, -ez}};
        for (double[] f : faces) {
            pts.add(c.add(f[0], f[1], f[2]));
        }
        double ix = b.getXsize() * 0.3;
        double iy = b.getYsize() * 0.3;
        double iz = b.getZsize() * 0.3;
        for (double[] f : faces) {
            Vec3 fc = c.add(f[0], f[1], f[2]);
            if (f[0] != 0) {
                pts.add(fc.add(0, iy, iz));
                pts.add(fc.add(0, iy, -iz));
                pts.add(fc.add(0, -iy, iz));
                pts.add(fc.add(0, -iy, -iz));
            } else if (f[1] != 0) {
                pts.add(fc.add(ix, 0, iz));
                pts.add(fc.add(ix, 0, -iz));
                pts.add(fc.add(-ix, 0, iz));
                pts.add(fc.add(-ix, 0, -iz));
            } else {
                pts.add(fc.add(ix, iy, 0));
                pts.add(fc.add(ix, -iy, 0));
                pts.add(fc.add(-ix, iy, 0));
                pts.add(fc.add(-ix, -iy, 0));
            }
        }
        return pts;
    }
}
