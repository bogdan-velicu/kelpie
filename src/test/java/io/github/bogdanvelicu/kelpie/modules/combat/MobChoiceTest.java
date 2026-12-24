package io.github.bogdanvelicu.kelpie.modules.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MobChoiceTest {
    private static final double NONE = Double.POSITIVE_INFINITY;

    @Test
    void theNearestOnFootIsPicked() {
        assertEquals(1, MobChoice.pick(new double[] {20, 9, 14}, -1));
    }

    @Test
    void oneFarAwayOrOutOfReachIsLeftToTheRound() {
        assertEquals(-1, MobChoice.pick(new double[] {MobChoice.DETOUR + 1, NONE}, -1));
    }

    @Test
    void aClearlyNearerOneIsGoneForInstead() {
        assertEquals(1, MobChoice.pick(new double[] {20, 5}, 0));
        assertEquals(0, MobChoice.pick(new double[] {10, 8}, 0), "a little nearer is no reason to turn round");
    }

    @Test
    void theOneBeingGoneForMayMoveOffALittle() {
        assertEquals(0, MobChoice.pick(new double[] {MobChoice.DETOUR + 5}, 0));
        assertEquals(-1, MobChoice.pick(new double[] {MobChoice.LOST + 1}, 0));
        assertEquals(-1, MobChoice.pick(new double[] {NONE}, 0));
    }
}
