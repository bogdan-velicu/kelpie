package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * What to do in the fight, from what is there alone: first the beacons, then the beams, then the heads, then healing,
 * then the mobs that attack the player, then the boss. Feet and eyes are decided apart, so that the player runs to a beacon while still looking at a head or
 * shooting.
 */
final class Brain {
    /** Ticks a head has to be looked at. */
    static final int GAZE = 10;
    /** And some more, as a look that is a little off for a tick begins anew. */
    static final int GAZE_SPARE = 4;
    /** From this near (blocks, level) a beacon is taken away. */
    static final double BESIDE = 1.0;
    /** Ticks to have left at a beacon. */
    static final int SPARE = 8;
    /** Ticks lost to getting under way, on foot. */
    static final int START = 4;
    /**
     * Below this share of health the player heals over time, which goes on while they fight; below the next at once as well,
     * when that is not enough: each such heal costs half a second of hitting. Below the last they also keep away.
     */
    static final double MEND = 0.7;
    static final double BURST = 0.3;
    /** With the wand working already, and Vitality for it to spare. */
    static final double BURST_SPARE = 0.5;
    /** With about all the Vitality there is, healing over time begins at this share already: what comes back would be lost. */
    static final double MEND_FULL = 0.88;
    static final double LOW = 0.25;
    /** Nobody teleports to a beacon nearer (blocks) than this, or to be there less than so many ticks sooner. */
    private static final double HOP_NEAREST = 2;
    private static final int HOP_GAIN = 2;
    /** The place while it sits: this far (blocks) from it, and what is still fine. */
    static final double SIT = 5;
    static final double SIT_NEAREST = 4;
    static final double SIT_FURTHEST = 8;
    /** Without jumping, right behind the beams: near enough to keep up with them on foot. */
    static final double SIT_WALK = 4;
    /** While it sits the player stands at one spot and jumps toward each beam that comes, this many degrees round the boss, then walks back. */
    static final double LEAP_TURN = 30;
    private static final double[] SPOT_DISTANCES = {6.5, 5.5, 7.5, 4.8};
    /** So far (degrees) the last beam has to be past the spot when it is chosen, and no further: then there is time until the next. */
    private static final double PAST = 15;
    private static final double PAST_MOST = 55;
    /** With beams on, a new spot is no further off (blocks) than this, and between the same two. */
    private static final double SPOT_NEAR = 5;
    private static final int SPOT_BEARINGS = 24;
    /** Nearer the boss a beam takes longer to pass: each block nearer than the best distance is worth this much floor. */
    private static final double TOO_NEAR = 0.08;
    /** With fewer ticks left for a beacon than this nothing keeps the player from it. */
    private static final int IN_TIME = 50;
    /** On the way back it stays this far (degrees) behind the beam that just passed. */
    private static final double BEHIND = 20;
    /** Further (blocks) than this from the spot the way there is planned round the beams. */
    private static final double AT_SPOT = 4.5;
    /** Less than this share of floor around the player is too little room, and it goes on toward open floor until there is this much. */
    static final double CRAMPED = 0.7;
    private static final double ROOMY = 0.9;
    private static final double[] ROOM_AT = {2, 4};
    /** The fight stays this near (blocks) to the middle of its floor. */
    static final double HOME = 12;
    /** With very little health left the bow keeps this far (blocks) off. */
    private static final double FAR_OFF = 12;
    /**
     * With a bow it stands and shoots, as the camera cannot follow a run round the boss: until that is this much nearer
     * (blocks) than it should be, or this much further. Once it backs off, it goes all but the last bit of the way.
     */
    private static final double NEARER = 2.5;
    private static final double FURTHER = 3;
    private static final double BACK = 0.5;
    /** The places at the bow's distance are tried in steps of this many degrees, up to so many each way. */
    private static final double SWING = 22.5;
    private static final int SWINGS = 6;
    /** With less than this share of its health the boss is dead sooner than what else attacks the player. */
    private static final double NEARLY_DEAD = 0.1;
    /** The next phase is a second or so away at this share of health. */
    private static final double SOON = 0.02;
    /** A mob is hit from this near (blocks). */
    private static final double FOE_RANGE = 2.2;
    /** A weapon with less range (blocks) than this is used standing, and this much nearer or further is near enough. */
    private static final double NEAR_BY = 4;
    private static final double SLACK = 0.7;

    /** An item to use with a right click, one at a time; the soulcry's is the katana itself. */
    enum Use { NONE, BURST, WAND, ORB, SOULCRY }

    /** The weapon to hold whenever nothing else is being used. */
    enum Weapon { HITS, DAMAGE }

    /**
     * What to do this tick.
     *
     * @param goal      where to go
     * @param tolerance near enough to it (blocks)
     * @param jump      leave the ground now
     * @param gaze      the head to look at, or null
     * @param eyes      a beacon to look at, or null
     * @param hop       the teleport to click, or null
     * @param attack    hit the boss, or the mob when it is about that, looking at it
     * @param foe       it is about the mob that attacks the player ({@link Fight#foe})
     * @param watch     look at the boss without hitting it
     * @param orbit     the way round the boss from now on, 1 or -1
     * @param weapon    what to hold
     * @param use       what to right click, after which the weapon comes back
     * @param why       for the player to read
     */
    record Plan(Vec3 goal, double tolerance, boolean jump, Fight.Head gaze, Vec3 eyes, Fight.Hop hop, boolean attack, boolean foe, boolean watch, int orbit,
                Weapon weapon, Use use, String why) {
    }

    /** Whether to sneak while carrying out {@code p}: tough ones take more from it. Never in a hit phase, with something to run to. */
    static boolean sneaks(Fight f, Plan p) {
        return p.attack && (p.foe || f.phase() == Fight.Phase.DAMAGE) && !hurries(f, p);
    }

    /** Whether something is to be done that sneaking is in the way of. */
    static boolean hurries(Fight f, Plan p) {
        return p.jump || p.hop != null || f.beams() != null || !down(f).isEmpty();
    }

    private record Feet(Vec3 goal, double tolerance, boolean jump, Fight.Hop hop, String why, int orbit) {
        Feet(Vec3 goal, double tolerance, boolean jump, Fight.Hop hop, String why) {
            this(goal, tolerance, jump, hop, why, 0);
        }
    }

    private Brain() {
    }

    static Plan decide(Fight f) {
        Feet feet = feet(f);
        Fight.Head gaze = feet.hop != null ? null : head(f);
        if (gaze != null && feet.why == null) { // nothing to run to or from: nobody holds a look at something close by while dodging to and fro
            feet = new Feet(f.me().pos(), 1, false, null, null, feet.orbit);
        }
        boolean seen = f.boss() != null;
        // It cannot be hurt while the beams turn.
        boolean open = seen && f.phase() != Fight.Phase.NONE
                && (f.phase() != Fight.Phase.LASER || f.phaseTicks() < Beams.DELAY - f.lag());
        Vec3 eyes = feet.hop == null && gaze == null && f.beams() != null && !open ? beaconSeen(f) : null;
        boolean eyesFree = feet.hop == null && gaze == null && eyes == null;
        boolean foe = foe(f) != null;
        Use use = use(f, feet, open);
        String why = feet.why != null ? feet.why : gaze != null ? "Looking at a head (" + f.heads().size() + " there)."
                : use == Use.BURST || use == Use.WAND ? "Healing." : f.me().health() < LOW && !f.kit().burst() && !f.kit().wand() ? "Very low health and nothing to heal with: keeping away."
                : foe ? "Killing what attacks you."
                : switch (f.phase()) {
                    case SHIELD -> "Hit phase, " + f.hits() + " hits left.";
                    case DAMAGE -> "Damaging it.";
                    case LASER -> "Out of the beams.";
                    case NONE -> "Waiting to see the boss.";
                };
        return new Plan(feet.goal, feet.tolerance, feet.jump, gaze, eyes, feet.hop, eyesFree && (foe || open), foe, eyesFree && seen,
                feet.orbit == 0 ? f.me().orbit() : feet.orbit, foe ? Weapon.DAMAGE : weapon(f), use, why);
    }

    /** To a head or a beacon the camera swings over calmly (degrees a tick at most). */
    static final float CALM = 15;
    /** Ticks such a swing takes to get going and to settle, and how near (degrees) it is there already. */
    static final int SWING_EASE = 4;
    private static final double AIMED = 2;

    /** Ticks a calm swing of the camera over so many degrees takes. */
    static int swing(double degrees) {
        return degrees < AIMED ? 0 : (int) Math.ceil(degrees / CALM) + SWING_EASE;
    }

    // --- hands

    /** The katana comes out a moment before the beams stop, and stays while it is not known what comes. */
    static Weapon weapon(Fight f) {
        return weapon(f.phase(), f.hits());
    }

    /** A shield that came while it sat is what there is to break once the beams are gone. */
    static Weapon weapon(Fight.Phase phase, int hits) {
        return phase == Fight.Phase.SHIELD || phase == Fight.Phase.NONE || hits >= 0 ? Weapon.HITS : Weapon.DAMAGE;
    }

    /**
     * A teleport to a beacon needs the hands more than anything; then staying alive, then the orb, which waits for the end
     * of the first hit phase, then the soulcry, in hit phases too: its ferocity makes more of each arrow. The items that need a change on the hotbar cost
     * a few ticks of hitting, so the wand waits for the end of a hit phase that is nearly over.
     */
    private static Use use(Fight f, Feet feet, boolean open) {
        Fight.Kit kit = f.kit();
        if (feet.hop != null) {
            return Use.NONE;
        }
        boolean nearlyBroken = f.phase() == Fight.Phase.SHIELD && f.hits() >= 0 && f.hits() <= 5;
        if (f.me().health() < (kit.full() ? MEND_FULL : MEND) && kit.wand() && (!nearlyBroken || f.me().health() < BURST)) {
            return Use.WAND;
        }
        if (f.me().health() < (kit.spare() && !nearlyBroken ? BURST_SPARE : BURST) && kit.burst()) {
            return Use.BURST;
        }
        boolean broken = f.shields() > 0 && f.phase() != Fight.Phase.SHIELD && f.phase() != Fight.Phase.NONE || f.shields() > 1;
        if (broken && kit.orb()) {
            return Use.ORB;
        }
        boolean worthIt = f.phase() == Fight.Phase.DAMAGE || f.phase() == Fight.Phase.SHIELD && !nearlyBroken;
        // Most of it would go to waste while the lasers turn.
        worthIt &= f.phase() != Fight.Phase.DAMAGE || !Phases.lasersWithin(f.tier(), f.health(), SOON);
        return worthIt && open && kit.soulcry() ? Use.SOULCRY : Use.NONE;
    }

    // --- eyes

    /** The head being looked at until it is done, else the one needing the least turning; those done are given time to go. */
    private static Fight.Head head(Fight f) {
        int enough = GAZE + GAZE_SPARE + f.lag();
        Fight.Head best = null;
        double bestCost = Double.MAX_VALUE;
        for (Fight.Head h : f.heads()) {
            if (h.looked() >= enough) {
                continue;
            }
            double cost = turn(f.me(), h.at()) - (h.looked() > 0 ? 360 : 0);
            if (cost < bestCost) {
                bestCost = cost;
                best = h;
            }
        }
        return best;
    }

    /** The beacon to look at while there is nothing to hit, from when it flies: a teleport there then needs no more turning. Null without one. */
    private static Vec3 beaconSeen(Fight f) {
        List<Glyphs.Glyph> down = down(f);
        Vec3 at = !down.isEmpty() ? order(f, down).getFirst().at()
                : f.glyphs().stream().filter(g -> g.where() == Glyphs.Where.FLYING).map(Glyphs.Glyph::at).findFirst().orElse(null);
        return at == null || f.hop().apply(at) == null ? null : at;
    }

    static double turn(Fight.Me me, Vec3 to) {
        double cos = to.subtract(me.eye()).normalize().dot(me.look().normalize());
        return Math.toDegrees(Math.acos(Math.clamp(cos, -1, 1)));
    }

    // --- feet

    private static Feet feet(Fight f) {
        Beams beams = f.beams() == null ? null : f.beams().ahead(f.lag());
        List<Glyphs.Glyph> down = down(f);
        if (!down.isEmpty()) {
            return beacon(f, beams, order(f, down).getFirst());
        }
        if (beams != null) {
            return sit(f, beams);
        }
        Feet foe = foe(f) == null ? null : beside(f, foe(f), FOE_RANGE);
        return foe != null ? foe : around(f);
    }

    /** The beacons to go to, from the moment one flies: where it comes down can be foreseen. Between beams it is better to know for sure. */
    private static List<Glyphs.Glyph> down(Fight f) {
        return f.glyphs().stream().filter(g -> g.where() == Glyphs.Where.PLACED
                || g.where() == Glyphs.Where.FLYING && f.beams() == null && f.ground().stand(g.at())).toList();
    }

    /** The mob to kill first, or null while there is something that kills sooner, or when it is too far from the fight's floor. */
    private static Vec3 foe(Fight f) {
        boolean nearlyDead = f.phase() == Fight.Phase.DAMAGE && f.health() < NEARLY_DEAD;
        return f.foe() == null || nearlyDead || f.beams() != null || !down(f).isEmpty()
                || Math.hypot(f.foe().x - f.home().x, f.foe().z - f.home().z) > HOME + FOE_RANGE ? null : f.foe();
    }

    /** Ticks on foot until beside {@code to}. */
    static double walk(Fight.Me me, Vec3 from, Vec3 to) {
        double way = Math.max(0, Math.hypot(to.x - from.x, to.z - from.z) - BESIDE);
        return way == 0 ? 0 : START + way / Math.max(me.speed(), 0.05);
    }

    private static double leftFor(Fight f, Glyphs.Glyph g) {
        return g.left() - f.lag() - SPARE;
    }

    /** The order that gets to the most beacons in time; of those, the one that is done soonest. */
    static List<Glyphs.Glyph> order(Fight f, List<Glyphs.Glyph> glyphs) {
        if (glyphs.size() < 2) {
            return glyphs;
        }
        List<List<Glyphs.Glyph>> orders = new ArrayList<>();
        permute(new ArrayList<>(), glyphs.subList(0, Math.min(4, glyphs.size())), orders);
        List<Glyphs.Glyph> best = null;
        int most = -1;
        double soonest = 0;
        for (List<Glyphs.Glyph> o : orders) {
            Vec3 at = f.me().pos();
            double time = 0;
            int made = 0;
            for (Glyphs.Glyph g : o) {
                time += walk(f.me(), at, g.at());
                at = g.at();
                made += time <= leftFor(f, g) ? 1 : 0;
            }
            if (made > most || made == most && time < soonest) {
                most = made;
                soonest = time;
                best = o;
            }
        }
        return best;
    }

    private static void permute(List<Glyphs.Glyph> head, List<Glyphs.Glyph> rest, List<List<Glyphs.Glyph>> out) {
        if (rest.isEmpty()) {
            out.add(head);
        }
        for (Glyphs.Glyph g : rest) {
            List<Glyphs.Glyph> h = new ArrayList<>(head);
            h.add(g);
            List<Glyphs.Glyph> r = new ArrayList<>(rest);
            r.remove(g);
            permute(h, r, out);
        }
    }

    private static Feet beacon(Fight f, Beams beams, Glyphs.Glyph g) {
        Vec3 pos = f.me().pos();
        double walk = walk(f.me(), pos, g.at());
        boolean down = g.where() == Glyphs.Where.PLACED;
        String why = down ? String.format(java.util.Locale.ROOT, "To the beacon, %.1f s left.", Math.max(0, g.left()) / 20.0)
                : "To where the beacon comes down.";
        Fight.Hop hop = walk <= START + HOP_NEAREST / f.me().speed() || !down ? null : f.hop().apply(g.at());
        if (beams == null) {
            boolean hops = hop != null && hop.ticks() + HOP_GAIN + walk(f.me(), hop.end(), g.at()) < walk;
            return hops ? new Feet(pos, 1, false, hop, why) : new Feet(g.at(), 0.3, false, null, why);
        }
        Vec3 land = f.spot() == null ? null : beams.turned(f.spot(), -LEAP_TURN, beams.distance(f.spot()));
        Dash.Way way = Dash.find(beams, f.me(), g.at(), leftFor(f, g), f.tick(), f.ground(), land);
        // On foot the beams make it a lot further than it looks.
        if (hop != null && Dash.hop(beams, f.me(), hop, g.at(), leftFor(f, g), f.tick(), f.ground()) + HOP_GAIN < way.cost()) {
            return new Feet(pos, 1, false, hop, why);
        }
        return new Feet(f.me().onGround() || leftFor(f, g) < IN_TIME ? way.goal() : Dash.steer(beams, f.me(), way.goal(), f.tick(), true), 0.3, way.jump(), null, why);
    }

    /** Where someone going straight from {@code from} to {@code to} is after {@code t} ticks. */
    private static Vec3 along(Fight.Me me, Vec3 from, Vec3 to, int t) {
        double way = Math.hypot(to.x - from.x, to.z - from.z);
        double gone = Math.min(way, me.speed() * t);
        return way < 0.01 ? from : new Vec3(from.x + (to.x - from.x) * gone / way, from.y, from.z + (to.z - from.z) * gone / way);
    }

    /**
     * The middle of the gap {@code p} is in: at the same distance as far out as the player keeps up with the beams, and
     * drawing in from there, as going straight in would let a beam catch up.
     */
    static Vec3 between(Beams beams, Fight.Me me, Vec3 p, long tick) {
        double furthest = 0.6 * me.speed() / Math.toRadians(Math.max(0.5, Math.abs(beams.rate())));
        return beams.gap(p, tick, Math.clamp(beams.distance(p) - 1, SIT_WALK, Math.max(SIT_WALK, furthest)));
    }

    /** The share of the places two and four blocks around {@code at} where there is floor. */
    static double room(Fight f, Vec3 at) {
        int good = 0;
        for (double r : ROOM_AT) {
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(45 * i);
                good += f.ground().stand(at.add(Math.cos(a) * r, 0, Math.sin(a) * r)) ? 1 : 0;
            }
        }
        return good / (8.0 * ROOM_AT.length);
    }

    /** The spot to keep to from now on: {@code old}, unless the player had to go too far from it, or it is time to choose the first. */
    static Vec3 keep(Fight f, Vec3 old) {
        if (f.beams() == null) {
            return null;
        }
        Beams beams = f.beams().ahead(f.lag());
        if (old == null ? !down(f).isEmpty() : !f.me().onGround() || !down(f).isEmpty() || near(f, beams, old)) {
            return old;
        }
        return spot(f, beams);
    }

    /** Whether the player is about at {@code spot} or where the jumps from there end. */
    private static boolean near(Fight f, Beams beams, Vec3 spot) {
        Vec3 pos = f.me().pos();
        Vec3 to = beams.turned(spot, -LEAP_TURN, beams.distance(spot));
        return Math.min(Math.hypot(spot.x - pos.x, spot.z - pos.z), Math.hypot(to.x - pos.x, to.z - pos.z)) <= AT_SPOT;
    }

    /**
     * Where to stand while the boss sits: with the most floor around it and around where the jumps end, rather near the
     * player. Null where there is no such place.
     */
    static Vec3 spot(Fight f, Beams beams) {
        Vec3 best = null;
        double most = 0;
        double from = beams.bearing(f.me().pos());
        for (double r : SPOT_DISTANCES) {
            for (int i = 0; i < SPOT_BEARINGS; i++) {
                Vec3 at = beams.point(from + i * 360.0 / SPOT_BEARINGS, r);
                Vec3 to = beams.turned(at, -LEAP_TURN, r);
                double past = beams.passed(at, f.tick());
                double way = Math.hypot(at.x - f.me().pos().x, at.z - f.me().pos().z);
                if (past < PAST || past > PAST_MOST || !f.ground().stand(at) || !f.ground().stand(to)) {
                    continue;
                }
                double turn = Mth.wrapDegrees(beams.bearing(at) - from) * (beams.rate() < 0 ? -1 : 1);
                if (beams.on(f.tick()) && (way > SPOT_NEAR || Math.abs(beams.passed(f.me().pos(), f.tick()) - turn - past) > 1)) {
                    continue; // through a beam
                }
                double score = Math.min(room(f, at), room(f, to))
                        - 0.02 * way - TOO_NEAR * Math.abs(r - SPOT_DISTANCES[0]);
                if (best == null || score > most + 1e-9) {
                    best = at;
                    most = score;
                }
            }
        }
        return best;
    }

    /**
     * Stands at the {@link Fight#spot} and jumps toward each beam that comes, so that it is past sooner, then goes back
     * behind it. Null when that does not work out from here.
     */
    private static Feet hops(Fight f, Beams beams) {
        Fight.Me me = f.me();
        double r = beams.distance(f.spot());
        Vec3 to = beams.turned(f.spot(), -LEAP_TURN, r);
        boolean before = f.tick() + Leap.AHEAD / 2 < beams.from();
        if (!before && !near(f, beams, f.spot())) {
            return null;
        }
        String why = "Jumping over the beams.";
        if (!me.onGround()) {
            return new Feet(Dash.steer(beams, me, to, f.tick(), false), 0.4, false, null, why);
        }
        if (before) {
            return new Feet(f.spot(), 0.4, false, null, "To an open place before the beams come.");
        }
        Leap.When when = Leap.now(beams, Dash.jump(beams, me, to, Leap.AHEAD, true), Dash.jump(beams, me, to, Leap.AHEAD, false), me.boost(), f.tick());
        if (when == Leap.When.NO) {
            return null;
        }
        if (when == Leap.When.NOW) {
            return new Feet(to, 0.4, true, null, why);
        }
        // Back to the spot, which is the way the beams go: not into the one that has just passed.
        double turn = Mth.wrapDegrees(beams.bearing(f.spot()) - beams.bearing(me.pos())) * (beams.rate() < 0 ? -1 : 1);
        double most = beams.on(f.tick()) ? Math.max(0, beams.passed(me.pos(), f.tick()) - BEHIND) : 360;
        return new Feet(turn <= most ? f.spot() : beams.turned(me.pos(), most, r), 0.4, false, null, why);
    }

    private static Feet sit(Fight f, Beams beams) {
        Fight.Me me = f.me();
        double d = beams.distance(me.pos());
        boolean jumps = Leap.clears(me.boost(), me.room());
        if (jumps && f.spot() != null) {
            Feet hops = hops(f, beams);
            if (hops != null) {
                return hops;
            }
        }
        if (jumps) {
            // Down on the floor: in the air there is never ground under the feet. A jump comes down where it began, as
            // whoever drifts along with the beam lands in it.
            Vec3 here = new Vec3(me.pos().x, beams.floor(), me.pos().z);
            if (!me.onGround()) {
                return new Feet(Dash.steer(beams, me, here, f.tick(), false), 0.4, false, null, "Jumping over the beams.");
            }
            double nearest = Math.clamp(Leap.nearest(me.boost(), beams.rate()), SIT_NEAREST, SIT_FURTHEST - 1);
            double sit = Math.max(SIT, nearest + 0.5);
            Vec3 goal = d >= nearest && d <= SIT_FURTHEST ? here : beams.gap(me.pos(), f.tick(), sit);
            if (!f.ground().stand(goal)) {
                goal = beams.point(beams.bearing(f.home()), sit);
            }
            if (Math.hypot(goal.x - me.pos().x, goal.z - me.pos().z) > Dash.NEAR) {
                Dash.Way way = Dash.find(beams, me, goal, Dash.NO_HURRY, f.tick(), f.ground());
                return new Feet(way.goal(), 0.4, way.jump(), null, "Out of the beams' way.");
            }
            Vec3 to = goal;
            Leap.When when = Leap.now(beams, t -> along(me, me.pos(), to, t), me.boost(), f.tick());
            if (when != Leap.When.NO) {
                return new Feet(goal, 0.4, when == Leap.When.NOW, null,
                        "Jumping over the beams.");
            }
        }
        // Between two beams, a little ahead: the feet need a moment to follow.
        return new Feet(between(beams, me, me.pos(), f.tick() + START), 0.15, false, null, "Walking along between the beams.");
    }

    /** At the weapon's distance from the boss, on the floor chosen for the fight. */
    private static Feet around(Fight f) {
        Vec3 pos = f.me().pos();
        double fromHome = Math.hypot(pos.x - f.home().x, pos.z - f.home().z);
        if (f.boss() == null) {
            return new Feet(f.home(), 2, false, null, null);
        }
        if (cramped(f)) {
            return new Feet(f.home(), 2, false, null, "Away from the edge.");
        }
        Feet to = f.me().range() >= NEAR_BY ? apart(f, f.me().health() < LOW ? Math.max(f.me().range(), FAR_OFF) : f.me().range())
                : fromHome > HOME ? null : beside(f, f.boss(), f.me().range());
        return to != null ? to : new Feet(f.home(), fromHome > HOME ? HOME / 2 : 2, false, null, null);
    }

    /** Whether there is too little floor around the player and more at the middle of the fight's: the boss comes along. */
    private static boolean cramped(Fight f) {
        Vec3 pos = f.me().pos();
        double dx = f.home().x - pos.x;
        double dz = f.home().z - pos.z;
        double d = Math.hypot(dx, dz);
        if (d < 3 || !f.me().onGround()) {
            return false;
        }
        boolean going = (f.me().velocity().x * dx + f.me().velocity().z * dz) / d > 0.1;
        double here = room(f, pos);
        return here < (going ? ROOMY : CRAMPED) && room(f, f.home()) > here;
    }

    /** Up close the camera can't follow a run round it: there it stands and hits, and goes where the target goes. */
    private static Feet beside(Fight f, Vec3 target, double range) {
        Vec3 pos = f.me().pos();
        double dx = pos.x - target.x;
        double dz = pos.z - target.z;
        double d = Math.hypot(dx, dz);
        if (d >= range - SLACK && d <= range + SLACK && f.ground().stand(pos)) {
            return new Feet(pos, 0.5, false, null, null);
        }
        Vec3 at = d < 0.1 ? pos : new Vec3(target.x + dx / d * range, pos.y, target.z + dz / d * range);
        return d >= 0.1 && f.ground().stand(at) ? new Feet(at, 0.3, false, null, null) : null;
    }

    /** Off the boss with a bow: stands while the distance is about right, else goes straight off, or aside where there is no floor. */
    private static Feet apart(Fight f, double range) {
        Vec3 pos = f.me().pos();
        Vec3 boss = f.boss();
        double dx = pos.x - boss.x;
        double dz = pos.z - boss.z;
        double d = Math.max(Math.hypot(dx, dz), 1e-3);
        boolean backing = (f.me().velocity().x * dx + f.me().velocity().z * dz) / d > 0.1;
        if (d >= range - (backing ? BACK : NEARER) && d <= range + FURTHER && floor(f, pos) && f.ground().sees(pos, boss)) {
            return new Feet(pos, 0.5, false, null, null);
        }
        double angle = Math.atan2(dz, dx);
        Feet hidden = null; // behind something, but off the boss
        for (int i = 0; i <= SWINGS; i++) {
            for (int way : new int[]{f.me().orbit(), -f.me().orbit()}) {
                double a = angle + way * i * Math.toRadians(SWING);
                Vec3 at = new Vec3(boss.x + Math.cos(a) * range, pos.y, boss.z + Math.sin(a) * range);
                if (!floor(f, at)) {
                    continue;
                }
                if (!f.ground().sees(at, boss)) {
                    hidden = hidden == null ? new Feet(at, 0.5, false, null, null, i == 0 ? 0 : way) : hidden;
                } else {
                    return new Feet(at, 0.5, false, null, null, i == 0 ? 0 : way); // and on that way: not back at the next tick
                }
            }
        }
        return hidden;
    }

    private static boolean floor(Fight f, Vec3 at) {
        return f.ground().stand(at) && Math.hypot(at.x - f.home().x, at.z - f.home().z) <= HOME;
    }
}
