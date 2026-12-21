package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks.Target;
import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningBlocksTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    private static int rank(Target t, String block) {
        return rank(t.ranks(), block);
    }

    private static int rank(Map<MiningBlocks.Kind, Integer> ranks, String block) {
        Block b = MiningBlocks.parseBlockId(block);
        return ranks.entrySet().stream().filter(e -> e.getKey().blocks().contains(b))
                .mapToInt(Map.Entry::getValue).findFirst().orElse(0);
    }

    @Test
    void mithrilIsOrderedByHardness() {
        // Block strengths 500, 800, 1500; titanium 2000.
        List<String> soft = List.of("gray_wool", "prismarine", "light_blue_wool");
        var softest = Target.MITHRIL.ranks(false, false);
        var hardest = Target.MITHRIL.ranks(true, false);
        var titaniumSoftest = Target.TITANIUM.ranks(false, false);
        var titaniumHardest = Target.TITANIUM.ranks(true, false);
        for (int i = 1; i < soft.size(); i++) {
            assertTrue(rank(softest, soft.get(i - 1)) > rank(softest, soft.get(i)));
            assertTrue(rank(hardest, soft.get(i - 1)) < rank(hardest, soft.get(i)));
            assertTrue(rank(titaniumSoftest, soft.get(i - 1)) > rank(titaniumSoftest, soft.get(i)));
            assertTrue(rank(titaniumHardest, soft.get(i - 1)) < rank(titaniumHardest, soft.get(i)));
        }
        assertEquals(rank(hardest, "gray_wool"), rank(hardest, "cyan_terracotta"));
        assertEquals(0, rank(hardest, "polished_diorite"));
        assertTrue(rank(titaniumSoftest, "polished_diorite") > rank(titaniumSoftest, "gray_wool"));
        assertTrue(rank(titaniumHardest, "polished_diorite") > rank(titaniumHardest, "light_blue_wool"));
    }

    @Test
    void umberAndTungstenRankAlike() {
        assertEquals(rank(Target.UMBER_AND_TUNGSTEN, "clay"), rank(Target.UMBER_AND_TUNGSTEN, "smooth_red_sandstone"));
        assertTrue(rank(Target.UMBER_AND_TUNGSTEN, "clay") > rank(Target.UMBER_AND_TUNGSTEN, "terracotta"));
        assertEquals(0, rank(Target.UMBER_AND_TUNGSTEN.ranks(false, true), "infested_cobblestone"));
        assertEquals(0, rank(Target.UMBER.ranks(false, true), "brown_terracotta"));
    }

    @Test
    void clayComesBeforeInfestedCobblestone() {
        assertTrue(rank(Target.TUNGSTEN, "clay") > rank(Target.TUNGSTEN, "infested_cobblestone"));
        assertTrue(rank(Target.TUNGSTEN, "infested_cobblestone") > 0);
        assertTrue(rank(Target.TUNGSTEN.ranks(false, true), "clay") > 0);
        assertEquals(0, rank(Target.TUNGSTEN.ranks(false, true), "infested_cobblestone"));
    }

    @Test
    void everyFormOfAnOreIsMined() {
        for (String colour : List.of("orange", "purple", "blue", "brown", "lime", "magenta", "black", "white", "green",
                "red", "light_blue", "yellow")) {
            assertTrue(rank(Target.GEMSTONES, colour + "_stained_glass") > 0, colour);
            assertTrue(rank(Target.GEMSTONES, colour + "_stained_glass_pane") > 0, colour + " pane");
        }
        assertTrue(rank(Target.PURE_ORES, "gold_block") > 0);
        assertTrue(rank(Target.PURE_ORES, "raw_gold_block") > 0);
        assertTrue(rank(Target.UMBER.ranks(false, true), "smooth_red_sandstone") > 0);
    }

    @Test
    void aChoiceThatDoesNotApplyChangesNothing() {
        for (Target t : Target.values()) {
            if (!t.hasMithril()) {
                assertEquals(t.ranks(), t.ranks(true, false), t.name());
            }
            if (!t.hasBestBlocks()) {
                assertEquals(t.ranks(), t.ranks(false, true), t.name());
            }
        }
    }

    @Test
    void plainStoneIsNeverMined() {
        for (Target t : Target.values()) {
            assertEquals(0, rank(t, "stone"), t.name());
        }
    }

    @Test
    void namesNarrowATarget() {
        assertEquals(12, MiningBlocks.named(Target.GEMSTONES.ranks(), List.of()).size());
        Map<MiningBlocks.Kind, Integer> two = MiningBlocks.named(Target.GEMSTONES.ranks(), List.of("ruby", " Topaz "));
        assertEquals(Set.of(MiningBlocks.gemstone("Ruby"), MiningBlocks.gemstone("Topaz")), two.keySet());
        assertTrue(MiningBlocks.named(Target.PURE_ORES.ranks(), List.of("Bronze")).isEmpty());
    }

    @Test
    void noBlockBelongsToTwoOresOfATarget() {
        for (Target t : Target.values()) {
            Set<Block> seen = new HashSet<>();
            for (MiningBlocks.Kind k : t.ranks().keySet()) {
                assertFalse(k.blocks().isEmpty(), k.name());
                for (Block b : k.blocks()) {
                    assertTrue(seen.add(b), t + ": " + b);
                }
            }
            assertEquals(t == Target.CUSTOM, seen.isEmpty());
        }
    }
}
