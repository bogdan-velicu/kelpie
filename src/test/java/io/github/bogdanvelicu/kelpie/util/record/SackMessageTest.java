package io.github.bogdanvelicu.kelpie.util.record;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SackMessageTest {
    @Test
    void readsTheHoverText() {
        assertEquals(Map.of("Control Switch", 1, "Rough Sapphire Gemstone", 1280, "Hard Stone", -64), SackMessage.items(List.of(
                "Added items:\n  +1 Control Switch (Crystal Hollows Sack)\n  +1,280 Rough Sapphire Gemstone (Gemstone Sack)\n\n"
                        + "This message can be disabled in the settings.",
                "Removed items:\n  -64 Hard Stone (Mining Sack)")));
    }

    @Test
    void anItemInTwoTextsAddsUp() {
        assertEquals(Map.of("Coal", 2), SackMessage.items(List.of("+5 Coal (Mining Sack)", "-3 Coal (Mining Sack)")));
    }

    @Test
    void knowsTheMessage() {
        assertTrue(SackMessage.matches("[Sacks] +5 items. (Last 30s.)"));
        assertFalse(SackMessage.matches("Somebody: [Sacks] +5 items."));
    }
}
