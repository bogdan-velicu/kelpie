package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Points spread evenly over the ground that can be walked to around a place, and walked back from, with the walking
 * cost between them: what a macro needs to go round an area it knows nothing about.
 *
 * @param points the points; the first is the place itself
 * @param cost   blocks walked from the first index to the second; infinite when there is no way
 */
public record RoamPoints(List<BlockPos> points, double[][] cost) {
    /** Blocks between points: all ground is about this near one. */
    static final double SPACING = 9;
    /** How far (blocks walked) the ways between neighbouring points are measured; longer ones are put together. */
    private static final double NEIGHBOUR = 30;
    private static final int MAX_POINTS = 300;

    /** Finds them in the background, up to {@code radius} blocks away. Client thread; empty points without a world. */
    public static CompletableFuture<RoamPoints> around(BlockPos home, double radius) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return CompletableFuture.completedFuture(new RoamPoints(List.of(), new double[0][0]));
        }
        int r = (int) Math.ceil(radius) + 2;
        BlockSnapshot snap = BlockSnapshot.capture(mc.level, home.getX() - r, home.getY() - r, home.getZ() - r,
                home.getX() + r, home.getY() + r, home.getZ() + r);
        PathSettings s = new PathSettings().allowWater(false);
        if (mc.player != null) {
            s.stepHeight(mc.player.maxUpStep());
        }
        // Not on the pathfinder's thread: the walks would wait for it.
        return CompletableFuture.supplyAsync(() -> find(snap, home, radius, s)).exceptionally(t -> {
            Kelpie.LOGGER.error("Finding points to roam failed", t);
            return new RoamPoints(List.of(), new double[0][0]);
        });
    }

    static RoamPoints find(BlockSnapshot snap, BlockPos home, double radius, PathSettings settings) {
        Pathfinder.Grid grid = new Pathfinder.Grid(snap, settings);
        List<BlockPos> found = new ArrayList<>();
        Pathfinder.flood(grid, home.getX(), home.getY(), home.getZ(), radius * 4, (x, y, z, c) -> {
            BlockPos p = new BlockPos(x, y, z);
            if (p.distSqr(home) <= radius * radius && found.stream().noneMatch(q -> q.distSqr(p) < SPACING * SPACING)) {
                found.add(p);
            }
            return found.size() < MAX_POINTS;
        });
        int n = found.size();
        double[][] cost = new double[n][n];
        for (int i = 0; i < n; i++) {
            Arrays.fill(cost[i], Double.POSITIVE_INFINITY);
            double[] row = cost[i];
            BlockPos from = found.get(i);
            Pathfinder.flood(grid, from.getX(), from.getY(), from.getZ(), NEIGHBOUR, (x, y, z, c) -> {
                for (int j = 0; j < n; j++) {
                    BlockPos q = found.get(j);
                    if (q.getX() == x && q.getY() == y && q.getZ() == z) {
                        row[j] = c;
                    }
                }
                return true;
            });
        }
        for (int k = 0; k < n; k++) {
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    cost[i][j] = Math.min(cost[i][j], cost[i][k] + cost[k][j]);
                }
            }
        }
        // Down a ledge and no way back up: not a place to roam.
        int[] keep = java.util.stream.IntStream.range(0, n)
                .filter(i -> cost[0][i] < Double.POSITIVE_INFINITY && cost[i][0] < Double.POSITIVE_INFINITY).toArray();
        double[][] kept = new double[keep.length][keep.length];
        List<BlockPos> points = new ArrayList<>();
        for (int i = 0; i < keep.length; i++) {
            points.add(found.get(keep[i]));
            for (int j = 0; j < keep.length; j++) {
                kept[i][j] = cost[keep[i]][keep[j]];
            }
        }
        return new RoamPoints(List.copyOf(points), kept);
    }
}
