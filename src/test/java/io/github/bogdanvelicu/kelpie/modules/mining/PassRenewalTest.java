package io.github.bogdanvelicu.kelpie.modules.mining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.modules.mining.PassRenewal.Line;
import org.junit.jupiter.api.Test;

class PassRenewalTest {
    @Test
    void readsHypixelsLines() {
        assertEquals(Line.EXPIRING, PassRenewal.read("Your pass to the  Crystal Hollows will expire in 1 minute"));
        assertEquals(Line.LAST_SECONDS, PassRenewal.read("§cYou have §e10s§c remaining on your pass."));
        assertEquals(Line.LAST_SECONDS, PassRenewal.read("§cYou have §e2s§c remaining on your pass."));
        assertEquals(Line.BOUGHT, PassRenewal.read("You purchased a new pass for 10,000 Coins"));
        assertEquals(Line.NONE, PassRenewal.read("§eClick to buy a new pass for §610,000 Coins"));
        assertEquals(Line.NONE, PassRenewal.read("[VIP] someone: your pass to the crystal hollows will expire in 1 minute lol"));
    }

    @Test
    void buysOnceAtTheWarningAndOnceMoreAtMost() {
        assertTrue(PassRenewal.shouldBuy(Line.EXPIRING, 0, 1_000, 50_000));
        assertFalse(PassRenewal.shouldBuy(Line.LAST_SECONDS, 1, 20, 50_000), "the last seconds come every second");
        assertTrue(PassRenewal.shouldBuy(Line.LAST_SECONDS, 1, 1_000, 50_000));
        assertFalse(PassRenewal.shouldBuy(Line.LAST_SECONDS, 2, 1_000, 50_000));
        assertFalse(PassRenewal.shouldBuy(Line.NONE, 0, 1_000, 50_000));
    }

    @Test
    void notWithoutTheCoins() {
        assertFalse(PassRenewal.shouldBuy(Line.EXPIRING, 0, 1_000, 9_999));
        assertTrue(PassRenewal.shouldBuy(Line.EXPIRING, 0, 1_000, 10_000));
        assertTrue(PassRenewal.shouldBuy(Line.EXPIRING, 0, 1_000, -1), "purse unknown");
    }
}
