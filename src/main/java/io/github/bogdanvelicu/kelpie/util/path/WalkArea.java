package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * The blocks around a place, copied once, and how far everything in it is on foot. "Nearest" as the crow flies is the
 * floor below as often as the next room; a macro that picks what to go to needs the way there. The copy does not follow
 * later changes of the blocks.
 */
public final class WalkArea {
    private final BlockSnapshot snap;
    private final PathSettings settings;
    final BlockPos home;
    final double radius;

    WalkArea(BlockSnapshot snap, PathSettings settings, BlockPos home, double radius) {
        this.snap = snap;
        this.settings = settings;
        this.home = home;
        this.radius = radius;
    }

    /** Copies the blocks up to {@code radius} away from {@code home}. Client thread; null without a world. */
    public static WalkArea around(BlockPos home, double radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        int r = (int) Math.ceil(radius) + 2;
        BlockSnapshot snap = BlockSnapshot.capture(mc.level, home.getX() - r, home.getY() - r, home.getZ() - r,
                home.getX() + r, home.getY() + r, home.getZ() + r);
        PathSettings s = new PathSettings().allowWater(false);
        if (mc.player != null) {
            s.stepHeight(mc.player.maxUpStep());
            s.runSpeed(PathExecutor.sprintSpeed(mc.player)); // a jump costs a fast player more of a run
        }
        return new WalkArea(snap, s, home, radius);
    }

    /** {@link RoamPoints#find} in the background; empty points when it fails. */
    public CompletableFuture<RoamPoints> roamPoints() {
        // Not on the pathfinder's thread: the walks would wait for it.
        return CompletableFuture.supplyAsync(() -> RoamPoints.find(snap, home, radius, settings)).exceptionally(t -> {
            Kelpie.LOGGER.error("Finding points to roam failed", t);
            return RoamPoints.NONE;
        });
    }

    /** What is within {@code max} blocks of walking from the feet block {@code from}, in the background. */
    public CompletableFuture<Reach> reach(BlockPos from, double max) {
        return CompletableFuture.supplyAsync(() -> reachNow(from, max)).exceptionally(t -> {
            Kelpie.LOGGER.error("Measuring the ways around failed", t);
            return new Reach(new Long2DoubleOpenHashMap());
        });
    }

    Reach reachNow(BlockPos from, double max) {
        Long2DoubleOpenHashMap cost = new Long2DoubleOpenHashMap();
        Pathfinder.flood(new Pathfinder.Grid(snap, settings), from.getX(), from.getY(), from.getZ(), max, (x, y, z, c) -> {
            cost.put(BlockPos.asLong(x, y, z), c);
            return true;
        });
        return new Reach(cost);
    }

    /** Walking costs from one place, by feet block. */
    public static final class Reach {
        private final Long2DoubleOpenHashMap cost;

        Reach(Long2DoubleOpenHashMap cost) {
            this.cost = cost;
        }

        /**
         * The walking cost to right beside something standing at (x, y, z), or infinity when it is further than was
         * measured or there is no way. It may stand on a block the player cannot (its own spot, a slab, a hop in the air).
         */
        public double to(double x, double y, double z) {
            BlockPos at = BlockPos.containing(x, y, z);
            double best = Double.POSITIVE_INFINITY;
            for (int dy = -2; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long k = BlockPos.asLong(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                        if (cost.containsKey(k)) {
                            best = Math.min(best, cost.get(k) + Math.abs(dx) + Math.abs(dz));
                        }
                    }
                }
            }
            return best;
        }
    }
}
