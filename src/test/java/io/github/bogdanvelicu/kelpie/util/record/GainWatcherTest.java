package io.github.bogdanvelicu.kelpie.util.record;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class GainWatcherTest {
    @Test
    void onlyMoreCounts() {
        assertEquals(Map.of("FTX_3070", 1, "NEW", 3),
                GainWatcher.gained(Map.of("FTX_3070", 2, "GONE", 4), Map.of("FTX_3070", 3, "NEW", 3)));
    }
}
