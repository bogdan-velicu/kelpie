package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Iterator;
import java.util.List;

/**
 * The walls of Stamina. A wall is a straight line of blocks, mostly without gaps, that moves; it is found by looking at
 * every line of the arena each tick, and followed from one place to the next to tell how fast it comes. What never
 * moves (the arena itself) is never a wall.
 */
final class Walls {
    /** The arena is looked at this far (blocks) from its middle. */
    static final int RADIUS = 15;
    /** Columns with blocks a line needs to be a wall. */
    static final int MIN_BLOCKS = 13;
    /** Heights above the floor that matter: feet, head, and above it when jumping. */
    static final int HEIGHTS = 3;
    /** A line is the same wall when this share of its blocks is the same. */
    private static final double SAME = 0.8;
    /** A wall that has not moved for this long (ticks) stands. */
    private static final int STANDS = 60;
    private static final double HALF_WIDTH = 0.3;
    private static final int SIZE = 2 * RADIUS + 1;

    /** How the player gets through a gap; the later, the worse. */
    enum Pass { WALK, JUMP, SNEAK }

    /** A gap: its middle along the wall, and how to take it. */
    record Hole(double along, Pass pass) {
    }

    /** A wall across x ({@code acrossX}: it lies along z and moves in x) or across z. */
    static final class Wall {
        final boolean acrossX;
        int at;
        BitSet blocks;
        /** -1 or 1, and 0 until it has been seen moving. */
        int direction;
        /** Blocks a tick. */
        double speed;
        private int movedAt;
        private int stepsSeen;
        /** The hole chosen for it, kept from tick to tick. */
        Hole hole;

        private Wall(boolean acrossX, int at, BitSet blocks, int tick) {
            this.acrossX = acrossX;
            this.at = at;
            this.blocks = blocks;
            this.movedAt = tick;
        }

        /**
         * Ticks until it moves into a player whose middle is at {@code pos} (x or z); 0 or less while passing, null when
         * it does not come. It moves a whole block at a time.
         */
        Double ticksTo(double pos, int tick) {
            int near = (int) Math.floor(pos - HALF_WIDTH * direction);
            int far = (int) Math.floor(pos + HALF_WIDTH * direction);
            if (direction == 0 || (far - at) * direction < 0) {
                return null;
            }
            int moves = (near - at) * direction;
            double ticks = moves / speed - (tick - movedAt);
            return moves > 0 ? Math.max(ticks, 0) : ticks;
        }
    }

    private final int middleX;
    private final int middleZ;
    private final int floor;
    private final List<Wall> walls = new ArrayList<>();

    /** {@code floor} is the y of the player's feet when standing. */
    Walls(int middleX, int floor, int middleZ) {
        this.middleX = middleX;
        this.floor = floor;
        this.middleZ = middleZ;
    }

    List<Wall> all() {
        return walls;
    }

    /** Looks at the arena as it is at {@code tick}. */
    void look(Solid solid, int tick) {
        follow(true, lines(solid, true), tick);
        follow(false, lines(solid, false), tick);
        walls.removeIf(w -> w.direction != 0 && tick - w.movedAt > STANDS);
    }

    /** The blocks of each line that is long enough, by place; null for the others. */
    private BitSet[] lines(Solid solid, boolean acrossX) {
        BitSet[] out = new BitSet[SIZE];
        for (int i = 0; i < SIZE; i++) {
            BitSet blocks = new BitSet(SIZE * HEIGHTS);
            int columns = 0;
            for (int j = 0; j < SIZE; j++) {
                boolean any = false;
                for (int h = 0; h < HEIGHTS; h++) {
                    int x = middleX - RADIUS + (acrossX ? i : j);
                    int z = middleZ - RADIUS + (acrossX ? j : i);
                    if (solid.at(x, floor + h, z)) {
                        blocks.set(j * HEIGHTS + h);
                        any = true;
                    }
                }
                columns += any ? 1 : 0;
            }
            if (columns >= MIN_BLOCKS) {
                out[i] = blocks;
            }
        }
        return out;
    }

    private void follow(boolean acrossX, BitSet[] lines, int tick) {
        int origin = (acrossX ? middleX : middleZ) - RADIUS;
        boolean[] taken = new boolean[SIZE];
        for (Iterator<Wall> it = walls.iterator(); it.hasNext(); ) {
            Wall w = it.next();
            if (w.acrossX != acrossX) {
                continue;
            }
            int found = -1;
            int step = w.direction == 0 ? 1 : w.direction;
            for (int d : new int[]{0, step, -step, 2 * step, -2 * step}) {
                int i = w.at - origin + d;
                if (i >= 0 && i < SIZE && lines[i] != null && !taken[i] && same(w.blocks, lines[i])) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                it.remove();
                continue;
            }
            taken[found] = true;
            int moved = found + origin - w.at;
            w.blocks = lines[found];
            if (moved != 0) {
                double speed = (double) Math.abs(moved) / Math.max(1, tick - w.movedAt);
                // The first step came some unknown time after the wall was first seen: only the later ones count.
                w.speed = w.direction == 0 ? Math.max(speed, 0.1) : w.stepsSeen > 1 ? 0.5 * w.speed + 0.5 * speed : speed;
                w.stepsSeen++;
                w.direction = Integer.signum(moved);
                w.at += moved;
                w.movedAt = tick;
            }
        }
        for (int i = 0; i < SIZE; i++) {
            if (lines[i] != null && !taken[i]) {
                walls.add(new Wall(acrossX, i + origin, lines[i], tick));
            }
        }
    }

    private static boolean same(BitSet a, BitSet b) {
        BitSet both = (BitSet) a.clone();
        both.and(b);
        return both.cardinality() >= SAME * Math.max(a.cardinality(), b.cardinality());
    }

    /** The gaps between the ends of {@code w}. */
    List<Hole> holes(Wall w) {
        List<Hole> out = new ArrayList<>();
        int origin = (w.acrossX ? middleZ : middleX) - RADIUS;
        int first = w.blocks.nextSetBit(0) / HEIGHTS;
        int last = (w.blocks.length() - 1) / HEIGHTS;
        for (int j = first + 1; j < last; j++) {
            boolean feet = !w.blocks.get(j * HEIGHTS);
            boolean head = !w.blocks.get(j * HEIGHTS + 1);
            boolean above = !w.blocks.get(j * HEIGHTS + 2);
            Pass pass = feet && head ? Pass.WALK : head && above ? Pass.JUMP : feet ? Pass.SNEAK : head ? Pass.JUMP : null;
            if (pass != null) {
                out.add(new Hole(origin + j + 0.5, pass));
            }
        }
        return out;
    }

    /**
     * The hole of {@code w} to take from {@code pos} along it with {@code ticks} left at {@code walk} blocks a tick:
     * the nearest, rather walked through than jumped or sneaked, and one that can be reached in time. Null when it has none.
     */
    Hole choose(Wall w, double pos, double ticks, double walk) {
        Hole best = null;
        double bestCost = Double.MAX_VALUE;
        for (Hole h : holes(w)) {
            double way = Math.abs(h.along - pos);
            double cost = way + 4 * h.pass.ordinal() + (way > ticks * walk ? 20 : 0) - (h.equals(w.hole) ? 1 : 0);
            if (cost < bestCost) {
                bestCost = cost;
                best = h;
            }
        }
        w.hole = best;
        return best;
    }

    /** The wall across one axis that reaches {@code pos} (the player's x or z) first and has not passed, or null. */
    Wall first(boolean acrossX, double pos, int tick) {
        Wall best = null;
        double bestTicks = Double.MAX_VALUE;
        for (Wall w : walls) {
            Double t = w.acrossX == acrossX ? w.ticksTo(pos, tick) : null;
            if (t != null && t < bestTicks) {
                bestTicks = t;
                best = w;
            }
        }
        return best;
    }
}
