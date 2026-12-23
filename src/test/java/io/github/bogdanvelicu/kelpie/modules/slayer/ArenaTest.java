package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ArenaTest {
    private static final Vec3 AT = new Vec3(0, 21, 0);

    private static double score(double open, double way, List<Vec3> players, List<Vec3> bosses) {
        return Arena.score(open, way, AT, players, bosses);
    }

    @Test
    void openFloorIsWorthAWalkButNotAnyWalk() {
        double here = score(0.5, 0, List.of(), List.of());
        assertTrue(score(0.95, 20, List.of(), List.of()) > here + Arena.WORTH_IT);
        assertFalse(score(0.7, 20, List.of(), List.of()) > here + Arena.WORTH_IT);
    }

    @Test
    void othersMakeAPlaceWorse() {
        double alone = score(0.9, 0, List.of(), List.of());
        assertTrue(score(0.9, 0, List.of(new Vec3(4, 21, 0)), List.of()) < alone - 0.15);
        assertTrue(score(0.9, 0, List.of(), List.of(new Vec3(4, 21, 0))) < score(0.9, 0, List.of(new Vec3(4, 21, 0)), List.of()));
        assertEquals(alone, score(0.9, 0, List.of(new Vec3(30, 21, 0)), List.of(new Vec3(0, 41, 0))), "far off or floors apart");
    }

    @Test
    void thePhasesOfTierFour() {
        assertEquals(175, Phases.next(4, 1).at() * 210, 0.01);
        assertEquals(140, Phases.next(4, 170 / 210.0).at() * 210, 0.01);
        assertEquals(105, Phases.next(4, 139 / 210.0).at() * 210, 0.01);
        assertEquals(70, Phases.next(4, 100 / 210.0).at() * 210, 0.01);
        assertEquals(35, Phases.next(4, 60 / 210.0).at() * 210, 0.01);
        assertNull(Phases.next(4, 30 / 210.0));
        assertEquals(Phases.Kind.SHIELD, Phases.next(3, 1).kind(), "no lasers below tier IV");
        assertTrue(Phases.lasersWithin(4, 178 / 210.0, 0.02));
        assertFalse(Phases.lasersWithin(4, 143 / 210.0, 0.02), "a hit phase");
    }
}
