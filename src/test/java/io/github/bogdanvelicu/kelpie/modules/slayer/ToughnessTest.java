package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToughnessTest {
    private final Toughness t = new Toughness();

    @Test
    void oneThatLivesIsSneakedForAndTheNextOfItsKindIsNot() {
        t.died("Fanatic");
        assertFalse(t.sneaks("Fanatic", -1));
        assertFalse(t.sneaks("Fanatic", 200));
        assertTrue(t.sneaks("Fanatic", 500));
        t.lived("Fanatic");
        assertFalse(t.sneaks("Fanatic", -1));
    }

    @Test
    void aKindThatKeepsLivingIsSneakedForFromTheStartUntilItDiesAtOnce() {
        t.lived("Extremist");
        t.lived("Extremist");
        assertTrue(t.sneaks("Extremist", -1));
        t.died("Extremist");
        assertFalse(t.sneaks("Extremist", -1));
    }
}
