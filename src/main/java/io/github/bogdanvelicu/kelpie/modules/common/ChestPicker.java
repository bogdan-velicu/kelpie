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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Picks the locks of the {@link TreasureChests} for a module: looks at the spot the particles show until the next one
 * comes up, and walks around the chest first when the spot is out of sight or too far. Call {@link #tick} every client
 * tick; it is busy while there is a chest it can do something about. A chest that shows nothing new for
 * {@value #GIVE_UP_MS} ms is left alone.
 */
public final class ChestPicker {
    static final double REACH = 4.0;
    static final long GIVE_UP_MS = 15_000;
    /** The spot has to be this far on the eyes' side of its face (blocks), else it is looked at along the wood. */
    static final double IN_FRONT = 0.25;

    private final Module owner;
    private ChestLock chest;
    private RotationRequest aim;
    private Vec3 aimedAt;
    private PathExecutor walk;
    private final Set<BlockPos> tried = new HashSet<>();
    private final Set<BlockPos> givenUp = new HashSet<>();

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
            chest = all.stream().filter(c -> !givenUp.contains(c.pos)).filter(c -> distance(p, c) <= 16)
                    .min(Comparator.comparingDouble(c -> distance(p, c))).orElse(null);
            if (chest == null) {
                givenUp.removeIf(g -> all.stream().noneMatch(c -> c.pos.equals(g)));
                return false;
            }
        }
        if (chest.idle(now) > GIVE_UP_MS && walk == null) {
            DebugLog.log("chest", "leaving the chest at " + chest.pos.toShortString() + ": nothing new for "
                    + GIVE_UP_MS / 1000 + " s, " + chest.picked() + " locks picked");
            givenUp.add(chest.pos);
            stop();
            return false;
        }
        // The pickaxe in the player's hand would go on mining, now at whatever the camera turns past.
        InputManager.suppress(owner, InputKey.ATTACK, 2);
        Vec3 look = chest.spot() != null ? chest.spot() : Vec3.atCenterOf(chest.pos);
        if (walk != null) {
            if (!walk.isDone() && !inView(p.level(), p.getEyePosition(), chest)) {
                return true;
            }
            walk.cancel();
            walk = null;
        }
        if (mayWalk && !inView(p.level(), p.getEyePosition(), chest) && startWalk(p)) {
            return true;
        }
        if (aim == null || !aim.isActive() || aimedAt == null || aimedAt.distanceTo(look) > 0.02) {
            aimedAt = look;
            aim = RotationManager.request(owner, RotationTarget.point(look), RotationManager.PRIORITY_AIM, turnSpeed);
        }
        return true;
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
        tried.clear();
    }
}
