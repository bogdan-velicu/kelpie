package io.github.bogdanvelicu.kelpie.modules.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The mining tool picked from the hotbar ({@link MiningCommon#best}, {@link MiningCommon#read}). */
class ToolPickTest {
    @Test
    void readsSpeedPowerAndFuelFromLore() {
        MiningCommon.Tool t = MiningCommon.read(3, List.of("Breaking Power 9", "", "Damage: +60", "Mining Speed: +1,575",
                "Mining Fortune: +125", "", "Fuel: 2,940/3,000"));
        assertEquals(new MiningCommon.Tool(3, 1575, 9, 2940), t);
        assertEquals(new MiningCommon.Tool(0, 0, 0, -1), MiningCommon.read(0, List.of("A plain pickaxe")));
    }

    @Test
    void fastestStrongEnoughToolWithFuelWins() {
        var gauntlet = new MiningCommon.Tool(1, 1200, 9, -1);
        var drill = new MiningCommon.Tool(2, 1800, 8, 1000);
        var pick = new MiningCommon.Tool(4, 600, 5, -1);
        assertEquals(2, MiningCommon.best(List.of(gauntlet, drill, pick), 0), "fastest");
        assertEquals(1, MiningCommon.best(List.of(gauntlet, drill, pick), 9), "the server asked for Breaking Power 9");
        var empty = new MiningCommon.Tool(2, 1800, 8, 0);
        assertEquals(1, MiningCommon.best(List.of(gauntlet, empty, pick), 0), "a drill out of fuel is skipped");
        assertEquals(1, MiningCommon.best(List.of(gauntlet, pick), 10), "none strong enough: still the strongest-fastest");
        assertEquals(-1, MiningCommon.best(List.of(), 0));
    }

    @Test
    void aBetterToolInTheInventoryReplacesTheHotbarsBest() {
        var gauntlet = new MiningCommon.Tool(6, 1200, 9, -1);
        var drill = new MiningCommon.Tool(20, 1800, 8, 1000);
        assertArrayEquals(new int[] {20, 6}, MiningCommon.upgrade(List.of(gauntlet), List.of(drill), 3, 0));
        assertNull(MiningCommon.upgrade(List.of(gauntlet), List.of(drill), 3, 9), "the gauntlet is needed for power 9");
        assertArrayEquals(new int[] {20, 3}, MiningCommon.upgrade(List.of(), List.of(drill), 3, 0), "into an empty slot");
        assertNull(MiningCommon.upgrade(List.of(), List.of(drill), -1, 0), "no room");
        assertNull(MiningCommon.upgrade(List.of(new MiningCommon.Tool(2, 1800, 8, 1000)),
                List.of(new MiningCommon.Tool(12, 1200, 9, -1)), 3, 0), "the best is already on the hotbar");
    }
}
