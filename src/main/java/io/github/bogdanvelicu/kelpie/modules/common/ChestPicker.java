package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hypixel.ChestLock;
import io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Picks the locks of the {@link TreasureChests} for a module: looks at the spot the particles show until the next one
 * comes up, and walks around the chest first when the spot is out of sight or too far. Call {@link #tick} every client
 * tick; it is busy while there is a chest it can do something about. A chest that shows nothing new for
 * {@value #GIVE_UP_MS} ms, counted from when it was reached, is left alone.
 */
public final class ChestPicker {
    static final double REACH = 4.0;
    static final long GIVE_UP_MS = 15_000;
    static final long LOOK_AGAIN_MS = 1_000;
    /** A spot out of sight with no better place to stand is tried this long: the lock may count at a sharper angle. */
    static final long BLIND_MS = 3_000;
    static final long ASIDE_MS = 5_000;
    /** The spot has to be this far on the eyes' side of its face (blocks), else it is looked at along the wood. */
    static final double IN_FRONT = 0.25;

    private final Module owner;
    private ChestLock chest;
    private RotationRequest aim;
    private Vec3 aimedAt;
    private PathExecutor walk;
    private final Set<BlockPos> tried = new HashSet<>();
    /** What {@link #tried} is about: the lock and the side it is on. */
    private String round;
    /** When this chest was taken on, or the last walk around it ended (ms). */
    private long takenAt;
    /** When the spot was last in sight, or the lock changed (ms). */
    private long blindSince;
    /** No place to pick from was found: not searched again before this (ms). */
    private long lookAgainAt;
    private final Set<BlockPos> givenUp = new HashSet<>();
    /** Chests there is no way to, left for the others until a time (ms); {@code round} is what was tried. */
    private record Aside(String round, long until) {
    }

    private final Map<BlockPos, Aside> aside = new HashMap<>();

    public ChestPicker(Module owner) {
        this.owner = owner;
    }

    /** The chest being picked, or null. */
    public ChestLock chest() {
        return chest;
    }

    /** Whether it is walking to a better place. */
    public boolean walking() {
        return walk != null;
    }

    /** One tick; true while it is busy with a chest (it then holds the camera, and may walk). */
    public boolean tick(boolean mayWalk, float turnSpeed) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.level() == null) {
            return false;
        }
        long now = Clock.now();
        List<ChestLock> all = TreasureChests.all();
        if (chest == null || !all.contains(chest)) {
            stop();
            aside.keySet().removeIf(g -> all.stream().noneMatch(c -> c.pos.equals(g)));
            chest = all.stream().filter(c -> free(c, now)).filter(c -> distance(p, c) <= 16)
                    .min(Comparator.comparingDouble(c -> distance(p, c))).orElse(null);
            if (chest == null) {
                givenUp.removeIf(g -> all.stream().noneMatch(c -> c.pos.equals(g)));
                return false;
            }
            takenAt = now;
        }
        String r = round(chest);
        if (!r.equals(round)) {
            // Another lock, or it shows on another side: every place is worth a walk again, also from halfway to one.
            round = r;
            tried.clear();
            lookAgainAt = 0;
            Aside before = aside.get(chest.pos);
            blindSince = before != null && before.round.equals(r) ? now - BLIND_MS - 1 : now; // tried in vain already
            endWalk(now);
        }
        if (Math.min(chest.idle(now), now - takenAt) > GIVE_UP_MS && walk == null) {
            DebugLog.log("chest", "leaving the chest at " + chest.pos.toShortString() + ": nothing new for "
                    + GIVE_UP_MS / 1000 + " s, " + chest.picked() + " locks picked");
            givenUp.add(chest.pos);
            stop();
            return false;
        }
        Vec3 look = chest.spot() != null ? chest.spot() : Vec3.atCenterOf(chest.pos);
        boolean inView = inView(p.level(), p.getEyePosition(), chest);
        if (walk != null && (walk.isDone() || inView)) {
            endWalk(now);
        }
        if (walk == null && mayWalk && !inView && now >= lookAgainAt && !startWalk(p)) {
            lookAgainAt = now + LOOK_AGAIN_MS;
        }
        if (inView || walk != null) {
            blindSince = now;
        }
        if (walk == null && (p.getEyePosition().distanceTo(look) > REACH + 1 || now - blindSince > BLIND_MS)) {
            // Too far or hidden, and no way to it: the camera and the pickaxe stay the player's, and its time does not run.
            takenAt = now;
            if (all.stream().anyMatch(c -> c != chest && free(c, now) && distance(p, c) <= 16)) {
                aside.put(chest.pos, new Aside(r, now + ASIDE_MS)); // the others first
                stop();
            } else if (aim != null) {
                aim.cancel();
                aim = null;
            }
            return false;
        }
        // The pickaxe in the player's hand would go on mining, now at whatever the camera turns past.
        InputManager.suppress(owner, InputKey.ATTACK, 2);
        if (walk != null) {
            return true;
        }
        if (aim == null || !aim.isActive() || aimedAt == null || aimedAt.distanceTo(look) > 0.02) {
            aimedAt = look;
            aim = RotationManager.request(owner, RotationTarget.point(look), RotationManager.PRIORITY_AIM, turnSpeed);
        }
        return true;
    }

    /** Changes with every lock and with the side it shows on. */
    static String round(ChestLock c) {
        int[] side = c.side();
        return c.picked() + "/" + c.restarts() + (side == null ? "" : " " + side[0] + "," + side[1]);
    }

    private void endWalk(long now) {
        if (walk != null) {
            walk.cancel();
            walk = null;
            takenAt = now;
        }
    }

    /** Whether the chest may be taken on now. */
    private boolean free(ChestLock c, long now) {
        Aside a = aside.get(c.pos);
        return !givenUp.contains(c.pos) && (a == null || now >= a.until);
    }

    private static double distance(LocalPlayer p, ChestLock c) {
        return p.position().distanceTo(Vec3.atCenterOf(c.pos));
    }

    /** Whether the chest's spot (or, before there is one, the chest) can be looked at from {@code eye}. */
    static boolean inView(BlockGetter level, Vec3 eye, ChestLock c) {
        int[] side = c.side();
        if (side == null) {
            return Engage.visiblePoint(level, eye, new AABB(c.pos).inflate(0.01), REACH) != null;
        }
        double front = (eye.x - c.spot().x) * side[0] + (eye.z - c.spot().z) * side[1];
        return front >= IN_FRONT && Engage.visiblePoint(level, eye, target(c), REACH) != null;
    }

    /** A speck just off the wood in front of the spot: a ray to it meets no block outline, the chest's own included. */
    static AABB target(ChestLock c) {
        int[] side = c.side();
        double x = side[0] == 0 ? c.spot().x : c.pos.getX() + 0.5 + side[0] * 0.46;
        double z = side[1] == 0 ? c.spot().z : c.pos.getZ() + 0.5 + side[1] * 0.46;
        double y = c.spot().y;
        return new AABB(x - 0.005, y - 0.005, z - 0.005, x + 0.005, y + 0.005, z + 0.005);
    }

    /** Feet blocks to pick from, nearest first. */
    static List<BlockPos> stands(BlockGetter level, ChestLock c, Set<BlockPos> exclude, BlockPos from) {
        int[] side = c.side();
        AABB box = side == null ? new AABB(c.pos).inflate(0.01) : target(c);
        return Engage.standSpots(level, box, REACH - 0.4, exclude, from).stream()
                .filter(s -> inView(level, new Vec3(s.getX() + 0.5, s.getY() + 1.62, s.getZ() + 0.5), c)).toList();
    }

    private boolean startWalk(LocalPlayer p) {
        List<BlockPos> spots = stands(p.level(), chest, tried, p.blockPosition());
        if (spots.isEmpty()) {
            return false;
        }
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        DebugLog.log("chest", "walking to where the lock at " + chest.pos.toShortString() + " is in sight");
        tried.addAll(spots); // each round of spots once: a chest walled in is picked from where it can be
        walk = PathExecutor.walkTo(owner, Goal.oneOf(spots)).maxRepaths(2);
        return true;
    }

    /** Lets go of the camera and the walk. */
    public void stop() {
        if (walk != null) {
            walk.cancel();
            walk = null;
        }
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        aimedAt = null;
        chest = null;
        round = null;
        tried.clear();
    }

    /** {@link #stop}, and chests that were left alone get another try. */
    public void reset() {
        stop();
        givenUp.clear();
        aside.clear();
    }
}
