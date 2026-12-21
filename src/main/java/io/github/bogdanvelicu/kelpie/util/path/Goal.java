package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Where a path should end. A goal is evaluated on the pathfinder thread, so implementations must be
 * immutable and must not touch the world. Positions are <b>feet</b> block positions (the block the
 * player's feet occupy, one above the floor).
 */
public interface Goal {
    /** True when a player standing with feet at {@code (x, y, z)} has reached the goal. */
    boolean isEnd(int x, int y, int z);

    /** Estimated remaining cost (in blocks walked) from {@code (x, y, z)}; must be 0 at the goal. */
    double heuristic(int x, int y, int z);

    /**
     * A representative position used to size the search region and for the debug HUD; for goals with
     * no fixed Y, return the expected Y or the start's.
     */
    BlockPos hint();

    /** This goal as one search sees it; asked for on the client thread when the search takes its blocks. */
    default Goal forSearch() {
        return this;
    }

    /** Stand with feet exactly at {@code pos}. */
    static Goal block(BlockPos pos) {
        return near(pos, 0);
    }

    /**
     * Stand where the eyes (feet block centre + 1.62) are within {@code reach} of the box {@code [min, max]} (an
     * entity's hit box), feet at most 3 blocks above or below its bottom: "close enough to click the NPC". Line of
     * sight is not checked (no world access here); a caller that still cannot click retries.
     */
    static Goal inReachOf(double minX, double minY, double minZ, double maxX, double maxY, double maxZ, double reach) {
        final BlockPos hint = BlockPos.containing((minX + maxX) / 2, minY, (minZ + maxZ) / 2);
        return new Goal() {
            private double gap(int x, int y, int z) {
                double ex = x + 0.5, ey = y + 1.62, ez = z + 0.5;
                double dx = Math.max(Math.max(minX - ex, 0), ex - maxX);
                double dy = Math.max(Math.max(minY - ey, 0), ey - maxY);
                double dz = Math.max(Math.max(minZ - ez, 0), ez - maxZ);
                return Math.sqrt(dx * dx + dy * dy + dz * dz);
            }

            @Override
            public boolean isEnd(int x, int y, int z) {
                return gap(x, y, z) <= reach && Math.abs(y - hint.getY()) <= 3;
            }

            @Override
            public double heuristic(int x, int y, int z) {
                return Math.max(0, gap(x, y, z) - reach);
            }

            @Override
            public BlockPos hint() {
                return hint;
            }

            @Override
            public String toString() {
                return "inReachOf(" + hint.toShortString() + " r" + reach + ")";
            }
        };
    }

    /**
     * Stand with feet in any one of {@code spots} (e.g. the places a target can be hit from): the pathfinder ends at
     * whichever is cheapest to reach. {@code spots} must not be empty.
     */
    static Goal oneOf(java.util.Collection<BlockPos> spots) {
        final java.util.Set<Long> set = new java.util.HashSet<>();
        final List<BlockPos> list = List.copyOf(spots);
        for (BlockPos b : list) {
            set.add(b.asLong());
        }
        final BlockPos hint = list.get(0);
        return new Goal() {
            @Override
            public boolean isEnd(int x, int y, int z) {
                return set.contains(BlockPos.asLong(x, y, z));
            }

            @Override
            public double heuristic(int x, int y, int z) {
                double best = Double.MAX_VALUE;
                for (BlockPos b : list) {
                    int dx = Math.abs(x - b.getX());
                    int dz = Math.abs(z - b.getZ());
                    best = Math.min(best, octile(dx, dz) + Math.abs(y - b.getY()) * 0.5);
                }
                return best;
            }

            @Override
            public BlockPos hint() {
                return hint;
            }

            @Override
            public String toString() {
                return "oneOf(" + list.size() + " spots near " + hint.toShortString() + ")";
            }
        };
    }

    /**
     * Stand with feet within about {@code radius} blocks horizontally of {@code pos} and at most one block
     * above/below it — e.g. "next to the chest" or "in reach of the NPC". The area is a disc
     * ({@code dx² + dz² <= r(r+1)}): radius 1 is the 8 neighbours, and larger radii drop the square's far
     * corners, which would otherwise leave a diagonal arrival ~1.4×radius away (out of interaction reach).
     */
    static Goal near(BlockPos pos, int radius) {
        final int px = pos.getX();
        final int py = pos.getY();
        final int pz = pos.getZ();
        final int r = Math.max(0, radius);
        return new Goal() {
            @Override
            public boolean isEnd(int x, int y, int z) {
                int dx = x - px;
                int dz = z - pz;
                return dx * dx + dz * dz <= r * (r + 1) && Math.abs(y - py) <= (r == 0 ? 0 : 1);
            }

            @Override
            public double heuristic(int x, int y, int z) {
                int dx = Math.max(0, Math.abs(x - px) - r);
                int dz = Math.max(0, Math.abs(z - pz) - r);
                int dy = Math.max(0, Math.abs(y - py) - (r == 0 ? 0 : 1));
                return octile(dx, dz) + dy * 0.5;
            }

            @Override
            public BlockPos hint() {
                return pos;
            }

            @Override
            public String toString() {
                return "near(" + px + "," + py + "," + pz + " r" + r + ")";
            }
        };
    }

    /** Stand with feet anywhere in the box (block coordinates, inclusive). */
    static Goal inside(BlockPos min, BlockPos max) {
        final BlockPos hint = new BlockPos((min.getX() + max.getX()) / 2, min.getY(), (min.getZ() + max.getZ()) / 2);
        return new Goal() {
            @Override
            public boolean isEnd(int x, int y, int z) {
                return heuristic(x, y, z) == 0;
            }

            @Override
            public double heuristic(int x, int y, int z) {
                int dx = Math.max(0, Math.max(min.getX() - x, x - max.getX()));
                int dy = Math.max(0, Math.max(min.getY() - y, y - max.getY()));
                int dz = Math.max(0, Math.max(min.getZ() - z, z - max.getZ()));
                return octile(dx, dz) + dy * 0.5;
            }

            @Override
            public BlockPos hint() {
                return hint;
            }

            @Override
            public String toString() {
                return "inside(" + min.toShortString() + " to " + max.toShortString() + ")";
            }
        };
    }

    /**
     * {@code goal}, or on the way to it the edge of what {@code memory} has seen: for a goal whose blocks, or the way to
     * it, have not arrived yet. The estimate stays the one to {@code goal}, so of all those edges the search ends at the
     * one that promises the shortest way in all ({@link FarWalk} walks there and searches again).
     */
    static Goal explore(Goal goal, TerrainMemory memory) {
        return explore(goal, memory::open, memory);
    }

    private static Goal explore(Goal goal, TerrainMemory.Edge edge, TerrainMemory memory) {
        return new Goal() {
            @Override
            public Goal forSearch() {
                return explore(goal, memory.edge(), memory);
            }

            @Override
            public boolean isEnd(int x, int y, int z) {
                return goal.isEnd(x, y, z) || edge.open(x, z);
            }

            @Override
            public double heuristic(int x, int y, int z) {
                return goal.heuristic(x, y, z);
            }

            @Override
            public BlockPos hint() {
                return goal.hint();
            }

            @Override
            public String toString() {
                return "explore(" + goal + ")";
            }
        };
    }

    /** Reach column {@code (x, z)} at any height. {@code y} is only a hint for the search region. */
    static Goal xz(int x, int z, int yHint) {
        return new Goal() {
            @Override
            public boolean isEnd(int bx, int by, int bz) {
                return bx == x && bz == z;
            }

            @Override
            public double heuristic(int bx, int by, int bz) {
                return octile(Math.abs(bx - x), Math.abs(bz - z));
            }

            @Override
            public BlockPos hint() {
                return new BlockPos(x, yHint, z);
            }

            @Override
            public String toString() {
                return "xz(" + x + "," + z + ")";
            }
        };
    }

    /** Diagonal-aware grid distance (1 per straight step, sqrt(2) per diagonal step). */
    static double octile(int dx, int dz) {
        int min = Math.min(dx, dz);
        int max = Math.max(dx, dz);
        return (max - min) + min * 1.41421356;
    }
}
