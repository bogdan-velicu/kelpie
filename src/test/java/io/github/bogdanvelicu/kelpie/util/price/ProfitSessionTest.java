package io.github.bogdanvelicu.kelpie.util.price;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class ProfitSessionTest {
    private static final Map<String, Double> PRICES = Map.of("FTX_3070", 30_000.0, "ROUGH_SAPPHIRE_GEM", 4.0, "FLAWED_SAPPHIRE_GEM", 300.0);
    private static final Map<String, String> IDS = Map.of("Rough Sapphire Gemstone", "ROUGH_SAPPHIRE_GEM",
            "Flawed Sapphire Gemstone", "FLAWED_SAPPHIRE_GEM");

    private static ProfitSession.Summary sum(ProfitSession s, long now) {
        return s.summary(now, IDS::get, id -> PRICES.containsKey(id) ? OptionalDouble.of(PRICES.get(id)) : OptionalDouble.empty());
    }

    @Test
    void addsInventoryAndSackGains() {
        ProfitSession s = new ProfitSession();
        s.gain("FTX_3070", 2, false, 0);
        s.gain("Rough Sapphire Gemstone", 160, true, 30_000);
        s.gain("Rough Sapphire Gemstone", -160, true, 60_000); // compacted into flawed
        s.gain("Flawed Sapphire Gemstone", 2, true, 60_000);
        s.gain("ROUGH_SAPPHIRE_GEM", 10, false, 90_000); // in the inventory: the same item as the sack's
        s.gain("minecraft:arrow", 5, false, 90_000);
        var sum = sum(s, 120_000);
        assertEquals(60_000 + 600 + 40, sum.total(), 1e-6);
        assertEquals("FTX_3070", sum.lines().get(0).item());
        assertEquals(10, sum.lines().stream().filter(l -> l.item().equals("ROUGH_SAPPHIRE_GEM")).findFirst().orElseThrow().count());
        assertEquals(0, sum.unpriced());
        assertEquals(120_000, sum.activeMs());
        assertEquals(sum.total() * 30, sum.perHour(), 1e-6);
    }

    @Test
    void longPausesCountAsAMinute() {
        ProfitSession s = new ProfitSession();
        s.gain("FTX_3070", 1, false, 0);
        s.gain("FTX_3070", 1, false, 3_600_000);
        assertEquals(2 * 60_000, s.activeMs(3_600_000 + 10 * 60_000));
    }

    @Test
    void unknownItemsAreListedWithoutAPrice() {
        ProfitSession s = new ProfitSession();
        s.gain("Mystery Thing", 3, true, 0);
        s.gain("ODD_ITEM", 1, false, 0);
        var sum = sum(s, 30_000);
        assertEquals(2, sum.unpriced());
        assertEquals(0, sum.total());
        assertTrue(Double.isNaN(sum.perHour()), "under a minute");
    }

    @Test
    void coins() {
        assertEquals("950", ProfitSession.coins(950));
        assertEquals("12.3k", ProfitSession.coins(12_345));
        assertEquals("4.57M", ProfitSession.coins(4_567_000));
        assertEquals("1.20B", ProfitSession.coins(1.2e9));
    }
}
