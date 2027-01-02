package io.github.bogdanvelicu.kelpie.util.path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;

/**
 * Points spread evenly over the ground that can be walked to around a place, and walked back from, with the walking
 * cost between them: what a macro needs to go round an area it knows nothing about. From {@link WalkArea#roamPoints}.
 *
 * @param points the points; the first is the place itself
 * @param cost   blocks walked from the first index to the second; infinite when there is no way
 */
public record RoamPoints(List<BlockPos> points, double[][] cost) {
    /** Blocks between points: all ground is about this near one. */
    static final double SPACING = 9;
    /**
     * How far (blocks walked) the ways between neighbouring points are measured; longer ones are put together. At 30 a city on
     * several floors fell into pieces, and the round was a quarter of it or nearly all, by where the player started.
     */
    private static final double NEIGHBOUR = 60;
    private static final int MAX_POINTS = 300;

    static final RoamPoints NONE = new RoamPoints(List.of(), new double[0][0]);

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
        // Down a ledge and no way back up: not a place to roam. What counts is the most ground with ways both to and from
        // all of it, not the way back to the start: that may be such a ledge itself, with the whole place below it.
        int[] keep = new int[0];
        for (int c = 0; c < n; c++) {
            int at = c;
            if (cost[0][c] == Double.POSITIVE_INFINITY || java.util.Arrays.binarySearch(keep, c) >= 0) {
                continue;
            }
            int[] round = java.util.stream.IntStream.range(0, n)
                    .filter(i -> cost[at][i] < Double.POSITIVE_INFINITY && cost[i][at] < Double.POSITIVE_INFINITY).toArray();
            if (round.length > keep.length) {
                keep = round;
            }
        }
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
