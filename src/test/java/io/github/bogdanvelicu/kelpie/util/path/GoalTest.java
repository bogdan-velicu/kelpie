package io.github.bogdanvelicu.kelpie.util.path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoalTest {
    /** An NPC's box at the Upper Mines Emissary (-132,174,-50), reach 3 - 0.8. */
    private final Goal npc = Goal.inReachOf(-132.3, 174, -50.3, -131.7, 175.95, -49.7, 2.2);

    @Test
    void inReachOfAcceptsSpotsNextToTheNpc() {
        assertTrue(npc.isEnd(-132, 174, -49));
        assertTrue(npc.isEnd(-131, 174, -50));
        assertEquals(0, npc.heuristic(-132, 174, -49));
    }

    @Test
    void inReachOfRejectsTheSpotTheMacroStoppedAt() {
        // Stood at -129.5 174 -48.5, the NPC just out of reach.
        assertFalse(npc.isEnd(-130, 174, -48));
        assertTrue(npc.heuristic(-130, 174, -48) > 0);
        assertFalse(npc.isEnd(-132, 179, -48)); // far above it
    }
}
