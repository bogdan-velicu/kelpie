package io.github.bogdanvelicu.kelpie.util.path;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** The teleport distance is the item's own: 8 blocks, one more with each Transmission Tuner in it. */
class TeleportItemTest {
    private static List<String> lore(int range, boolean ether) {
        List<String> l = new ArrayList<>();
        if (ether) {
            l.addAll(List.of("Ability: Ether Transmission  SNEAK RIGHT CLICK", "Teleport to your targeted block up to " + (49 + range) + " blocks away.",
                    "Soulflow Cost: 1", "Mana Cost: 180", ""));
        }
        l.addAll(List.of("Ability: Instant Transmission  RIGHT CLICK", "Teleport " + range + " blocks ahead of you and",
                "gain +50 Speed for 3 seconds.", "Mana Cost: 45"));
        return l;
    }

    @Test
    void readsHowFarItGoes() {
        for (int range = 8; range <= 12; range++) {
            TeleportItem plain = TeleportItem.parse(3, lore(range, false));
            assertEquals(range, plain.instantRange());
            assertEquals(45, plain.instantMana());
            assertFalse(plain.hasEtherwarp());
            TeleportItem ether = TeleportItem.parse(3, lore(range, true));
            assertEquals(range, ether.instantRange());
            assertEquals(49 + range, ether.etherRange());
            assertEquals(180, ether.etherMana());
        }
    }

    /** As a real one reads: the line with the range is broken inside "up to". */
    @Test
    void readsARangeBrokenOverTwoLines() {
        TeleportItem t = TeleportItem.parse(1, List.of("Reduces the ability mana cost of this", "item by 50%.", "",
                "Ability: Instant Transmission RIGHT CLICK", "Teleport 12 blocks ahead of you and", "gain +50  Speed for 3 seconds.", "Mana Cost: 23", "",
                "Ability: Ether Transmission SNEAK RIGHT CLICK", "Teleport to your targeted block up", "to 61 blocks away.", "Soulflow Cost: 1",
                "Mana Cost: 90", "", "* Co-op Soulbound *", "EPIC SWORD"));
        assertEquals(new TeleportItem(1, 12, 23, 61, 90), t);
    }
}
