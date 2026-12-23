package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrainTest {
    private static final Vec3 HOME = new Vec3(0, 64, 0);
    private static final Vec3 BOSS = new Vec3(3, 64, 0);
    private static final Fight.Kit ALL = new Fight.Kit(true, true, true, true);

    private Fight.Phase phase = Fight.Phase.DAMAGE;
    private int phaseTicks = 10;
    private int hits = -1;
    private int shields = 1;
    private double health = 1;
    private double speed = 0.4;
    private int boost;
    private Fight.Kit kit = Fight.Kit.NONE;
    private List<Glyphs.Glyph> glyphs = List.of();
    private List<Fight.Head> heads = List.of();
    private Beams beams;
    private Function<Vec3, Fight.Hop> hop = to -> null;

    private Brain.Plan decide() {
        Fight.Me me = new Fight.Me(HOME, Vec3.ZERO, HOME.add(0, 1.6, 0), new Vec3(1, 0, 0), health, speed, boost, 20, true, 2.6, 1);
        return Brain.decide(new Fight(100, phase, phaseTicks, 4, 0.3, hits, shields, BOSS, glyphs, heads, beams, me, kit, HOME, 2,
                at -> true, hop));
    }

    private static Glyphs.Glyph beacon(double x, int left) {
        return new Glyphs.Glyph(Glyphs.Where.PLACED, new Vec3(x, 64, 0), left);
    }

    @Test
    void theFeetGoToTheBeaconWhileTheEyesStayOnAHead() {
        glyphs = List.of(beacon(-8, 80));
        heads = List.of(new Fight.Head(1, new Vec3(0, 65, 5), 0));
        Brain.Plan p = decide();
        assertEquals(new Vec3(-8, 64, 0), p.goal());
        assertNotNull(p.gaze());
        assertFalse(p.attack());
    }

    @Test
    void itGoesOnHittingOnTheWayToABeacon() {
        glyphs = List.of(beacon(-8, 80));
        assertTrue(decide().attack());
    }

    @Test
    void theWandComesBeforeTheInstantHeal() {
        kit = ALL;
        health = 0.2;
        assertEquals(Brain.Use.WAND, decide().use());
        kit = new Fight.Kit(false, true, true, true); // the wand works already
        assertEquals(Brain.Use.BURST, decide().use());
        health = 0.35;
        assertNotEquals(Brain.Use.BURST, decide().use(), "the wand is enough");
    }

    @Test
    void withVitalityToSpareTheInstantHealHelpsTheWand() {
        health = 0.45;
        kit = new Fight.Kit(false, true, false, false, false, true);
        assertEquals(Brain.Use.BURST, decide().use());
        kit = new Fight.Kit(true, true, false, false, false, true);
        assertEquals(Brain.Use.WAND, decide().use(), "the wand first");
        health = 0.55;
        kit = new Fight.Kit(false, true, false, false, false, true);
        assertNotEquals(Brain.Use.BURST, decide().use());
    }

    @Test
    void withVitalityToSpareTheWandComesSooner() {
        health = 0.8;
        kit = new Fight.Kit(true, true, false, false, false);
        assertNotEquals(Brain.Use.WAND, decide().use());
        kit = new Fight.Kit(true, true, false, false, true);
        assertEquals(Brain.Use.WAND, decide().use());
    }

    @Test
    void aBossNearlyDeadIsNotLeftForSomethingElse() {
        Fight.Me me = new Fight.Me(HOME, Vec3.ZERO, HOME.add(0, 1.6, 0), new Vec3(1, 0, 0), 0.8, 0.4, 0, 20, true, 2.6, 1);
        for (double left : new double[]{0.3, 0.05}) {
            Fight f = new Fight(100, phase, 10, 4, left, hits, shields, BOSS, glyphs, heads, beams, me, kit, HOME, 2, at -> true, hop)
                    .against(new Vec3(-2, 64, 0));
            assertEquals(left > 0.1, Brain.decide(f).foe());
        }
    }

    @Test
    void itSneaksWhileDamagingOnly() {
        assertTrue(sneaks());
        phase = Fight.Phase.SHIELD;
        assertFalse(sneaks());
        phase = Fight.Phase.DAMAGE;
        glyphs = List.of(beacon(-8, 80));
        assertFalse(sneaks());
    }

    private boolean sneaks() {
        Fight.Me me = new Fight.Me(HOME, Vec3.ZERO, HOME.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.4, 0, 20, true, 2.6, 1);
        Fight f = new Fight(100, phase, 10, 4, 0.3, hits, shields, BOSS, glyphs, heads, beams, me, kit, HOME, 2, at -> true, hop);
        return Brain.sneaks(f, Brain.decide(f));
    }

    @Test
    void itStartsWhileTheBeaconStillFlies() {
        glyphs = List.of(new Glyphs.Glyph(Glyphs.Where.FLYING, new Vec3(-8, 64, 0), 100));
        assertEquals(new Vec3(-8, 64, 0), decide().goal());
    }

    @Test
    void teleportsOnlyWhereThatIsFaster() {
        hop = to -> new Fight.Hop(0, 0, to, 6);
        glyphs = List.of(beacon(-12, 80));
        kit = ALL;
        health = 0.2;
        Brain.Plan far = decide();
        assertNotNull(far.hop());
        assertEquals(Brain.Use.NONE, far.use(), "nothing takes the hands from the teleport");
        glyphs = List.of(beacon(-3, 80));
        assertNull(decide().hop());
    }

    /**
     * As in a lost fight: a beacon ten blocks off with 4.7 s left, straight ahead, and beams turning between. In a straight
     * line it is as quick on foot, but nobody gets through there in a straight line.
     */
    @Test
    void teleportsToABeaconTheBeamsAreInTheWayOf() {
        hop = to -> new Fight.Hop(0, 0, to.add(1, 0, 0), 14);
        phase = Fight.Phase.LASER;
        speed = 0.757;
        int hops = 0;
        int blocked = 0;
        for (int began = 45; began < 90; began += 5) { // the beams are further round each time
            beams = Beams.since(BOSS, 64, began, 1);
            glyphs = List.of(beacon(10, 94));
            boolean straight = true;
            for (int t = 0; t < 14; t++) {
                straight &= !beams.threatens(HOME.add(0.757 * t, 0, 0), 102 + t);
            }
            blocked += straight ? 0 : 1;
            hops += !straight && decide().hop() != null ? 1 : 0;
        }
        assertTrue(blocked >= 6, "beams in the way " + blocked + " times");
        assertTrue(hops >= 3, "teleports in " + hops + " of " + blocked); // in the others a short wait or a bend is as quick
    }

    /** It is looked at while it still flies, when there is nothing to hit: then the teleport needs no more turning. */
    @Test
    void theEyesFollowABeaconWhileTheBossCannotBeHurt() {
        glyphs = List.of(new Glyphs.Glyph(Glyphs.Where.FLYING, new Vec3(-9, 64, 0), 100));
        phase = Fight.Phase.LASER;
        phaseTicks = 60;
        beams = Beams.since(BOSS, 64, 90, 1);
        assertNull(decide().eyes(), "nothing to teleport with");
        hop = to -> new Fight.Hop(0, 0, to, 14);
        assertEquals(new Vec3(-9, 64, 0), decide().eyes());
        heads = List.of(new Fight.Head(1, new Vec3(0, 65, 5), 0));
        assertNull(decide().eyes(), "a head comes first");
        heads = List.of();
        phase = Fight.Phase.DAMAGE;
        beams = null;
        assertNull(decide().eyes(), "it goes on hitting");
    }

    @Test
    void ofTwoBeaconsBothAreReachedWhenOneOrderAllowsIt() {
        // The near one first would leave no time for the far one.
        glyphs = List.of(beacon(4, 95), beacon(-10, 45));
        assertEquals(-10, decide().goal().x);
    }

    @Test
    void healsOverTimeFirstAndAtOnceWhenItIsTight() {
        kit = ALL;
        health = 0.65;
        assertEquals(Brain.Use.WAND, decide().use());
        health = 0.25;
        kit = new Fight.Kit(false, true, true, true);
        assertEquals(Brain.Use.BURST, decide().use());
        kit = new Fight.Kit(true, false, true, true);
        assertEquals(Brain.Use.WAND, decide().use());
    }

    @Test
    void theOrbWaitsForTheEndOfTheFirstHitPhase() {
        kit = ALL;
        phase = Fight.Phase.SHIELD;
        hits = 40;
        assertEquals(Brain.Use.SOULCRY, decide().use(), "its ferocity counts in a hit phase too");
        hits = 4;
        assertEquals(Brain.Use.NONE, decide().use(), "not for the last hits");
        hits = 40;
        assertEquals(Brain.Weapon.HITS, decide().weapon());
        phase = Fight.Phase.DAMAGE;
        hits = -1;
        assertEquals(Brain.Use.ORB, decide().use());
        kit = new Fight.Kit(true, true, false, true);
        assertEquals(Brain.Use.SOULCRY, decide().use());
        assertEquals(Brain.Weapon.DAMAGE, decide().weapon());
        phase = Fight.Phase.SHIELD;
        hits = 40;
        shields = 2;
        kit = ALL;
        assertEquals(Brain.Use.ORB, decide().use(), "one that ran out is put down again at once");
    }

    @Test
    void theHeadLookedAtIsFinishedFirstThenTheNext() {
        heads = List.of(new Fight.Head(1, new Vec3(5, 65, 0), 0), new Fight.Head(2, new Vec3(-5, 65, 0), 6));
        assertEquals(2, decide().gaze().id());
        heads = List.of(new Fight.Head(1, new Vec3(5, 65, 0), 0), new Fight.Head(2, new Vec3(-5, 65, 0), 16));
        assertEquals(1, decide().gaze().id());
    }

    @Test
    void atTheEdgeItTurnsRoundOnceAndGoesOnThatWay() {
        Vec3 boss = new Vec3(9, 64, 0);
        Vec3 pos = new Vec3(9, 64, 4); // round to the outside is further from the middle than it goes
        int orbit = 1;
        int turns = 0;
        Vec3 before = Vec3.ZERO;
        for (int t = 0; t < 40; t++) {
            Fight.Me me = new Fight.Me(pos, Vec3.ZERO, pos.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.4, 0, 20, true, 6, orbit);
            Brain.Plan p = Brain.decide(new Fight(100 + t, Fight.Phase.SHIELD, 10 + t, 4, 1, 90, 1, boss, List.of(), List.of(), null, me,
                    Fight.Kit.NONE, HOME, 0, at -> true, hop));
            orbit = p.orbit();
            Vec3 way = p.goal().subtract(pos);
            turns += way.dot(before) < 0 ? 1 : 0;
            before = way;
            pos = pos.add(way.normalize().scale(Math.min(way.length(), 0.4)));
        }
        assertTrue(turns <= 2, turns + " turns in two seconds");
    }

    /** With a bow ten blocks off, from {@code me} moving by {@code v}. */
    private Brain.Plan shooting(Vec3 pos, Vec3 v, Vec3 foe) {
        Fight.Me me = new Fight.Me(pos, v, pos.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.7, 0, 20, true, 10, 1);
        return Brain.decide(new Fight(100, Fight.Phase.SHIELD, 10, 4, 1, 90, 1, BOSS, glyphs, List.of(), null, me, Fight.Kit.NONE, HOME, 0,
                at -> true, hop).against(foe));
    }

    @Test
    void withTheBowItStandsOffTheBossAndBacksOffWhenItComes() {
        Vec3 far = new Vec3(-7, 64, 0); // ten blocks
        assertEquals(far, shooting(far, Vec3.ZERO, null).goal());
        Vec3 near = new Vec3(-2, 64, 0); // five
        assertEquals(-7, shooting(near, Vec3.ZERO, null).goal().x, 1e-6);
        Vec3 onTheWay = new Vec3(-5.5, 64, 0); // near enough to stand, but it is still backing off
        assertEquals(onTheWay, shooting(onTheWay, Vec3.ZERO, null).goal());
        assertEquals(-7, shooting(onTheWay, new Vec3(-0.6, 0, 0), null).goal().x, 1e-6);
    }

    @Test
    void withTheBowItGoesWhereItSeesTheBoss() {
        Fight.Ground hidden = new Fight.Ground() {
            @Override
            public boolean stand(Vec3 feet) {
                return true;
            }

            @Override
            public boolean sees(Vec3 feet, Vec3 boss) {
                return Math.abs(feet.z) > 5;
            }
        };
        Vec3 far = new Vec3(-7, 64, 0); // the right distance, but behind something
        Fight.Me me = new Fight.Me(far, Vec3.ZERO, far.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.7, 0, 20, true, 10, 1);
        Vec3 to = Brain.decide(new Fight(100, Fight.Phase.SHIELD, 10, 4, 1, 90, 1, BOSS, List.of(), List.of(), null, me, Fight.Kit.NONE, HOME, 0,
                hidden, hop)).goal();
        assertTrue(Math.abs(to.z) > 5, "goes aside: " + to);
        assertEquals(10, to.distanceTo(BOSS), 1e-6);
    }

    @Test
    void anAttackerComesBeforeTheBossButNotBeforeABeacon() {
        Vec3 foe = new Vec3(-7, 64, 5);
        Vec3 me = new Vec3(-7, 64, 0);
        Brain.Plan p = shooting(me, Vec3.ZERO, foe);
        assertTrue(p.foe() && p.attack());
        assertEquals(Brain.Weapon.DAMAGE, p.weapon());
        assertEquals(2.2, p.goal().distanceTo(foe), 1e-6);
        glyphs = List.of(beacon(4, 80));
        p = shooting(me, Vec3.ZERO, foe);
        assertFalse(p.foe());
        assertEquals(4, p.goal().x);
        assertEquals(Brain.Weapon.HITS, p.weapon());
    }

    @Test
    void inTheAirItStaysOverWhereItJumped() {
        beams = Beams.expected(BOSS, 64, 0);
        Vec3 up = new Vec3(-2, 68, 0); // five blocks from the boss, over the floor
        Fight.Me me = new Fight.Me(up, Vec3.ZERO, up.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.4, 5, 20, false, 2.6, 1);
        Brain.Plan p = Brain.decide(new Fight(60, Fight.Phase.LASER, 60, 4, 0.5, -1, 1, BOSS, List.of(), List.of(), beams, me, kit,
                new Vec3(10, 64, 10), 0, at -> Math.abs(at.y - 64) <= 1, hop));
        assertEquals(-2, p.goal().x, 1e-6);
        assertEquals(0, p.goal().z, 1e-6);
    }

    @Test
    void withoutHighJumpsItWalksInTheGap() {
        phase = Fight.Phase.LASER;
        beams = Beams.expected(BOSS, 64, 0);
        Brain.Plan p = decide();
        assertFalse(p.jump());
        assertEquals(Brain.SIT_WALK, beams.distance(p.goal()), 1e-6);
        assertTrue(Math.abs(beams.off(p.goal(), 100)) > 25);
    }

    /** At the spot chosen for it, on the floor, with beams that begin at tick 40. */
    private Fight sitting(long tick, Vec3 pos, Vec3 spot, java.util.function.Predicate<Vec3> floor) {
        Fight.Me me = new Fight.Me(pos, Vec3.ZERO, pos.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.4, 6, 20, true, 2.6, 1);
        return new Fight(tick, Fight.Phase.LASER, (int) tick, 4, 0.5, -1, 1, BOSS, List.of(), List.of(), Beams.expected(BOSS, 64, 0), me,
                Fight.Kit.NONE, HOME, 0, floor::test, hop).at(spot);
    }

    @Test
    void itJumpsTowardTheBeamThatComes() {
        Vec3 spot = Brain.keep(sitting(5, HOME, null, at -> true), null);
        Beams b = Beams.expected(BOSS, 64, 0);
        assertTrue(b.passed(spot, 40) >= 15, "none begins right over it");
        for (long t = 20; t < 120; t++) {
            Brain.Plan p = Brain.decide(sitting(t, spot, spot, at -> true));
            if (p.jump()) {
                assertEquals(-Brain.LEAP_TURN, net.minecraft.util.Mth.wrapDegrees(b.bearing(p.goal()) - b.bearing(spot)), 1e-6);
                return;
            }
        }
        throw new AssertionError("never jumped");
    }

    @Test
    void theSpotIsWhereThereIsFloorAround() {
        // The platform ends two blocks behind the player.
        double edge = HOME.x - 2;
        Vec3 spot = Brain.keep(sitting(5, HOME, null, at -> at.x > edge), null);
        assertTrue(spot.x > edge + 2, "at " + spot);
    }

    @Test
    void withLittleFloorAroundItGoesToTheMiddle() {
        Vec3 pos = HOME.add(8, 0, 0);
        Fight.Me me = new Fight.Me(pos, Vec3.ZERO, pos.add(0, 1.6, 0), new Vec3(1, 0, 0), 1, 0.4, 0, 20, true, 2.6, 1);
        Vec3 near = pos.add(-2, 0, 0);
        Fight f = new Fight(100, Fight.Phase.DAMAGE, 100, 4, 0.5, -1, 1, near, List.of(), List.of(), null, me, Fight.Kit.NONE, HOME, 0,
                at -> at.x < pos.x + 1, hop);
        assertEquals(HOME, Brain.decide(f).goal());
        Fight open = new Fight(100, Fight.Phase.DAMAGE, 100, 4, 0.5, -1, 1, near, List.of(), List.of(), null, me, Fight.Kit.NONE, HOME, 0,
                at -> true, hop);
        assertFalse(HOME.equals(Brain.decide(open).goal()));
    }
}
