package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FightReaderTest {
    private static final Vec3 ME = new Vec3(0, 64, 0);
    private static final Vec3 EYE = new Vec3(0, 65.6, 0);
    private static final Vec3 LOOK = new Vec3(0, 0, 1);

    private final List<String> log = new ArrayList<>();
    private final FightReader reader = new FightReader("Tester", 4, Set.of(), log::add);

    static Thing thing(int id, String type, String name, double x, double y, double z, String item) {
        return new Thing(id, type, name, new Vec3(x, y, z), new Vec3(x, y, z), item, false, null);
    }

    /** A boss of mob, name and owner, ids from {@code id} on. */
    static List<Thing> boss(int id, String says, String owner, double x, double z) {
        return List.of(thing(id, "enderman", "", x, 64, z, ""),
                thing(id + 1, "armor_stand", "☠ Voidgloom Seraph IV " + says, x, 67, z, ""),
                thing(id + 3, "armor_stand", "Spawned by: " + owner, x, 66.5, z, ""));
    }

    private void see(long tick, List<Thing> things) {
        reader.update(tick, things, List.of(), ME, EYE, LOOK, 64);
    }

    private Fight fight(long tick) {
        return reader.fight(tick, null, Fight.Kit.NONE, ME, 0, at -> true, to -> null);
    }

    @Test
    void takesTheOwnBossAmongOthers() {
        List<Thing> all = new ArrayList<>(boss(10, "100 Hits", "Other", 3, 0));
        all.addAll(boss(20, "60 Hits", "Tester", 4, 0)); // inside the other one, nearly
        all.addAll(boss(30, "5M❤", "Third", 4.5, 0));
        see(1, all);
        assertEquals(20, reader.body());
        assertEquals(60, reader.hits());
        assertEquals(Fight.Phase.SHIELD, reader.phase());
        assertTrue(log.stream().noneMatch(l -> l.contains("Tester") || l.contains("Other")), "no names in the log");
    }

    @Test
    void neverTakesAnothersHoweverNear() {
        for (int t = 0; t < 200; t++) {
            see(t, boss(10, "100 Hits", "Other", 1, 0));
        }
        assertFalse(reader.found());
        assertEquals(-1, reader.body());
    }

    @Test
    void anothersMobUnderTheOwnTagIsNotTheOwnBoss() {
        List<Thing> all = new ArrayList<>(boss(10, "20 Hits", "Other", 6, 0));
        all.addAll(boss(20, "60 Hits", "Tester", 3, 0));
        see(1, all);
        assertEquals(20, reader.body());
        // It teleports to the other one: its tag is there already, its mob is drawn on the way.
        List<Thing> parted = new ArrayList<>(boss(10, "20 Hits", "Other", 6, 0));
        parted.addAll(boss(20, "60 Hits", "Tester", 6.2, 0));
        parted.set(3, thing(20, "enderman", "", 3, 64, 0, ""));
        see(2, parted);
        assertEquals(-1, reader.body());
        parted.set(3, thing(20, "enderman", "", 6.2, 64, 0, ""));
        see(3, parted);
        assertEquals(20, reader.body());
    }

    @Test
    void withoutOwnerLinesItWaitsAndTakesTheOnlyOne() {
        List<Thing> one = boss(10, "100 Hits", "Tester", 3, 0).subList(0, 2);
        see(0, one);
        assertFalse(reader.found());
        see(10, one);
        assertTrue(reader.found());
    }

    @Test
    void anothersLineIsNotTakenForTheOwnBosssWhileTheyStandInEachOther() {
        List<Thing> all = new ArrayList<>(boss(10, "20 Hits", "Other", 3, 0));
        all.addAll(boss(20, "100 Hits", "Tester", 3.5, 0).subList(0, 2)); // no line of its own
        for (int t = 0; t < 30; t++) {
            see(t, all);
        }
        assertEquals(20, reader.body());
    }

    @Test
    void itIsFoundThoughThePlayerWalkedOffMeanwhile() {
        see(0, boss(10, "100 Hits", "Tester", 8.4, 0).subList(0, 2));
        see(5, boss(10, "100 Hits", "Tester", 12.9, 0).subList(0, 2)); // on Hypixel this began the wait anew
        see(10, boss(10, "100 Hits", "Tester", 12.6, 0).subList(0, 2));
        assertTrue(reader.found());
    }

    @Test
    void aLineThatComesLaterPutsItRight() {
        for (int t = 0; t <= 10; t++) {
            see(t, boss(10, "100 Hits", "Other", 3, 0).subList(0, 2));
        }
        assertTrue(reader.found());
        see(11, boss(10, "100 Hits", "Other", 3, 0));
        see(12, boss(10, "100 Hits", "Other", 3, 0));
        assertFalse(reader.found());
    }

    @Test
    void oneThatWasFarOffWhenItCameIsNotTaken() {
        see(0, boss(10, "100 Hits", "Other", 20, 0).subList(0, 2));
        for (int t = 1; t < 100; t++) {
            see(t, boss(10, "100 Hits", "Other", 3, 0).subList(0, 2));
        }
        assertFalse(reader.found());
    }

    /** As recorded: it came where the miniboss had died, with the player 18 blocks on already, and no line ever. */
    @Test
    void itIsTheOneThatCameWhereTheLastMobDied() {
        FightReader r = new FightReader("Tester", 4, Set.of(), List.of(new Vec3(18, 64, 0)), log::add);
        for (int t = 0; t < 40; t++) {
            List<Thing> all = new ArrayList<>(boss(30, "80 Hits", "Other", 6, 0).subList(0, 2)); // a passing one, just seen
            if (t >= 15) {
                all.addAll(boss(10, "100 Hits", "Tester", t < 20 ? 18.6 : 1, 0).subList(0, 2));
            }
            r.update(t, all, List.of(), ME, EYE, LOOK, 64);
            if (t == 9) {
                assertFalse(r.found());
            }
        }
        assertEquals(10, r.body(), "took the passing one");
    }

    @Test
    void oneWithAnothersNameIsNotTakenEvenThere() {
        FightReader r = new FightReader("Tester", 4, Set.of(), List.of(new Vec3(18, 64, 0)), log::add);
        for (int t = 0; t < 40; t++) {
            r.update(t, boss(10, "100 Hits", "Other", 18, 0), List.of(), ME, EYE, LOOK, 64);
        }
        assertFalse(r.found());
    }

    @Test
    void lasersAreSeenByWhatItSitsOnAndTheBeamsByTheGuardians() {
        see(0, boss(10, "175M❤", "Tester", 5, 0));
        assertEquals(Fight.Phase.DAMAGE, reader.phase());
        List<Thing> sits = new ArrayList<>(boss(10, "175M❤", "Tester", 5, 0));
        sits.set(0, new Thing(10, "enderman", "", new Vec3(5, 65, 0), new Vec3(5, 67, 0), "", true, null));
        see(1, sits);
        assertEquals(Fight.Phase.LASER, reader.phase());
        assertEquals(41, fight(1).beams().from());
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(30 + 90 * i);
            sits.add(new Thing(50 + i, "guardian", "", new Vec3(5, 65, 0), new Vec3(5, 65, 0), "", false,
                    new Vec3(5 - Math.sin(a) * 18, 65, Math.cos(a) * 18)));
        }
        see(60, sits);
        double first = net.minecraft.util.Mth.positiveModulo(fight(60).beams().yaw(), 90);
        assertEquals(30, first, 1e-6);
        for (int t = 61; t < 80; t++) {
            see(t, boss(10, "175M❤", "Tester", 5, 0));
        }
        assertEquals(Fight.Phase.DAMAGE, reader.phase());
    }

    @Test
    void theLasersOfAnotherBossSayNothingAboutTheOwn() {
        see(0, boss(10, "175M❤", "Tester", 5, 0));
        List<Thing> sits = new ArrayList<>(boss(10, "175M❤", "Tester", 5, 0));
        sits.set(0, new Thing(10, "enderman", "", new Vec3(5, 65, 0), new Vec3(5, 67, 0), "", true, null));
        for (int i = 0; i < 4; i++) { // eight blocks off, turning since long before
            double a = Math.toRadians(23 + 90 * i);
            sits.add(new Thing(70 + i, "guardian", "", new Vec3(13, 65, 0), new Vec3(13, 65, 0), "", false,
                    new Vec3(13 - Math.sin(a) * 18, 65, Math.cos(a) * 18)));
        }
        for (int t = 1; t < 30; t++) {
            see(t, sits);
        }
        assertEquals(0, net.minecraft.util.Mth.positiveModulo(fight(30).beams().yaw(), 90), 1e-6);
        assertEquals(41, fight(30).beams().from());
    }

    /** As recorded with several players on one boss: down to a third of its health within a second of sitting down. */
    @Test
    void aShieldThatComesWhileItSitsDoesNotEndTheLasers() {
        see(0, boss(10, "110M❤", "Tester", 5, 0));
        List<Thing> sits = new ArrayList<>(boss(10, "103M❤", "Tester", 5, 0));
        sits.set(0, new Thing(10, "enderman", "", new Vec3(5, 65, 0), new Vec3(5, 67, 0), "", true, null));
        for (int t = 1; t < 15; t++) {
            see(t, sits);
        }
        for (int t = 15; t < 38; t++) { // up again and about, no guardians yet
            see(t, boss(10, "89 Hits", "Tester", 5 + t % 3, 2));
            assertEquals(Fight.Phase.LASER, reader.phase(), "tick " + t);
        }
        for (int t = 38; t < 165; t++) {
            List<Thing> all = new ArrayList<>(boss(10, "89 Hits", "Tester", 8, 3));
            for (int i = 0; i < 4; i++) {
                all.add(new Thing(50 + i, "guardian", "", new Vec3(5, 65, 0), new Vec3(5, 65, 0), "", false, null));
            }
            see(t, all);
            assertEquals(Fight.Phase.LASER, reader.phase(), "tick " + t);
        }
        assertEquals(new Vec3(5, 65, 0).x, fight(100).beams().centre().x, 1.5);
        assertEquals(38, fight(100).beams().from());
        for (int t = 165; t < 180; t++) {
            see(t, boss(10, "86 Hits", "Tester", 5, 0));
        }
        assertEquals(Fight.Phase.SHIELD, reader.phase());
        assertEquals(1, fight(180).shields(), "one shield, counted once");
        assertEquals(1 / 3.0, fight(180).health(), 1e-6, "the last shield comes at a third");
    }

    /** The boss stands behind the head, and shots at it pass the head's edge: that does not make the head go. */
    @Test
    void aHeadTheAimOnlyPassesIsStillToBeLookedAt() {
        see(0, boss(10, "60M❤", "Tester", 0, 9));
        Vec3 look = new Vec3(0, -0.28 / 4, 1).normalize();
        boolean asked = false;
        for (int t = 1; t < 100; t++) {
            List<Thing> all = new ArrayList<>(boss(10, "60M❤", "Tester", 0, 9));
            all.add(thing(40, "armor_stand", "", 0, 65.6, 4, "player_head"));
            reader.update(t, all, List.of(), ME, EYE, look, 64);
            assertEquals(1, fight(t).heads().size(), "given up at tick " + t);
            assertEquals(65.6, fight(t).heads().getFirst().at().y, 1e-6, "at another height at tick " + t);
            asked |= t > 20 && fight(t).heads().getFirst().looked() < Brain.GAZE;
        }
        assertTrue(asked, "taken for looked at all the time");
    }

    /** Looks that are broken off before the head can go say nothing about its height; only whole ones do. */
    @Test
    void onlyAWholeLookSaysThatAHeadIsAtAnotherHeight() {
        see(0, boss(10, "60M❤", "Tester", 0, 9));
        List<Thing> all = new ArrayList<>(boss(10, "60M❤", "Tester", 0, 9));
        all.add(thing(40, "armor_stand", "", 0, 65.6, 4, "player_head"));
        Vec3 on = new Vec3(0, 65.6, 4).subtract(EYE).normalize();
        int t = 1;
        for (; t < 200; t++) {
            reader.update(t, all, List.of(), ME, EYE, t % 9 == 0 ? new Vec3(1, 0, 0) : on, 64);
            assertEquals(1, fight(t).heads().size(), "given up at tick " + t);
            assertEquals(65.6, fight(t).heads().getFirst().at().y, 1e-6, "at another height at tick " + t);
        }
        for (int end = t + 20; t < end; t++) {
            reader.update(t, all, List.of(), ME, EYE, on, 64);
        }
        reader.update(t++, all, List.of(), ME, EYE, new Vec3(1, 0, 0), 64);
        reader.update(t, all, List.of(), ME, EYE, new Vec3(1, 0, 0), 64);
        assertEquals(66.0, fight(t).heads().getFirst().at().y, 1e-6, "not higher after a whole look");
    }

    @Test
    void withoutGuardiansAShieldDoesNotWaitForBeamsForEver() {
        List<Thing> sits = new ArrayList<>(boss(10, "103M❤", "Tester", 5, 0));
        sits.set(0, new Thing(10, "enderman", "", new Vec3(5, 65, 0), new Vec3(5, 67, 0), "", true, null));
        see(0, sits);
        for (int t = 1; t < 90; t++) {
            see(t, boss(10, "89 Hits", "Tester", 5, 0));
        }
        assertEquals(Fight.Phase.SHIELD, reader.phase());
    }

    @Test
    void seenByTheGuardiansOnlyTheBeamsAreThereAlready() {
        see(0, boss(10, "175M❤", "Tester", 5, 0));
        List<Thing> all = new ArrayList<>(boss(10, "175M❤", "Tester", 5, 0));
        all.add(new Thing(50, "guardian", "", new Vec3(5, 65, 0), new Vec3(5, 65, 0), "", false, null));
        see(1, all);
        assertEquals(Fight.Phase.LASER, reader.phase());
        assertEquals(1, fight(1).beams().from());
    }

    @Test
    void theBeamsBeginWhenTheirGuardiansAppear() {
        see(0, boss(10, "175M❤", "Tester", 5, 0));
        List<Thing> sits = new ArrayList<>(boss(10, "175M❤", "Tester", 5, 0));
        sits.set(0, new Thing(10, "enderman", "", new Vec3(5, 65, 0), new Vec3(5, 67, 0), "", true, null));
        for (int t = 1; t < 46; t++) {
            see(t, sits);
        }
        for (int i = 0; i < 4; i++) { // what they aim at is not known here
            sits.add(new Thing(50 + i, "guardian", "", new Vec3(5, 65, 0), new Vec3(5, 65, 0), "", false, null));
        }
        see(46, sits);
        see(47, sits);
        assertEquals(46, fight(47).beams().from());
    }

    @Test
    void countsHowLongAHeadIsLookedAt() {
        List<Thing> all = new ArrayList<>(boss(10, "50M❤", "Tester", 3, 0));
        all.add(thing(40, "armor_stand", "", 0, 65.6, 4, "player_head"));
        for (int t = 0; t < 5; t++) {
            see(t, all);
        }
        assertEquals(5, fight(5).heads().getFirst().looked());
        reader.update(5, all, List.of(), ME, EYE, new Vec3(1, 0, 0), 64);
        assertEquals(0, fight(5).heads().getFirst().looked());
    }

    @Test
    void headsFromBeforeAreNotTheBosss() {
        List<Thing> all = new ArrayList<>(boss(10, "150M❤", "Tester", 3, 0));
        all.add(thing(40, "armor_stand", "", 0, 65.6, 4, "player_head"));
        see(0, all);
        List<Thing> later = new ArrayList<>(boss(10, "50M❤", "Tester", 3, 0));
        later.add(all.getLast());
        see(1, later);
        assertTrue(fight(1).heads().isEmpty());
    }
}
