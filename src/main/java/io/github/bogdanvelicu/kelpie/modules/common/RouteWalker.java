package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Walks a saved route's waypoints with the A* walker (shared by the mining macros): one waypoint at a
 * time, each reached within {@link #TOLERANCE} blocks. Waypoints the walker cannot reach are skipped after
 * its own re-path budget runs out.
 */
public final class RouteWalker {
    static final double TOLERANCE = 0.8;

    public enum Status { WALKING, ARRIVED, FAILED }

    private final Object owner;
    private final List<BlockPos> waypoints;
    private int index;
    private PathExecutor walker;
    private String failure = "";
    private int lastRadius;
    private PathSettings settings;
    /** Where the leg under way ends: the waypoint, or the block beside it when nothing holds a player there. */
    private BlockPos stand;

    public RouteWalker(Object owner, List<BlockPos> waypoints, int startIndex) {
        this.owner = owner;
        this.waypoints = waypoints;
        this.index = Math.max(0, Math.min(startIndex, waypoints.size() - 1));
    }

    /** The index of the waypoint nearest to the player (where a looping route is joined). */
    public static int nearestIndex(List<BlockPos> wps) {
        var p = Minecraft.getInstance().player;
        if (p == null || wps.isEmpty()) {
            return 0;
        }
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < wps.size(); i++) {
            double d = p.blockPosition().distSqr(wps.get(i));
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    public int index() {
        return index;
    }

    public BlockPos current() {
        return waypoints.isEmpty() ? null : waypoints.get(index);
    }

    public String failure() {
        return failure;
    }

    /** Lets the last waypoint count as reached anywhere within {@code r} blocks (e.g. "next to the NPC"). */
    public RouteWalker lastRadius(int r) {
        lastRadius = Math.max(0, r);
        return this;
    }

    /** Movement rules for each leg (e.g. teleport shortcuts); null = defaults. */
    public RouteWalker settings(PathSettings s) {
        settings = s;
        return this;
    }

    private int radius() {
        return index == waypoints.size() - 1 ? lastRadius : 0;
    }

    /** Goes on to waypoint {@code i} (wrapped). */
    public void go(int i) {
        cancel();
        index = Math.floorMod(i, Math.max(1, waypoints.size()));
    }

    public void cancel() {
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
    }

    boolean at(BlockPos w) {
        var p = Minecraft.getInstance().player;
        return p != null && w != null
                && p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(w)) <= TOLERANCE + 0.4 + radius();
    }

    /** Where to stand for {@code w}; {@code w} itself while its chunk is not loaded. */
    private static BlockPos footing(BlockPos w) {
        var level = Minecraft.getInstance().level;
        return level == null || level.getChunkSource().getChunkNow(w.getX() >> 4, w.getZ() >> 4) == null ? w
                : Footing.near(level, w);
    }

    /** One tick toward the current waypoint. */
    public Status tick() {
        if (current() == null) {
            failure = "empty route";
            return Status.FAILED;
        }
        if (walker == null) {
            stand = footing(current());
        }
        BlockPos w = stand;
        if (walker == null) {
            if (at(w)) {
                return Status.ARRIVED;
            }
            walker = PathExecutor.walkTo(owner, Goal.near(w, radius()), settings).arriveTolerance(TOLERANCE);
        }
        var p = Minecraft.getInstance().player;
        if (at(w) && p.onGround()) { // near enough to go on from: no need to step onto the very block
            walker.cancel();
            walker = null;
            return Status.ARRIVED;
        }
        if (walker.isDone()) {
            PathExecutor done = walker;
            walker = null;
            if (done.hasArrived() || at(w)) {
                return Status.ARRIVED;
            }
            if (!footing(current()).equals(stand)) {
                return Status.WALKING; // the waypoint's chunk has loaded since: now it is known where to stand
            }
            failure = done.failure();
            return Status.FAILED;
        }
        return Status.WALKING;
    }
}
