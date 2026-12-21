package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The shipped zone map in the real Mines (the Bobby cache, where there is one). */
class ZoneMapMinesTest {
    @Test
    void theUpperMinesVeinOverTheQuarryIsTheQuarrys() throws Exception {
        Mc.boot();
        var cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache);
        ZoneMap m = new ZoneMap("Dwarven Mines");
        m.read(new InputStreamReader(ZoneMap.class.getResourceAsStream("/assets/kelpie/zones/dwarven_mines.zones"),
                StandardCharsets.UTF_8), false);
        // Chosen for "Upper Mines Mithril", 27 blocks from the Upper Mines point
        assertEquals("Abandoned Quarry", m.zoneAt(w::state, -135, 155, -31, 0).zone());
        assertEquals("Abandoned Quarry", m.zoneAt(w::state, -133, 157, -31, 0).zone());
        assertEquals("Upper Mines", m.zoneAt(w::state, -130, 174, -50, 0).zone());
        assertEquals("Upper Mines", m.zoneAt(w::state, -140, 177, -41, 0).zone());
    }
}
