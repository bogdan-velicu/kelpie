package io.github.bogdanvelicu.kelpie.modules.solvers;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Stakes cost and bottle choice, on lore as the table shows it. */
class AutoExperimentsTest {
    @Test
    void readsTheStakesCost() {
        assertEquals(30, AutoExperiments.levelsCost(List.of("Requires: Enchanting XL", "", "Starting cost: 30 XP Levels",
                "", "Click to play!")));
        assertEquals(1500, AutoExperiments.levelsCost(List.of("Starting cost: 1,500 XP Levels")));
        assertEquals(0, AutoExperiments.levelsCost(List.of("Click to play!")));
    }

    @Test
    void picksTheCheapestBottleThatReachesTheCost() {
        List<List<String>> shop = Arrays.asList(
                null,
                List.of("Level When Applied: 12", "Click to purchase!"),
                List.of("Level When Applied: 25", "Click to purchase!"),
                List.of("Level When Applied: 41", "Click to purchase!"),
                null);
        assertEquals(2, AutoExperiments.chooseBottle(shop, 10, 20));
        assertEquals(3, AutoExperiments.chooseBottle(shop, 10, 60)); // none reaches: the biggest step
        assertEquals(-1, AutoExperiments.chooseBottle(shop, 45, 60)); // none raises the level
    }
}
