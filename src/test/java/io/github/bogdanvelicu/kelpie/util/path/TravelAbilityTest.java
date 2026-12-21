package io.github.bogdanvelicu.kelpie.util.path;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The two teleport kinds on small made-up worlds: a floor at y 99 and whatever walls a test adds. */
class TravelAbilityTest {
    private static final class World implements Transmission.Free {
        final Set<Long> solid = new HashSet<>();

        World wall(int x0, int x1, int y0, int y1, int z0, int z1) {
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        solid.add(key(x, y, z));
                    }
                }
            }
            return this;
        }

        static long key(int x, int y, int z) {
            return ((long) x & 0xFFFFF) << 40 | ((long) y & 0xFFFFF) << 20 | ((long) z & 0xFFFFF);
        }

        @Override
        public boolean free(int x, int y, int z) {
            return y > 99 && !solid.contains(key(x, y, z));
        }
    }

    private static final TravelAbility AOTV = new TravelAbility.InstantTransmission(12);
    private static final TravelAbility ETHER = new TravelAbility.Etherwarp(61);

    @Test
    void instantTransmissionGoesItsRangeOrStopsBeforeAWall() {
        World w = new World();
        // yaw 0 faces +z
        assertArrayEquals(new int[] {0, 100, 12}, AOTV.land(w, 0.5, 100, 0.5, 0, 0));
        w.wall(-5, 5, 100, 110, 6, 6);
        assertArrayEquals(new int[] {0, 100, 5}, AOTV.land(w, 0.5, 100, 0.5, 0, 0));
        w.wall(-5, 5, 100, 110, 1, 1);
        assertNull(AOTV.land(w, 0.5, 100, 0.5, 0, 0), "a wall right ahead: refused, the player stays put");
    }

    @Test
    void etherwarpLandsOnTopOfTheBlockLookedAt() {
        World w = new World().wall(0, 0, 100, 104, 20, 20); // a pillar 20 ahead, top at 104
        // the look reaches the pillar's top block (y 104 at z 20, from eye 101.27): land on it
        float top = (float) -Math.toDegrees(Math.atan2(104.5 - 101.27, 19.5));
        assertArrayEquals(new int[] {0, 105, 20}, ETHER.land(w, 0.5, 100, 0.5, 0, top), "onto the pillar's top");
        // the look hits the pillar's side lower down: that block has the pillar above it, so refused
        assertNull(ETHER.land(w, 0.5, 100, 0.5, 0, -5));
        // looking at the floor 10 ahead lands on it
        float down = (float) Math.toDegrees(Math.atan2(1.27, 10)); // the top face of the floor block 10 ahead
        assertArrayEquals(new int[] {0, 100, 10}, ETHER.land(w, 0.5, 100, 0.5, 0, down));
    }

    @Test
    void etherwarpIsRefusedWithoutHeadroomOrTarget() {
        World w = new World().wall(0, 0, 100, 104, 20, 20).wall(0, 0, 106, 106, 20, 20);
        float top = (float) -Math.toDegrees(Math.atan2(104.5 - 101.27, 19.5));
        assertNull(ETHER.land(w, 0.5, 100, 0.5, 0, top), "only one free block above the target");
        assertNull(ETHER.land(new World(), 0.5, 100, 0.5, 0, -30), "looking at the sky");
    }

    @Test
    void anItemGivesItsAbilitiesBestReachFirst() {
        List<TravelAbility> both = TravelAbility.of(new TeleportItem(0, 12, 23, 61, 90));
        assertEquals(List.of("Etherwarp", "Instant Transmission"), both.stream().map(TravelAbility::name).toList());
        assertEquals(1, TravelAbility.of(new TeleportItem(0, 12, 23, 0, 0)).size());
    }
}
