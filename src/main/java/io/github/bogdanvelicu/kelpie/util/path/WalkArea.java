package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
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
        return new WalkArea(snap, asNow(s), home, radius);
    }

    /**
     * The same area with what has been loaded since it was copied, or null when that is nothing: at the start the far side
     * is often not there yet. What is no longer loaded stays as it was. Client thread.
     */
    public WalkArea grown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !snap.lacksLoaded(mc.level)) {
            return null;
        }
        WalkArea now = around(home, radius);
        if (now != null) {
            now.snap.fillFrom(snap);
        }
        return now;
    }

    /** {@code s} with how the player moves now: how high they step and jump, and what a jump costs of a run at their speed. */
    private static PathSettings asNow(PathSettings s) {
        var p = Minecraft.getInstance().player;
        return p == null ? s : s.stepHeight(p.maxUpStep()).applyJumpBoost(PathExecutor.jumpBoost()).runSpeed(PathExecutor.sprintSpeed(p));
    }

    /** {@link RoamPoints#find} in the background; empty points when it fails. */
    public CompletableFuture<RoamPoints> roamPoints() {
        // Not on the pathfinder's thread: the walks would wait for it.
        return CompletableFuture.supplyAsync(() -> RoamPoints.find(snap, home, radius, settings)).exceptionally(t -> {
            Kelpie.LOGGER.error("Finding points to roam failed", t);
            return RoamPoints.NONE;
        });
    }

    /** The rare blocks in it, in the background; null when that fails. */
    public CompletableFuture<BlockMarks> marks() {
        return CompletableFuture.supplyAsync(() -> BlockMarks.find(snap, home, (int) radius)).exceptionally(t -> {
            Kelpie.LOGGER.error("Looking for rare blocks failed", t);
            return null;
        });
    }

    /** What is within {@code max} blocks of walking from the feet block {@code from}, in the background. */
    public CompletableFuture<Reach> reach(BlockPos from, double max) {
        PathSettings s = asNow(settings.copy()); // potions run out and are drunk again while a farm goes on
        return CompletableFuture.supplyAsync(() -> reachNow(from, max, s)).exceptionally(t -> {
            Kelpie.LOGGER.error("Measuring the ways around failed", t);
            return new Reach(new Long2DoubleOpenHashMap());
        });
    }

    Reach reachNow(BlockPos from, double max) {
        return reachNow(from, max, settings);
    }

    private Reach reachNow(BlockPos from, double max, PathSettings settings) {
        Long2DoubleOpenHashMap cost = new Long2DoubleOpenHashMap();
        Pathfinder.Grid grid = new Pathfinder.Grid(snap, settings);
        Pathfinder.flood(grid, from.getX(), from.getY(), from.getZ(), max, (x, y, z, c) -> {
            cost.put(BlockPos.asLong(x, y, z), c);
            return true;
        });
        cost.keySet().retainAll(waysOut(grid, cost, from));
        return new Reach(cost);
    }

    /**
     * Those of the places in {@code cost} that are no trap: from there it goes back to {@code from}, or on beyond what was
     * measured. One easily drops onto a ledge that nothing leads off again.
     */
    private static LongOpenHashSet waysOut(Pathfinder.Grid grid, Long2DoubleOpenHashMap cost, BlockPos from) {
        Long2ObjectOpenHashMap<LongArrayList> into = new Long2ObjectOpenHashMap<>();
        LongOpenHashSet out = new LongOpenHashSet();
        LongArrayList open = new LongArrayList();
        out.add(from.asLong());
        open.add(from.asLong());
        List<Pathfinder.Edge> edges = new ArrayList<>(16);
        for (long k : cost.keySet()) {
            edges.clear();
            grid.neighbours(BlockPos.getX(k), BlockPos.getY(k), BlockPos.getZ(k), edges);
            for (Pathfinder.Edge e : edges) {
                long to = BlockPos.asLong(e.x(), e.y(), e.z());
                if (cost.containsKey(to)) {
                    into.computeIfAbsent(to, t -> new LongArrayList(8)).add(k);
                } else if (out.add(k)) {
                    open.add(k);
                }
            }
        }
        while (!open.isEmpty()) {
            LongArrayList before = into.get(open.removeLong(open.size() - 1));
            for (int i = 0; before != null && i < before.size(); i++) {
                if (out.add(before.getLong(i))) {
                    open.add(before.getLong(i));
                }
            }
        }
        return out;
    }

    /** Walking costs from one place, by feet block. */
    public static final class Reach {
        private final Long2DoubleOpenHashMap cost;

        Reach(Long2DoubleOpenHashMap cost) {
            this.cost = cost;
        }

        /**
         * The walking cost to right beside something standing at (x, y, z), or infinity when it is further than was
         * measured, there is no way, or none back. It may stand on a block the player cannot (its own spot, a slab, a hop in the air).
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
