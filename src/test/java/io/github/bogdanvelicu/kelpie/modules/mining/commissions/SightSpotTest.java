package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.ReportReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From a run that mined mithril for minutes beside five titanium blocks, none with an open side towards the player. */
class SightSpotTest {
    private static final double REACH = 4.5;
    private static final List<BlockPos> TITANIUM = List.of(new BlockPos(41, 202, -19), new BlockPos(40, 202, -18),
            new BlockPos(39, 200, -17), new BlockPos(41, 199, -16), new BlockPos(40, 203, -19));

    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    @Test
    void stepsToWhereTheTitaniumCanBeSeen() throws Exception {
        ReportReplay r = ReportReplay.read(Path.of(SightSpotTest.class.getResource("/veins/titanium-out-of-sight.txt").toURI()));
        Vec3 eye = r.player().add(0, 1.62, 0);
        assertTrue(TITANIUM.stream().allMatch(b -> b.closerToCenterThan(eye, REACH - 0.2)), "all near enough");
        assertEquals(0, CommissionMacroBase.inSight(r.world(), TITANIUM, eye, REACH), "none in sight");

        Set<BlockPos> bad = new HashSet<>();
        BlockPos spot = CommissionMacroBase.sightSpot(r.world(), TITANIUM, r.player(), REACH, bad);
        assertNotNull(spot);
        Vec3 there = Vec3.atBottomCenterOf(spot);
        assertTrue(CommissionMacroBase.inSight(r.world(), TITANIUM, there.add(0, 1.62, 0), REACH) >= 1);
        assertTrue(there.distanceTo(r.player()) < 8, "a few steps, not " + spot);
        bad.add(spot);
        assertNotEquals(spot, CommissionMacroBase.sightSpot(r.world(), TITANIUM, r.player(), REACH, bad), "another one once that failed");
    }
}
