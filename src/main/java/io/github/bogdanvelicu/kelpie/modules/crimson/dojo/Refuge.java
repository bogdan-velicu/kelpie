package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Where to stand in Tenacity: on floor that is still whole, away from holes and from where fireballs will hit, and not
 * far from the middle or from here. The way there leads over floor only.
 */
final class Refuge {
    /** The floor is looked at this far (blocks) from the middle. */
    static final int RADIUS = 16;
    /** A fireball is felt this far (blocks) from where it hits. */
    static final double BLAST = 4.0;
    /** Fireballs that hit later than this (ticks) do not count yet. */
    static final int AHEAD = 80;
    private static final int SIZE = 2 * RADIUS + 1;

    /** Where and in how many ticks a fireball hits. */
    record Impact(Vec3 at, double ticks) {
    }

    private Refuge() {
    }

    /** Where something at {@code pos} flying {@code velocity} blocks a tick hits a block or the floor's height; null if it does not. */
    static Impact impact(Vec3 pos, Vec3 velocity, Solid solid, int floor) {
        double speed = velocity.length();
        if (speed < 0.05) {
            return null;
        }
        double step = Math.min(1, 0.4 / speed);
        for (double t = 0; t <= AHEAD; t += step) {
            Vec3 p = pos.add(velocity.scale(t));
            boolean block = solid.at((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
            if (block || p.y <= floor && velocity.y < 0) {
                return new Impact(p, t);
            }
        }
        return null;
    }

    /** The next point on the way from {@code from} to the best place; {@code from} itself when that is here. {@code floor} is the feet's y. */
    static Vec3 next(Solid solid, Vec3 from, Vec3 middle, int floor, List<Impact> impacts) {
        int ox = (int) Math.floor(middle.x) - RADIUS;
        int oz = (int) Math.floor(middle.z) - RADIUS;
        boolean[] whole = new boolean[SIZE * SIZE];
        for (int i = 0; i < whole.length; i++) {
            int x = ox + i % SIZE;
            int z = oz + i / SIZE;
            whole[i] = solid.at(x, floor - 1, z) && !solid.at(x, floor, z) && !solid.at(x, floor + 1, z);
        }
        int start = nearest(whole, from.x - ox, from.z - oz);
        if (start < 0) {
            return middle;
        }
        int[] steps = new int[SIZE * SIZE];
        int[] back = new int[SIZE * SIZE];
        java.util.Arrays.fill(steps, -1);
        steps[start] = 0;
        back[start] = start;
        ArrayDeque<Integer> open = new ArrayDeque<>(List.of(start));
        int best = start;
        double bestCost = Double.MAX_VALUE;
        while (!open.isEmpty()) {
            int c = open.poll();
            int cx = c % SIZE;
            int cz = c / SIZE;
            double cost = cost(whole, cx, cz, ox, oz, middle, impacts) + 0.12 * steps[c];
            if (cost < bestCost - 1.0E-9) {
                bestCost = cost;
                best = c;
            }
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cx + dx;
                    int nz = cz + dz;
                    // A diagonal needs both corners: the player is wider than the point where the blocks meet.
                    if (whole(whole, nx, nz) && steps[nz * SIZE + nx] < 0 && whole(whole, nx, cz) && whole(whole, cx, nz)) {
                        steps[nz * SIZE + nx] = steps[c] + 1;
                        back[nz * SIZE + nx] = c;
                        open.add(nz * SIZE + nx);
                    }
                }
            }
        }
        List<Integer> way = new ArrayList<>();
        for (int c = best; c != start; c = back[c]) {
            way.add(c);
        }
        for (int c : way) { // from the far end: the furthest that a straight line leads to
            Vec3 at = new Vec3(ox + c % SIZE + 0.5, floor, oz + c / SIZE + 0.5);
            if (straight(whole, from.x - ox, from.z - oz, at.x - ox, at.z - oz)) {
                return at;
            }
        }
        return new Vec3(ox + start % SIZE + 0.5, floor, oz + start / SIZE + 0.5);
    }

    private static double cost(boolean[] whole, int x, int z, int ox, int oz, Vec3 middle, List<Impact> impacts) {
        double cx = ox + x + 0.5;
        double cz = oz + z + 0.5;
        double cost = 0.3 * Math.hypot(cx - middle.x, cz - middle.z);
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (!whole(whole, x + dx, z + dz)) {
                    cost += Math.max(Math.abs(dx), Math.abs(dz)) == 1 ? 1.2 : 0.3;
                }
            }
        }
        for (Impact i : impacts) {
            double d = Math.hypot(cx - i.at.x, cz - i.at.z);
            if (d < BLAST) {
                cost += 6 * (BLAST - d);
            }
        }
        return cost;
    }

    private static boolean whole(boolean[] whole, int x, int z) {
        return x >= 0 && z >= 0 && x < SIZE && z < SIZE && whole[z * SIZE + x];
    }

    private static int nearest(boolean[] whole, double x, double z) {
        int best = -1;
        double bestD = 9;
        for (int i = 0; i < whole.length; i++) {
            double d = Math.pow(i % SIZE + 0.5 - x, 2) + Math.pow(i / SIZE + 0.5 - z, 2);
            if (whole[i] && d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static boolean straight(boolean[] whole, double x0, double z0, double x1, double z1) {
        double way = Math.hypot(x1 - x0, z1 - z0);
        for (double d = 0; d <= way; d += 0.25) {
            double x = x0 + (x1 - x0) * d / way;
            double z = z0 + (z1 - z0) * d / way;
            for (int c = 0; c < 4; c++) {
                double px = x + (c % 2 == 0 ? -0.3 : 0.3);
                double pz = z + (c < 2 ? -0.3 : 0.3);
                // The corner the player already hangs over at the start does not count.
                if (d >= 1 && !whole(whole, (int) Math.floor(px), (int) Math.floor(pz))) {
                    return false;
                }
            }
        }
        return true;
    }
}
