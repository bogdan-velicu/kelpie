package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ZoneMapTest {
    static BlockState air;
    static BlockState stone;

    @BeforeAll
    static void boot() {
        Mc.boot();
        air = Blocks.AIR.defaultBlockState();
        stone = Blocks.STONE.defaultBlockState();
    }

    /**
     * Two caves (x 0..9 and x 14..23, y 100..103, z 0..3) behind a 4-block stone wall (x 10..13), joined by a
     * long tunnel round the far end (z 20..21) so they are far apart on foot and close in a straight line.
     */
    static final BlockSnapshot.Lookup CAVES = (x, y, z) -> {
        boolean inY = y >= 100 && y <= 103;
        boolean caveA = x >= 0 && x <= 9 && z >= 0 && z <= 3;
        boolean caveB = x >= 14 && x <= 23 && z >= 0 && z <= 3;
        boolean legA = x >= 0 && x <= 1 && z >= 0 && z <= 21;
        boolean legB = x >= 22 && x <= 23 && z >= 0 && z <= 21;
        boolean link = z >= 20 && z <= 21 && x >= 0 && x <= 23;
        return inY && (caveA || caveB || legA || legB || link) ? air : stone;
    };

    @Test
    void aBlockBehindAWallBelongsToTheCaveItFaces() {
        ZoneMap m = new ZoneMap("test");
        m.put(4, 100, 1, "Upper Mines", 0); // stood in cave A
        m.put(20, 100, 1, "Abandoned Quarry", 0); // stood in cave B
        // the wall's face toward cave B: 3 blocks from cave A's open space in a straight line, still B's
        assertEquals("Abandoned Quarry", m.zoneAt(CAVES, 13, 101, 1, 1).zone());
        assertEquals("Upper Mines", m.zoneAt(CAVES, 10, 101, 1, 1).zone());
        // nearer to A in a straight line than to the B spot, but only reachable through B's side
        assertEquals("Abandoned Quarry", m.zoneAt(CAVES, 15, 101, 2, 1).zone());
    }

    @Test
    void unknownWhenNothingIsKnownNearby() {
        ZoneMap m = new ZoneMap("test");
        m.put(4, 100, 1, "Upper Mines", 0);
        // cave B: the only way to cave A is the long tunnel, past MAX_STEPS cells
        assertNull(m.zoneAt(CAVES, 18, 101, 1, 1));
    }

    @Test
    void positionsReachedJustBeforeTheSidebarChangesAreNotLearned() {
        ZoneMap m = new ZoneMap("test");
        int t = 0;
        for (int x = 0; x < 40; x++) {
            m.observe(x, 100, 0, "Upper Mines", t++); // well inside: kept
        }
        for (int i = 0; i < ZoneMap.HOLD_TICKS + 1; i++) {
            m.observe(40, 100, 0, "Upper Mines", t++);
        }
        // walks into the quarry; the sidebar still says Upper Mines for 10 ticks
        for (int x = 41; x < 51; x++) {
            m.observe(x, 100, 0, "Upper Mines", t++);
        }
        for (int i = 0; i < ZoneMap.HOLD_TICKS + 5; i++) {
            m.observe(51, 100, 0, "Abandoned Quarry", t++);
        }
        assertEquals("Upper Mines", m.knownAt(10, 100, 0));
        assertEquals("Upper Mines", m.knownAt(40, 100, 0));
        assertNull(m.knownAt(46, 100, 0), "reached under the stale zone");
        assertEquals("Abandoned Quarry", m.knownAt(51, 100, 0));
    }

    @Test
    void savedAndReadBack() throws Exception {
        ZoneMap m = new ZoneMap("test");
        m.put(4, 100, 1, "Upper Mines", 0);
        m.put(-20, 150, -7, "Rampart's Quarry", 0);
        StringWriter w = new StringWriter();
        m.write(w, m.cells());
        ZoneMap r = new ZoneMap("test");
        r.put(0, 0, 0, "Lava Springs", 0); // ids differ in the reader: names are mapped
        r.read(new StringReader(w.toString()), false);
        assertEquals("Upper Mines", r.knownAt(5, 101, 0));
        assertEquals("Rampart's Quarry", r.knownAt(-19, 151, -8));
        assertEquals("Lava Springs", r.knownAt(1, 1, 1));
    }
}
