package io.github.bogdanvelicu.kelpie.util.world;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which chunks are really there: the game keeps showing some that the server has taken back. */
class SentChunksTest {
    private final Object world = new Object();

    @AfterEach
    void clear() {
        SentChunks.arrived(new Object(), 1000, 1000);
    }

    @Test
    void aChunkTheServerTookBackIsNotThere() {
        SentChunks.arrived(world, 4, -4);
        assertTrue(SentChunks.has(world, 4, -4));
        assertFalse(SentChunks.has(world, 5, -4));
        SentChunks.takenBack(4, -4);
        assertFalse(SentChunks.has(world, 4, -4));
    }

    @Test
    void sentAgainItMayBeAnother() {
        SentChunks.arrived(world, 4, -4);
        int first = SentChunks.arrival(4, -4);
        assertEquals(first, SentChunks.arrival(4, -4));
        SentChunks.arrived(world, 4, -4);
        assertNotEquals(first, SentChunks.arrival(4, -4));
    }

    @Test
    void anotherWorldStartsEmpty() {
        SentChunks.arrived(world, 1, 1);
        Object next = new Object();
        assertFalse(SentChunks.has(next, 1, 1));
        SentChunks.arrived(next, 2, 2);
        assertFalse(SentChunks.has(next, 1, 1));
        assertTrue(SentChunks.has(next, 2, 2));
    }
}
