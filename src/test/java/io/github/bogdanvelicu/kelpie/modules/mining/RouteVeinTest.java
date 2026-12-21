package io.github.bogdanvelicu.kelpie.modules.mining;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which ore belongs to a waypoint ({@link RouteVein}). */
class RouteVeinTest {
    private static Set<BlockPos> row(int from, int to, int z) {
        Set<BlockPos> s = new HashSet<>();
        for (int x = from; x <= to; x++) {
            s.add(new BlockPos(x, 64, z));
        }
        return s;
    }

    @Test
    void theVeinIsFollowedOutOfReachButNotToAnotherOne() {
        Set<BlockPos> vein = row(2, 5, 0);
        vein.addAll(row(7, 12, 0)); // x 6 is mined just now
        Set<BlockPos> ore = new HashSet<>(vein);
        ore.addAll(row(2, 12, 7)); // another vein, near but apart
        ore.addAll(row(13, 30, 0)); // the same one, too far to be this waypoint's
        Set<BlockPos> got = RouteVein.of(ore, new Vec3(0.5, 65.6, 0.5), 5.5);
        vein.addAll(row(13, 15, 0));
        assertEquals(vein, got);
    }

    @Test
    void nothingInReachIsNoVein() {
        assertEquals(Set.of(), RouteVein.of(row(8, 12, 0), new Vec3(0.5, 65.6, 0.5), 5.5));
    }
}
