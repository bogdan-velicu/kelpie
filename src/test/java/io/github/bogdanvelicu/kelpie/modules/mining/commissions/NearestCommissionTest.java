package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which commission the macro does first ({@link CommissionMacroBase#nearest}). */
class NearestCommissionTest {
    @BeforeAll
    static void registries() {
        Mc.boot();
    }

    private static CommissionMacroBase.Task area(String name, BlockPos at) {
        return new CommissionMacroBase.Task(name, Map.of(), null, at, null, at);
    }

    @Test
    void theClosestCommissionWinsOverTabOrder() {
        var far = area("Far Miner", new BlockPos(200, 150, 200));
        var here = area("Here Miner", new BlockPos(10, 150, 0));
        assertEquals(here, CommissionMacroBase.nearest(List.of(far, here), new BlockPos(0, 150, 0)));
    }

    @Test
    void insideTwoAreasKeepsTabOrder() {
        var a = area("A", new BlockPos(5, 150, 0));
        var b = area("B", new BlockPos(0, 150, 5));
        assertEquals(a, CommissionMacroBase.nearest(List.of(a, b), new BlockPos(0, 150, 0)));
    }

    @Test
    void huntsCountWhereTheirMobLives() {
        var goblins = new CommissionMacroBase.Task("Goblin Slayer", null, "Goblin", null, null);
        var near = area("Near Miner", new BlockPos(0, 150, 60));
        // The Goblin Burrows are ~200 blocks away; the mining area is ~60.
        assertEquals(near, CommissionMacroBase.nearest(List.of(goblins, near), new BlockPos(0, 150, 0)));
        assertEquals(goblins, CommissionMacroBase.nearest(List.of(near, goblins), new BlockPos(-120, 150, 114)));
        // Golden Goblins appear anywhere.
        var golden = new CommissionMacroBase.Task("Golden Goblin Slayer", null, "Golden Goblin", null, null);
        assertEquals(goblins, CommissionMacroBase.nearest(List.of(golden, goblins), new BlockPos(0, 150, 0)),
                "a hunt with no known home comes after one with a home, however far");
        var anywhere = new CommissionMacroBase.Task("Mithril Miner", Map.of(), null, null, null);
        assertEquals(anywhere, CommissionMacroBase.nearest(List.of(near, anywhere), new BlockPos(0, 150, 0)),
                "mining with no place is done right here");
        assertNull(CommissionMacroBase.nearest(List.of(), BlockPos.ZERO));
    }

    @Test
    void aMobInSightIsAsCloseAsItIs() {
        // Star Sentries next to the player, yet Lava Springs Titanium across the map was chosen.
        var sentries = new CommissionMacroBase.Task("Star Sentry Puncher", null, "Star Sentry", null, null);
        var lava = area("Lava Springs Titanium", new BlockPos(60, 197, -15));
        BlockPos at = new BlockPos(-70, 162, -31);
        assertEquals(lava, CommissionMacroBase.nearest(List.of(lava, sentries), at), "nothing in sight: a known place first");
        assertEquals(sentries, CommissionMacroBase.nearest(List.of(lava, sentries), at,
                mob -> mob.equals("Star Sentry") ? at.offset(6, 0, 3) : null));
    }

    @Test
    void eventCommissionsAndTheirEvents() {
        assertEquals(io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.DOUBLE_POWDER,
                CommissionsMacro.eventOf("2x Mithril Powder Collector"));
        assertEquals(io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.RAFFLE, CommissionsMacro.eventOf("Lucky Raffle"));
        assertEquals(io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.GOBLIN_RAID, CommissionsMacro.eventOf("Goblin Raid Slayer"));
        assertNull(CommissionsMacro.eventOf("Mithril Miner"));
        assertNull(CommissionsMacro.eventOf("Goblin Slayer"));
    }

    @Test
    void theGoblinCheapestToReachIsHuntedNotTheNearestInALine() {
        var at = new net.minecraft.world.phys.Vec3(0, 100, 0);
        // 8 blocks away but behind a wall, against 12 away in plain sight
        double hidden = CommissionMacroBase.huntCost(at, new net.minecraft.world.phys.Vec3(8, 100, 0), false);
        double seen = CommissionMacroBase.huntCost(at, new net.minecraft.world.phys.Vec3(12, 100, 0), true);
        org.junit.jupiter.api.Assertions.assertTrue(seen < hidden);
        // 6 up costs more than 6 down
        org.junit.jupiter.api.Assertions.assertTrue(CommissionMacroBase.huntCost(at, new net.minecraft.world.phys.Vec3(5, 106, 0), true)
                > CommissionMacroBase.huntCost(at, new net.minecraft.world.phys.Vec3(5, 94, 0), true));
    }

    @Test
    void aFarTargetIsReplannedForLess() {
        assertEquals(2.5, io.github.bogdanvelicu.kelpie.modules.common.Engage.replanMove(3), 1e-9);
        assertEquals(6, io.github.bogdanvelicu.kelpie.modules.common.Engage.replanMove(18), 1e-9);
    }

    @Test
    void aGenericMiningCommissionIsMinedAlongside() {
        var cliff = new BlockPos(30, 130, 30);
        var titanium = new CommissionMacroBase.Task("Cliffside Veins Titanium",
                Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.TITANIUM, 4), null, null, null, cliff);
        var mithril = new CommissionMacroBase.Task("Mithril Miner",
                Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.LOW_MITHRIL, 1), null, null, null, null);
        var elsewhere = new CommissionMacroBase.Task("Lava Springs Mithril",
                Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.HIGH_MITHRIL, 3), null, null, null,
                new BlockPos(60, 200, -20));
        var both = CommissionMacroBase.alongside(titanium, List.of(titanium, mithril, elsewhere), cliff);
        assertEquals("Cliffside Veins Titanium", both.commission());
        assertEquals(Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.TITANIUM, 4,
                io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.LOW_MITHRIL, 1), both.kinds());
        assertEquals(cliff, both.area());
        // nothing to add: the task itself
        org.junit.jupiter.api.Assertions.assertSame(titanium, CommissionMacroBase.alongside(titanium, List.of(titanium), cliff));
    }

    @Test
    void aZoneCommissionGoesBeforeTheGenericOneOfTheSameOre() {
        var ti = Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.TITANIUM, 4);
        var generic = new CommissionMacroBase.Task("Titanium Miner", ti, null, null, null, null);
        var rampart = new CommissionMacroBase.Task("Rampart's Quarry Titanium", ti, null, null, null, new BlockPos(-110, 150, -30));
        var mithrilZone = new CommissionMacroBase.Task("Lava Springs Mithril",
                Map.of(io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.HIGH_MITHRIL, 3), null, null, null, new BlockPos(60, 200, -20));
        var at = new BlockPos(0, 150, 0);
        List<CommissionMacroBase.Task> all = List.of(generic, rampart, mithrilZone);
        assertEquals("Titanium Miner", CommissionMacroBase.nearest(all, at).commission());
        var chosen = CommissionMacroBase.preferZone(generic, all, at);
        assertEquals("Rampart's Quarry Titanium", chosen.commission());
        // a generic one with no zone of its ore stays
        org.junit.jupiter.api.Assertions.assertSame(generic, CommissionMacroBase.preferZone(generic, List.of(generic, mithrilZone), at));
    }

    @Test
    void everyMobWithAFixedHomeHasAHuntArea() {
        for (String c : List.of("Goblin Slayer", "Glacite Walker Slayer", "Treasure Hoarder Puncher")) {
            String mob = DwarvenCommissionsMacro.mobFor(c);
            org.junit.jupiter.api.Assertions.assertNotNull(CommissionMacroBase.huntArea(mob), c + ": nowhere to look for a " + mob);
        }
    }
}
