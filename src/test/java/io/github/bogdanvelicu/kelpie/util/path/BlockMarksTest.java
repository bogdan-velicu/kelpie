package io.github.bogdanvelicu.kelpie.util.path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class BlockMarksTest {
    /** A building's rare blocks from corner (x, y, z), some of them gone, with others of the same kinds around. */
    private static BlockMarks building(long plan, int x, int y, int z, double gone, long lobby) {
        Random at = new Random(plan), here = new Random(lobby);
        Map<String, List<int[]>> out = new HashMap<>();
        for (int kind = 0; kind < 12; kind++) {
            List<int[]> of = new ArrayList<>();
            for (int i = 0; i < 25; i++) {
                int[] b = {x + at.nextInt(130), y + at.nextInt(50), z + at.nextInt(130)};
                if (here.nextDouble() >= gone) {
                    of.add(b);
                }
            }
            for (int i = 0; i < 15; i++) {
                of.add(new int[] {500 + here.nextInt(300), 60 + here.nextInt(100), 500 + here.nextInt(300)});
            }
            out.put("kind" + kind, of);
        }
        return new BlockMarks(out);
    }

    @Test
    void theSameBuildingIsFoundInAnotherLobby() {
        BlockMarks first = BlockMarks.read(building(1, 560, 80, 580, 0, 10).kept().write());
        assertArrayEquals(new int[] {110, -4, 44}, first.shiftTo(building(1, 670, 76, 624, 0.5, 11)), "half of it seen");
        assertArrayEquals(new int[] {0, 0, 0}, first.shiftTo(building(1, 560, 80, 580, 0, 10)));
    }

    @Test
    void aWideAreaNeedsMoreOfIt() {
        BlockMarks first = building(1, 560, 80, 580, 0, 10).kept();
        assertArrayEquals(new int[] {110, -4, 44}, first.shiftIn(building(1, 670, 76, 624, 0.5, 11)));
        BlockMarks little = building(1, 670, 76, 624, 0.9, 11);
        assertArrayEquals(new int[] {110, -4, 44}, first.shiftTo(little));
        assertNull(first.shiftIn(little), "a tenth of it may be chance");
    }

    @Test
    void anotherBuildingIsNotTakenForIt() {
        BlockMarks first = building(1, 560, 80, 580, 0, 10).kept();
        assertTrue(first.size() > 100 && first.size() <= BlockMarks.KEPT);
        assertNull(first.shiftTo(building(2, 670, 76, 624, 0, 11)));
        assertNull(first.shiftTo(new BlockMarks(Map.of())));
    }
}
