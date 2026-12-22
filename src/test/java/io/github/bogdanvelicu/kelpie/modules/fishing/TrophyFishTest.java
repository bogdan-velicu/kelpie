package io.github.bogdanvelicu.kelpie.modules.fishing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrophyFishTest {
    private static TrophyFish.Caught caught(String fish, String tier) {
        return new TrophyFish.Caught(fish, tier);
    }

    @Test
    void readsTheCatchLine() {
        assertEquals(caught("Skeleton Fish", "BRONZE"), TrophyFish.parse("TROPHY FISH! You caught a Skeleton Fish BRONZE."));
        assertEquals(caught("Obfuscated-1", "SILVER"), TrophyFish.parse("♔ TROPHY FISH! You caught an Obfuscated-1 SILVER!"));
        assertEquals(caught("Steaming-Hot Flounder", "GOLD"),
                TrophyFish.parse("\ue0a1 Trophy Fish! You caught a Steaming-Hot Flounder Gold"));
        assertEquals(caught("Golden Fish", "DIAMOND"), TrophyFish.parse("TROPHY FISH! You caught a Golden Fish DIAMOND."));
        assertEquals(caught("Lavahorse", "BRONZE"), TrophyFish.parse("TROPHY FISH! You caught your first Lavahorse (BRONZE)!"));
        assertEquals(caught("Blobfish", ""), TrophyFish.parse("TROPHY FISH! You caught a Blobfish."));
    }

    @Test
    void otherLinesAreNotCatches() {
        assertNull(TrophyFish.parse("[MVP+] Somebody: TROPHY FISH! You caught a Skeleton Fish BRONZE."));
        assertNull(TrophyFish.parse("GOOD CATCH! You caught 3 Magmafish."));
        assertNull(TrophyFish.parse("TROPHY FISH! Talk to Odger."));
        assertFalse(TrophyFish.isLine("From Somebody: trophy fish"));
        assertTrue(TrophyFish.isLine("TROPHY FISH! Talk to Odger."));
    }

    @Test
    void sameWordingWhateverTheFish() {
        assertEquals(TrophyFish.wording("TROPHY FISH! You caught a Skeleton Fish BRONZE."),
                TrophyFish.wording("TROPHY FISH! You caught a Blobfish GOLD."));
    }

    @Test
    void whatThePlayerTyped() {
        assertTrue(TrophyFish.matches("skeleton fish", "Skeleton Fish"));
        assertTrue(TrophyFish.matches("Steaming Hot Flounder", "Steaming-Hot Flounder"));
        assertFalse(TrophyFish.matches("", "Skeleton Fish"));
        assertFalse(TrophyFish.matches("Skeleton Fish", "Soul Fish"));
        assertEquals(TrophyFish.SKELETON_FISH, TrophyFish.find("Skeleton"));
        assertNull(TrophyFish.find("fish"), "could be several");
        assertNull(TrophyFish.find("Salmon"));
    }

    @Test
    void whereAndHowTheyBite() {
        assertEquals(List.of(), TrophyFish.SKELETON_FISH.problems("Burning Desert", "Magma Rod", true));
        assertEquals(List.of(), TrophyFish.SKELETON_FISH.problems("Dragontail Townsquare", "Magma Rod", true));
        assertEquals(List.of("Skeleton Fish only bites in the Burning Desert or Dragontail, and you are in Scarleton."),
                TrophyFish.SKELETON_FISH.problems("Scarleton", "Magma Rod", true));
        assertEquals(1, TrophyFish.VANILLE.problems("", "Starter Lava Rod", true).size());
        assertEquals(1, TrophyFish.VANILLE.problems("", "Magma Rod", false).size());
        assertEquals(List.of(), TrophyFish.VANILLE.problems("", "Salty Starter Lava Rod", false));
        assertEquals(2, TrophyFish.FLYFISH.problems("Scarleton", "Magma Rod", false).size(), "the place, and the height to see to");
        assertEquals(20_000, TrophyFish.SLUGFISH.holdMs());
        assertEquals(0, TrophyFish.SKELETON_FISH.holdMs());
    }
}
