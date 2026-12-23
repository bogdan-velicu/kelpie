package io.github.bogdanvelicu.kelpie.util.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SmoothLineTest {
    /** The sharpest corner of a line (degrees). */
    private static double corner(List<Vec3> line) {
        double worst = 0;
        for (int i = 1; i < line.size() - 1; i++) {
            Vec3 a = line.get(i).subtract(line.get(i - 1)).normalize();
            Vec3 b = line.get(i + 1).subtract(line.get(i)).normalize();
            worst = Math.max(worst, Math.toDegrees(Math.acos(Math.clamp(a.dot(b), -1, 1))));
        }
        return worst;
    }

    @Test
    void stairsAndCornersComeOutRound() {
        List<Vec3> stairs = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            stairs.add(new Vec3(i, i, 0.5));
            stairs.add(new Vec3(i + 1, i, 0.5));
        }
        for (int i = 1; i < 12; i++) {
            stairs.add(new Vec3(12, 11, 0.5 + i));
        }
        List<Vec3> line = SmoothLine.of(stairs);
        assertEquals(90, corner(stairs), 0.1);
        assertTrue(corner(line) < 25, "corner of " + corner(line));
        assertEquals(stairs.getFirst(), line.getFirst());
        assertEquals(stairs.getLast(), line.getLast());
        for (Vec3 p : line) {
            assertTrue(stairs.stream().anyMatch(s -> s.distanceTo(p) < 1.6), p + " is far from the way");
        }
    }

    @Test
    void aStraightWayStaysStraightAndCheap() {
        List<Vec3> line = SmoothLine.of(List.of(new Vec3(0, 64, 0), new Vec3(100, 64, 30)));
        assertEquals(0, corner(line), 0.01);
        assertTrue(line.size() < 12, line.size() + " points");
    }

    @Test
    void shortOnesAreLeftAlone() {
        assertEquals(0, SmoothLine.of(List.of()).size());
        assertEquals(1, SmoothLine.of(List.of(Vec3.ZERO)).size());
        assertEquals(List.of(Vec3.ZERO, new Vec3(0.2, 0, 0)), SmoothLine.of(List.of(Vec3.ZERO, new Vec3(0.2, 0, 0))));
    }
}
