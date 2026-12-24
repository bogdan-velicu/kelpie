package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The way round what stands between the player and a spot nearby, for walking with the eyes on something else. Whoever only
 * ever takes steps that bring them nearer stays in the first corner for good.
 *
 * @param to   where to go next: the spot itself when nothing is in between
 * @param jump whether a jump is needed for it now
 */
record Way(Vec3 to, boolean jump) {
    /** Half the player's width (blocks), all but a hair. */
    private static final double HALF = 0.29;
    private static final double STEP = 0.25;
    /** This near (blocks) to the spot is there: a beacon to go to is a block itself. */
    private static final double THERE = 0.9;
    /** Looked for no further (blocks) than this from the player. */
    private static final int FAR = 18;
    /** Blocks it goes down at once. */
    private static final int DOWN = 2;
    /** What a block up or down is worth, in blocks of way. */
    private static final double CLIMB = 0.5;
    private static final int NONE = Integer.MIN_VALUE;

    private record Open(BlockPos at, double cost) {
    }

    /** @param stepsUp whether whole blocks are walked up without a jump */
    static Way next(BlockGetter level, Vec3 from, Vec3 spot, boolean stepsUp) {
        if (straight(level, from, spot, THERE, stepsUp)) {
            return new Way(spot, false);
        }
        List<BlockPos> path = search(level, from, spot);
        for (int i = path.size() - 1; i > 0; i--) {
            Vec3 at = Vec3.atBottomCenterOf(path.get(i));
            if (straight(level, from, at, 0, stepsUp)) {
                return new Way(at, false);
            }
        }
        if (path.size() < 2) {
            return new Way(spot, false);
        }
        Vec3 at = Vec3.atBottomCenterOf(path.get(1));
        return new Way(at, !stepsUp && at.y > from.y + 0.6);
    }

    /** Whether the player walks from {@code from} to {@code to}, or as near as {@code there}, with nothing in the way and no gap. */
    private static boolean straight(BlockGetter level, Vec3 from, Vec3 to, double there, boolean stepsUp) {
        double way = Math.hypot(to.x - from.x, to.z - from.z);
        int y = level(level, from);
        for (double d = STEP; y != NONE && d <= way - there; d += STEP) {
            double x = from.x + (to.x - from.x) * d / way;
            double z = from.z + (to.z - from.z) * d / way;
            int next = NONE;
            for (int i = 0; i < 4; i++) {
                int at = floor(level, (int) Math.floor(x + (i < 2 ? HALF : -HALF)), y, (int) Math.floor(z + (i % 2 == 0 ? HALF : -HALF)));
                if (at == NONE || at > y && !stepsUp) {
                    return false;
                }
                next = Math.max(next, at);
            }
            y = next;
        }
        return y != NONE;
    }

    /** The height (of the feet's block) the player stands at, there or with an edge of them. */
    private static int level(BlockGetter level, Vec3 at) {
        int y = (int) Math.floor(at.y + 0.1);
        int best = floor(level, (int) Math.floor(at.x), y, (int) Math.floor(at.z));
        for (int i = 0; i < 4 && best == NONE; i++) {
            best = floor(level, (int) Math.floor(at.x + (i < 2 ? HALF : -HALF)), y, (int) Math.floor(at.z + (i % 2 == 0 ? HALF : -HALF)));
        }
        return best;
    }

    /** Where someone at height {@code y} stands in the next column, or {@link #NONE} where that is a wall or a hole. */
    private static int floor(BlockGetter level, int x, int y, int z) {
        for (int up : new int[]{0, 1}) {
            if (Engage.standable(level, new BlockPos(x, y + up, z))) {
                return y + up;
            }
        }
        for (int down = 1; down <= DOWN; down++) {
            if (Engage.standable(level, new BlockPos(x, y - down, z))
                    && open(level, x, y, z)) {
                return y - down;
            }
        }
        return NONE;
    }

    /** Whether the feet and the head fit there: to go down into a column it has to be entered first. */
    private static boolean open(BlockGetter level, int x, int y, int z) {
        BlockPos feet = new BlockPos(x, y, z);
        return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
    }

    /** The shortest way over blocks to beside {@code spot}, or to the place nearest it that can be reached. */
    private static List<BlockPos> search(BlockGetter level, Vec3 from, Vec3 spot) {
        int y = level(level, from);
        if (y == NONE) {
            return List.of();
        }
        BlockPos start = null;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < 5; i++) { // over an edge it is a corner of the player that stands
            double dx = i == 0 ? 0 : i < 3 ? HALF : -HALF;
            double dz = i == 0 ? 0 : i % 2 == 0 ? HALF : -HALF;
            BlockPos c = new BlockPos((int) Math.floor(from.x + dx), y, (int) Math.floor(from.z + dz));
            if (start == null && Engage.standable(level, c)) {
                start = c;
            }
        }
        if (start == null) {
            return List.of();
        }
        Map<BlockPos, Double> cost = new HashMap<>(Map.of(start, 0.0));
        Map<BlockPos, BlockPos> before = new HashMap<>();
        PriorityQueue<Open> open = new PriorityQueue<>(Comparator.comparingDouble(Open::cost));
        open.add(new Open(start, off(start, spot)));
        BlockPos best = start;
        while (!open.isEmpty()) {
            Open o = open.poll();
            BlockPos at = o.at;
            double off = off(at, spot);
            double so = cost.get(at);
            if (o.cost > so + off + 1e-9) {
                continue; // a shorter way there was found since
            }
            if (off < nearest) {
                nearest = off;
                best = at;
            }
            if (off <= THERE) {
                break;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int to = dx == 0 && dz == 0 ? NONE : floor(level, at.getX() + dx, at.getY(), at.getZ() + dz);
                    // Aslant only past two open columns: the player is wider than the gap between two corners.
                    if (to == NONE || dx != 0 && dz != 0 && (floor(level, at.getX() + dx, at.getY(), at.getZ()) == NONE
                            || floor(level, at.getX(), at.getY(), at.getZ() + dz) == NONE)) {
                        continue;
                    }
                    BlockPos next = new BlockPos(at.getX() + dx, to, at.getZ() + dz);
                    double sum = so + Math.sqrt(dx * dx + dz * dz) + CLIMB * Math.abs(to - at.getY());
                    if (Math.hypot(next.getX() + 0.5 - from.x, next.getZ() + 0.5 - from.z) <= FAR && sum < cost.getOrDefault(next, Double.MAX_VALUE)) {
                        cost.put(next, sum);
                        before.put(next, at);
                        open.add(new Open(next, sum + off(next, spot)));
                    }
                }
            }
        }
        List<BlockPos> path = new ArrayList<>();
        for (BlockPos at = best; at != null; at = before.get(at)) {
            path.addFirst(at);
        }
        return path;
    }

    private static double off(BlockPos at, Vec3 spot) {
        return Math.hypot(at.getX() + 0.5 - spot.x, at.getZ() + 0.5 - spot.z);
    }
}
