package io.github.bogdanvelicu.kelpie.util.render;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * A drawn way without its corners: the points of a path sit in the middle of blocks, so stairs and turns come out as a
 * zigzag. Only for drawing; nothing walks along it. The ends stay where they are.
 */
public final class SmoothLine {
    /** Blocks between the points it is worked out from. */
    static final double SPACING = 0.5;
    /** Points on either side that one is averaged with, and how often. */
    private static final int REACH = 4;
    private static final int PASSES = 2;
    /** A point this close to the straight line between the ones drawn around it is left out (blocks). */
    private static final double STRAIGHT = 0.02;
    private static final int LONGEST_SKIP = 32;

    private SmoothLine() {
    }

    public static List<Vec3> of(List<Vec3> way) {
        List<Vec3> line = spaced(way);
        for (int i = 0; i < PASSES; i++) {
            line = averaged(line);
        }
        return thinned(line);
    }

    /** Points every {@link #SPACING} blocks, counted from the end: they stay put while the player walks up to it. */
    private static List<Vec3> spaced(List<Vec3> way) {
        List<Vec3> out = new ArrayList<>();
        if (way.isEmpty()) {
            return out;
        }
        out.add(way.getLast());
        double next = SPACING;
        for (int i = way.size() - 1; i > 0; i--) {
            Vec3 a = way.get(i);
            Vec3 b = way.get(i - 1);
            double len = a.distanceTo(b);
            for (; next < len; next += SPACING) {
                out.add(a.lerp(b, next / len));
            }
            next -= len;
        }
        if (way.size() > 1) {
            out.add(way.getFirst());
        }
        return out.reversed();
    }

    private static List<Vec3> averaged(List<Vec3> line) {
        List<Vec3> out = new ArrayList<>(line.size());
        for (int i = 0; i < line.size(); i++) {
            int r = Math.min(REACH, Math.min(i, line.size() - 1 - i));
            Vec3 sum = Vec3.ZERO;
            for (int k = i - r; k <= i + r; k++) {
                sum = sum.add(line.get(k));
            }
            out.add(sum.scale(1.0 / (2 * r + 1)));
        }
        return out;
    }

    private static List<Vec3> thinned(List<Vec3> line) {
        if (line.size() < 3) {
            return line;
        }
        List<Vec3> out = new ArrayList<>();
        out.add(line.getFirst());
        int from = 0;
        for (int i = 2; i < line.size(); i++) {
            if (i - from > LONGEST_SKIP || !straight(line, from, i)) {
                from = i - 1;
                out.add(line.get(from));
            }
        }
        out.add(line.getLast());
        return out;
    }

    private static boolean straight(List<Vec3> line, int from, int to) {
        Vec3 a = line.get(from);
        Vec3 ab = line.get(to).subtract(a);
        double len = ab.length();
        for (int k = from + 1; k < to; k++) {
            Vec3 ap = line.get(k).subtract(a);
            if (len < 1e-6 ? ap.length() > STRAIGHT : ap.cross(ab).length() / len > STRAIGHT) {
                return false;
            }
        }
        return true;
    }
}
