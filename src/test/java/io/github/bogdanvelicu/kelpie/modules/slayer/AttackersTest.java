package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.bogdanvelicu.kelpie.modules.slayer.FightReaderTest.thing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttackersTest {
    private static final Vec3 ME = new Vec3(0, 64, 0);
    /**
     * How far (blocks) an Enderman was from a player going round the boss, every other tick: a tier IV fight on Hypixel in
     * which it was left alone, and hit the player until they died.
     */
    private static final double[] FOLLOWED = {
            6.8, 6.8, 6.1, 5.4, 4.9, 4.4, 4.2, 4.1, 4.1, 3.9, 4.2, 4.7, 4.9, 4.5, 3.9, 3.5, 3.1, 2.6, 2.9, 3.1,
            3.2, 3.5, 3.8, 4.2, 4.7, 5.5, 5.8, 6.1, 6.7, 6.7, 6.6, 5.9, 4.9, 3.7, 2.6, 1.5, 0.8, 1.3, 2.5, 3.5,
            4.7, 5.9, 7.0, 8.0, 8.5, 9.0, 8.9, 9.1, 8.8, 8.1, 7.0, 5.9, 4.5, 3.7, 2.4, 2.8, 3.2, 4.3, 5.7, 7.1,
            8.3, 9.4, 10.2, 11.0, 11.3, 11.3, 10.8, 9.9, 8.9, 7.7, 6.4, 5.0, 3.6, 2.7, 2.7, 3.6, 4.9, 6.4, 7.9, 9.2,
            10.2, 10.7, 11.0, 10.5, 10.3, 9.5};

    private final Set<Integer> mine = new java.util.HashSet<>();
    private final Set<Integer> struck = new java.util.HashSet<>();
    private final Attackers attackers = new Attackers("Tester", mine::contains, struck::contains, l -> { });

    /** An angry one that looks at the player. */
    private static List<Thing> mob(int id, String tag, double far) {
        return List.of(new Thing(id, "enderman", "", new Vec3(far, 64, 0), new Vec3(far, 66.5, 0), "", false, null, true, new Vec3(-1, 0, 0)), thing(id + 1, "armor_stand", tag, far, 67, 0, ""));
    }

    private int see(long tick, List<Thing> things) {
        return attackers.update(tick, things, ME, -1, id -> false);
    }

    @Test
    void theOneThatFollowedThePlayerIsSeenInTime() {
        int found = -1;
        for (int t = 0; t < 2 * FOLLOWED.length && found < 0; t++) {
            if (see(t, mob(10, "[Lv200] Voidling Extremist 8M/8M❤", FOLLOWED[t / 2])) == 10) {
                found = t;
            }
        }
        assertTrue(found >= 0 && found < 60, "seen after " + found + " ticks");
    }

    @Test
    void oneThatOnlyPassesIsLeftAlone() {
        for (int t = 0; t < 200; t++) {
            double far = Math.abs(t - 100) * 0.4 + 2; // past the player at walking pace
            assertEquals(-1, see(t, mob(10, "[Lv183] Voidling Fanatic 750k/750k❤", far)));
        }
    }

    private static final String FANATIC = "[Lv183] Voidling Fanatic 750k/750k❤";

    private static List<Thing> enderman(int id, double far, boolean angry, Vec3 look) {
        return List.of(new Thing(id, "enderman", "", new Vec3(far, 64, 0), new Vec3(far, 66.5, 0), "", false, null, angry, look),
                thing(id + 1, "armor_stand", FANATIC, far, 67, 0, ""));
    }

    @Test
    void oneThatOnlyStandsThereIsLeftAlone() {
        for (int t = 0; t < 200; t++) {
            assertEquals(-1, see(t, enderman(10, 2, false, new Vec3(-1, 0, 0))));
        }
    }

    @Test
    void onlyTheAngryOnesCount() {
        for (int t = 1; t < 200; t++) { // walks up to the player and stays
            assertEquals(-1, see(t, enderman(10, Math.max(2, 9 - 0.2 * t), false, new Vec3(-1, 0, 0))));
        }
    }

    @Test
    void anAngryOneCountsWhenItLooksAtThePlayer() {
        for (int t = 0; t < 100; t++) {
            assertEquals(-1, see(t, enderman(10, 2, true, new Vec3(1, 0, 0))), "after somebody else");
        }
        int found = -1;
        for (int t = 100; t < 120 && found < 0; t++) {
            found = see(t, enderman(10, 2, true, new Vec3(-1, 0, 0))) == 10 ? t : -1;
        }
        assertTrue(found > 0, "never seen");
    }

    @Test
    void oneThatCannotBeHitIsLeftSoon() {
        struck.add(10);
        int left = -1;
        for (int t = 0; t < 200 && left < 0; t++) {
            left = see(t, mob(10, FANATIC, 2)) < 0 ? t : -1;
        }
        assertTrue(left > 40 && left < 80, "left after " + left + " ticks");
    }

    /** Hit just before the boss came, and calm: it does nothing to the player. */
    @Test
    void oneHitBeforeThatIsNotAngryIsLeftAlone() {
        struck.add(10);
        for (int t = 0; t < 100; t++) {
            assertEquals(-1, see(t, enderman(10, 2, false, new Vec3(-1, 0, 0))));
        }
    }

    @Test
    void oneHitBeforeCountsAtOnceAndStaysThroughATeleport() {
        struck.add(10);
        assertEquals(10, see(0, mob(10, "[Lv183] Voidling Fanatic 750k/750k❤", 7)));
        assertEquals(10, see(1, mob(10, "[Lv183] Voidling Fanatic 750k/750k❤", 11)));
        assertEquals(10, see(2, List.of(mob(10, "", 5).getFirst())), "its tag comes later");
        assertEquals(-1, see(3, mob(10, "[Lv183] Voidling Fanatic 0/750k❤", 5)), "it is dead");
    }

    @Test
    void onlyTheOwnMinibosses() {
        String tag = "[Lv448] Voidling Radical 15M/15M❤";
        for (int t = 0; t < 100; t++) {
            assertEquals(-1, see(t, mob(10, tag, 2)), "nobody's");
            List<Thing> theirs = new ArrayList<>(mob(20, tag, 2));
            theirs.add(thing(22, "armor_stand", "Spawned by: Other", 2, 66.5, 0, ""));
            assertEquals(-1, see(t, theirs));
        }
        mine.add(10);
        assertEquals(10, see(100, mob(10, tag, 10)));
        List<Thing> own = new ArrayList<>(mob(30, tag, 3));
        own.add(thing(32, "armor_stand", "Spawned by: Tester", 3, 66.5, 0, ""));
        assertEquals(30, see(101, own));
    }

    @Test
    void neverABoss() {
        struck.add(10);
        for (int t = 0; t < 100; t++) {
            assertEquals(-1, see(t, FightReaderTest.boss(10, "100 Hits", "Other", 2, 0)));
        }
    }

    @Test
    void itGivesUpAfterAWhile() {
        struck.add(10);
        List<Thing> mob = mob(10, "[Lv200] Voidling Extremist 8M/8M❤", 5);
        for (int t = 0; t <= Attackers.LIMIT; t++) {
            assertEquals(10, see(t, mob));
        }
        assertEquals(-1, see(Attackers.LIMIT + 1, mob));
        assertEquals(-1, see(Attackers.LIMIT + 100, mob));
    }
}
