package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Times and counts as in recorded tier IV quests. */
class SpawnWatchTest {
    private static final String FANATIC = "[Lv183] Voidling Fanatic 0/750k❤";
    private static final String RADICAL = "[Lv448] Voidling Radical 0/15M❤";

    private final SpawnWatch watch = new SpawnWatch();

    private void shows(double done, double goal, long from, long to) {
        for (long t = from; t <= to; t += 50) {
            watch.sidebar(done, goal, 4, t);
        }
    }

    @Test
    void theGoalChangesWithTheMobKilledLast() {
        shows(17, 31, 0, 1_000);
        assertEquals(15, watch.killsLeft());
        shows(2, 4, 1_050, 2_000); // rounded down in units of a miniboss: nothing was lost
        assertEquals(15, watch.killsLeft());
        shows(29, 31, 2_050, 3_000);
        assertEquals(2, watch.killsLeft());
    }

    /** The quest starts as "0 of 22,000 Combat XP" and goes on as "1/32 Kills": kills counted in one unit are no 687 of the other. */
    @Test
    void aQuestThatHasJustBegunIsNotNearlyDone() {
        shows(0, 22_000, 0, 1_000);
        watch.killed(FANATIC, 1_000);
        shows(0, 22_000, 1_050, 1_500);
        shows(1, 32, 1_550, 2_500);
        assertEquals(31, watch.killsLeft());
        assertFalse(watch.due(2_500));
        assertFalse(watch.told(2_500), "somebody else's");
    }

    @Test
    void aKillTheSidebarHasIsNotCountedTwice() {
        shows(29, 31, 0, 2_000);
        watch.killed(FANATIC, 2_000);
        shows(29, 31, 2_050, 2_900);
        assertEquals(1, watch.killsLeft());
        shows(30, 31, 2_950, 3_500);
        assertEquals(1, watch.killsLeft());
    }

    @Test
    void norOneTheSidebarHadFirst() {
        shows(20, 31, 0, 2_000);
        shows(21, 31, 2_050, 2_100);
        int left = watch.killsLeft();
        watch.killed(FANATIC, 2_200);
        assertEquals(left, watch.killsLeft());
        watch.killed(FANATIC, 2_300);
        assertEquals(left - 1, watch.killsLeft());
    }

    @Test
    void aMinibossIsWorthAQuarter() {
        shows(20, 32, 0, 2_000);
        watch.killed(RADICAL, 2_000);
        assertEquals(4, watch.killsLeft());
    }

    /** No count stops the farming: what is known of it is a kill or so off. */
    @Test
    void onlyTheGameSaysThatItComes() {
        shows(31, 32, 0, 2_000);
        watch.killed(FANATIC, 2_000);
        assertFalse(watch.due(2_050));
        assertTrue(watch.told(2_100));
        assertFalse(watch.told(2_150), "known already");
        assertTrue(watch.due(2_600));
    }

    /** What was heard was for another's: half a second after it falls silent the farming goes on. */
    @Test
    void aBossThatDoesNotComeIsNotWaitedFor() {
        shows(28, 30, 0, 2_000);
        for (long t = 2_000; t <= 3_000; t += 50) {
            watch.told(t);
        }
        assertTrue(watch.due(3_400));
        assertFalse(watch.due(3_550));
    }

    @Test
    void theNextQuestStartsFromTheBeginning() {
        shows(31, 32, 0, 1_000);
        shows(0, 32, 1_050, 2_000);
        assertEquals(32, watch.killsLeft());
    }
}
