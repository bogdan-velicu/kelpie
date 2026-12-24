package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Follows one fight with the player's own boss through the entities around: which one it is, its phase, glyphs, heads
 * and beams. Hypixel builds the boss from a mob and several stands and what is known of them is second hand, so it
 * takes more than one sign for most things, and says in the log what it went by.
 */
final class FightReader {
    /** A line of text belongs to a boss this near (blocks) sideways and up or down. */
    private static final double SIDEWAYS = 1.5;
    private static final double UPRIGHT = 5;
    /**
     * Without any "Spawned by" line, the only boss that was this near (blocks) when it was first seen is taken. The line
     * is waited for this long (ticks): it comes with the boss, and one that comes later still puts it right.
     */
    private static final double APPEARS = 12;
    private static final int NO_OWNER = 10;
    /**
     * The boss comes where the last mob died: a tag first seen this near (blocks) to such a place, this soon (ticks) after
     * the chat line, is the player's own wherever they went meanwhile. A line is given a moment to say otherwise.
     */
    private static final double AT_KILL = 3;
    private static final int AT_KILL_TICKS = 60;
    private static final int AT_KILL_WAIT = 2;
    /** Out of sight for a moment (ticks) it is taken to be where it was. */
    private static final int KEEP = 10;
    /** The signs of the lasers can flicker this long (ticks). */
    private static final int SITS = 10;
    /** Heads come below this share of health, this near (blocks) to the player. */
    private static final double HEADS_BELOW = 0.36;
    /** Clearly under two thirds of its health it has had its second shield. */
    private static final double SECOND = 0.64;
    private static final double HEADS_NEAR = 12;
    /** One known to be the boss's stays that until here. */
    private static final double HEADS_KEPT = 40;
    /**
     * Still there after a whole look, it is looked at a little higher, then a little lower (blocks); after that it is something
     * else: an orb, a pet. A look that was broken off says nothing about the height.
     */
    private static final double[] HEIGHTS = {0, 0.4, -0.4};
    private static final int WHOLE_LOOK = Brain.GAZE + Brain.GAZE_SPARE;
    /** A look this near (blocks) past the middle of a head is on it. */
    private static final double ON_HEAD = 0.3;
    /** Only a look this near all along says that a head does not go at this height: shots at the boss pass others at their edge. */
    private static final double MIDDLE_OF_HEAD = 0.2;
    /** Still there after this many ticks on it in a row, it has to be looked at anew. */
    private static final int ANEW = 30;
    /** A beam's end may be this far (blocks) from the boss. */
    private static final double BEAM_FAR = 64;
    /** Guardians at the boss say when the beams begin only this long (ticks) after it sat down: sooner they are something else. */
    private static final int BEAMS_SOONEST = 25;
    /** With no guardians this long (ticks) after it sat down, none come: they were there after 35 to 41 ticks. */
    private static final int BEAMS_LATEST = 70;

    private final String self;
    private final Consumer<String> log;
    private final Set<String> logged = new HashSet<>();
    private final Glyphs glyphs = new Glyphs();
    private final Map<Integer, Integer> looked = new HashMap<>();
    /** Ticks in a row on the middle of a head, and how many whole looks it has outlived. */
    private final Map<Integer, Integer> straight = new HashMap<>();
    private final Map<Integer, Integer> tried = new HashMap<>();
    /** Heads there before any could be the boss's. */
    private final Set<Integer> oldHeads = new HashSet<>();
    /** Where the player's last mobs died. */
    private final List<Vec3> kills;
    /** The tag that came at one of those, and since when it has been seen; -1 for none. */
    private int atKill = -1;
    private long atKillSince;
    /** Bosses' tags there before the player's own came. */
    private final Set<Integer> oldBosses;

    private long begun = -1;
    private int ownTag = -1;
    private int body = -1;
    private Vec3 boss;
    private long bossSeen;
    private long unowned = -1;
    /** Bosses' tags that came after the fight began, and whether that was near the player, who walks on. */
    private final Map<Integer, Boolean> appeared = new HashMap<>();

    private Fight.Phase phase = Fight.Phase.NONE;
    private long phaseSince;
    private double health = 1;
    private int hits = -1;
    private int shields;
    private boolean shielded;
    private int tier;
    private long sat = -1;
    private BeamWatch beams;
    private double pace = 1;
    /** Where the beams end is written down this long (ticks) after they began, to check them against what is known. */
    private static final int[] BEAM_LOGS = {3, 40, 100};
    private int beamsLogged;

    private List<Glyphs.Glyph> glyphsNow = List.of();
    private List<Fight.Head> headsNow = List.of();

    /**
     * @param self      the player's name, only ever compared with
     * @param oldBosses the bosses' tags (entity ids) seen before the player's own spawned
     */
    FightReader(String self, int tier, Set<Integer> oldBosses, Consumer<String> log) {
        this(self, tier, oldBosses, List.of(), log);
    }

    /** @param kills where the mobs died that may have brought it (feet) */
    FightReader(String self, int tier, Set<Integer> oldBosses, List<Vec3> kills, Consumer<String> log) {
        this.self = self;
        this.kills = List.copyOf(kills);
        this.tier = tier;
        this.oldBosses = Set.copyOf(oldBosses);
        this.log = log;
    }

    /**
     * @param things  the entities around
     * @param beacons the beacon blocks around
     * @param floor   the height the player last stood on
     */
    void update(long tick, List<Thing> things, List<BlockPos> beacons, Vec3 feet, Vec3 eye, Vec3 look, double floor) {
        if (begun < 0) {
            begun = tick;
            phaseSince = tick;
        }
        Thing tag = ownTag(tick, things, feet);
        if (tag != null) {
            track(tick, tag, things, floor);
        } else if (tick - bossSeen > KEEP) {
            boss = null;
        }
        Thing mob = things.stream().filter(t -> t.id() == body).findFirst().orElse(null);
        sitting(tick, tag, mob, things, floor);

        boolean holding = mob != null && mob.item().equals("beacon");
        if (holding) {
            once("beacon seen in the boss's hands");
        }
        List<Glyphs.Thrown> thrown = new ArrayList<>();
        for (Thing t : things) {
            if (t.id() != body && t.item().equals("beacon")) {
                thrown.add(new Glyphs.Thrown(t.id(), t.at()));
                once("beacon seen on a " + t.type());
            }
        }
        glyphsNow = glyphs.update(tick, boss, holding, thrown, beacons, floor);
        heads(things, feet, eye, look);
    }

    // --- which one

    private Thing ownTag(long tick, List<Thing> things, Vec3 feet) {
        List<Thing> tags = things.stream().filter(t -> SlayerText.isBoss(t.name())).toList();
        List<Thing> owners = things.stream().filter(t -> SlayerText.owner(t.name()) != null).toList();
        Thing best = null;
        List<Thing> nobodys = new ArrayList<>();
        for (Thing tag : tags) {
            Thing owner = owners.stream().filter(o -> belongs(o, tag) && !anotherBosss(o, tag, tags)).min(nearest(tag)).orElse(null);
            if (owner == null) {
                nobodys.add(tag);
            } else if (SlayerText.owner(owner.name()).equalsIgnoreCase(self)) {
                best = best == null || tag.id() == ownTag ? tag : best;
            } else if (tag.id() == ownTag) {
                ownTag = -1; // somebody else's after all
                body = -1;
            }
        }
        if (best == null) {
            best = nobodys.stream().filter(t -> t.id() == ownTag).findFirst().orElse(null);
        }
        for (Thing t : tags) {
            if (oldBosses.contains(t.id()) || appeared.putIfAbsent(t.id(), t.beside(feet) < APPEARS) != null) {
                continue;
            }
            if (atKill < 0 && tick - begun <= AT_KILL_TICKS && kills.stream().anyMatch(k -> t.beside(k) < AT_KILL && Math.abs(t.at().y - k.y) < UPRIGHT)) {
                atKill = t.id();
                atKillSince = tick;
            }
        }
        if (best == null && ownTag < 0 && tick - atKillSince >= AT_KILL_WAIT) {
            best = nobodys.stream().filter(t -> t.id() == atKill).findFirst().orElse(null);
            if (best != null) {
                once("no \"Spawned by\" line near the boss: takes the one that came where the player's last mob died");
                around(best, things);
            }
        }
        if (best == null && ownTag < 0) {
            List<Thing> fresh = nobodys.stream().filter(t -> appeared.getOrDefault(t.id(), false)).toList();
            unowned = fresh.size() != 1 ? -1 : unowned < 0 ? tick : unowned;
            // Knowing where it should come, one that is only near the player is somebody else's more likely than not.
            boolean waits = !kills.isEmpty() && tick - begun < AT_KILL_TICKS;
            if (unowned >= 0 && tick - unowned >= NO_OWNER && !waits) {
                best = fresh.getFirst();
                once("no \"Spawned by\" line near the boss: takes the only one that appeared next to the player");
            }
        }
        if (best != null && best.id() != ownTag) {
            log.accept((ownTag < 0 ? "own boss found" : "own boss has a new tag") + " after " + (tick - begun) + " ticks: "
                    + best.name() + " on a " + best.type());
            ownTag = best.id();
        }
        return best;
    }

    /** What hangs about a boss without a readable owner, names made unreadable: whether there is a line to go by at all. */
    private void around(Thing tag, List<Thing> things) {
        things.stream().filter(t -> t.id() != tag.id() && !t.name().isEmpty() && belongs(t, tag)).limit(6)
                .forEach(t -> log.accept("near its tag: " + t.type() + " " + (t.id() - tag.id()) + " \"" + said(t.name()) + "\""));
    }

    /** A line with the player's own name in front may well be the one that says whose boss it is: the rest of that is kept. */
    private String said(String text) {
        return text.startsWith(self + "'") ? "<you>" + text.substring(self.length()) : SlayerText.masked(text);
    }

    /** Whether {@code line} was made with another boss's tag, not with {@code tag}: two bosses stand in each other at times. */
    private static boolean anotherBosss(Thing line, Thing tag, List<Thing> tags) {
        return Math.abs(line.id() - tag.id()) > 4
                && tags.stream().anyMatch(o -> o.id() != tag.id() && Math.abs(line.id() - o.id()) <= 4 && belongs(line, o));
    }

    static boolean belongs(Thing line, Thing tag) {
        return line.beside(tag.at()) < SIDEWAYS && Math.abs(line.at().y - tag.at().y) < UPRIGHT;
    }

    /** The stands of one boss are made one after the other, so their ids are next to each other. */
    static Comparator<Thing> nearest(Thing tag) {
        return Comparator.comparingDouble((Thing o) -> Math.abs(o.id() - tag.id()) <= 4 ? 0 : 1)
                .thenComparingDouble(o -> o.beside(tag.at()));
    }

    /** How fast the server runs, 1 at full speed. */
    void pace(double pace) {
        this.pace = pace;
    }

    /** The mob to hit (entity id), or -1. */
    int body() {
        return boss == null ? -1 : body;
    }

    /**
     * Whether {@code mob} goes at least as well with somebody else's tag as with {@code tag}: while a boss teleports its
     * tag can be over another's mob before its own is there.
     */
    private static boolean anothers(Thing mob, Thing tag, List<Thing> things) {
        double here = nearness(mob, tag);
        return things.stream().anyMatch(o -> o.id() != tag.id() && (SlayerText.isBoss(o.name()) || SlayerText.isMiniboss(o.name()))
                && belongs(mob, o) && nearness(mob, o) <= here);
    }

    /** Smaller for a tag that goes better with {@code mob}: made right after it, then the one more over it. */
    private static double nearness(Thing mob, Thing tag) {
        return (Math.abs(mob.id() - tag.id()) <= 4 ? 0 : 10) + mob.beside(tag.at());
    }

    private void track(long tick, Thing tag, List<Thing> things, double floor) {
        Thing under = things.stream().filter(t -> t.is("enderman") && t.beside(tag.at()) < SIDEWAYS
                        && t.at().y - 0.5 < tag.at().y && tag.at().y - t.at().y < UPRIGHT
                        && (t.id() == body || !anothers(t, tag, things)))
                .min(Comparator.comparingDouble((Thing t) -> t.id() == body ? -1 : Math.abs(t.id() - tag.id()) <= 4 ? 0 : 1)
                        .thenComparingDouble(t -> t.beside(tag.at())))
                .orElse(null);
        if (under == null) {
            once("no enderman under the boss's tag, which is on a " + tag.type());
        }
        body = under == null ? -1 : under.id();
        boss = under != null ? under.at() : new Vec3(tag.at().x, floor, tag.at().z);
        bossSeen = tick;
        tier = SlayerText.tier(tag.name()) > 0 ? SlayerText.tier(tag.name()) : tier;

        SlayerText.Tag says = SlayerText.tag(tag.name());
        hits = says.hits();
        if (says.hits() >= 0) {
            if (!shielded) {
                shields++;
                // The tag says no health now, but a shield comes at two thirds and at one; with others helping, long after the last seen.
                health = health < SECOND ? Math.min(health, 1 / 3.0) : health < 1 ? Math.min(health, 2 / 3.0) : health;
            }
            shielded = true;
            if (phase != Fight.Phase.LASER) {
                enter(Fight.Phase.SHIELD, tick);
            } else {
                once("the shield came while the lasers go on");
            }
        } else if (says.health() >= 0) {
            health = says.health();
            shielded = false;
            if (phase != Fight.Phase.LASER) {
                enter(Fight.Phase.DAMAGE, tick);
            }
        } else {
            once("the boss's tag says neither hits nor health: " + tag.name());
        }
    }

    private void enter(Fight.Phase next, long tick) {
        if (phase != next) {
            log.accept(String.format(Locale.ROOT, "%s after %.1f s of %s, health %.0f%%, %d hits", next,
                    (tick - phaseSince) / 20.0, phase, health * 100, hits));
            phase = next;
            phaseSince = tick;
        }
    }

    // --- lasers

    private void sitting(long tick, Thing tag, Thing mob, List<Thing> things, double floor) {
        boolean sits = phase == Fight.Phase.LASER;
        if (!sits && (boss == null || hits >= 0)) {
            beams = null;
            return;
        }
        // Enough players bring it to its next shield while it sits. It gets up then, but the beams come and turn all the
        // same, where it sat, and until they end neither hits nor damage count.
        Vec3 at = sits && beams != null ? beams.centre() : boss;
        if (at == null) {
            return;
        }
        // Only those at the boss: further off they are another player's boss's.
        List<Thing> guardians = things.stream().filter(t -> t.type().endsWith("guardian")
                && (t.beside(at) < SIDEWAYS || boss != null && t.beside(boss) < SIDEWAYS)).toList();
        boolean near = !guardians.isEmpty();
        boolean rides = mob != null && mob.riding() || tag != null && tag.type().endsWith("guardian");
        boolean toCome = sits && hits >= 0 && beams != null && !beams.begun() && tick - beams.start() < BEAMS_LATEST;
        if (tier == 4 && (near || rides || toCome)) {
            sat = tick;
            if (phase != Fight.Phase.LASER) {
                log.accept("lasers seen by" + (rides ? " what the boss sits on" : "") + (near ? " guardians at the boss" : ""));
                enter(Fight.Phase.LASER, tick);
                beams = new BeamWatch(tick, at, floor);
                beamsLogged = 0;
                if (near && !rides) { // it sat down unseen: the beams are there already
                    beams.there(tick);
                }
            }
        } else if (phase == Fight.Phase.LASER && tick - sat > SITS) {
            enter(hits >= 0 ? Fight.Phase.SHIELD : Fight.Phase.DAMAGE, tick);
            beams = null;
        }
        if (beams == null) {
            return;
        }
        beams.pace(pace);
        List<Double> yaws = new ArrayList<>();
        Beams known = beams.beams();
        for (Thing g : guardians) {
            Vec3 end = g.aim();
            if (end != null && known.distance(end) > 2 && known.distance(end) < BEAM_FAR) {
                yaws.add(known.bearing(end));
            }
        }
        if (near && tick - beams.start() >= BEAMS_SOONEST && phase == Fight.Phase.LASER) {
            if (!beams.begun()) {
                log.accept(String.format(Locale.ROOT, "%d guardians at the boss %d ticks after it sat down", guardians.size(), tick - beams.start()));
                beamsLogged = 0;
            }
            beams.there(tick);
            if (beamsLogged < BEAM_LOGS.length && tick - known.from() >= BEAM_LOGS[beamsLogged]) {
                beamsLogged++;
                log.accept("beams end at " + guardians.stream().map(g -> g.aim() == null ? "nothing" : String.format(Locale.ROOT, "%.0f/%.1f/%+.1f",
                        known.bearing(g.aim()), known.distance(g.aim()), g.aim().y - floor)).distinct().sorted().limit(12).toList()
                        + String.format(Locale.ROOT, " (yaw/blocks/height) after %d ticks; taken to be at %.0f", tick - known.from(), known.yawAt(tick)));
            }
        }
        boolean before = beams.measured();
        beams.see(tick, yaws);
        if (!before && beams.measured()) {
            log.accept(String.format(Locale.ROOT, "beam directions seen %d ticks after it sat down, first at yaw %.0f",
                    tick - beams.start(), beams.beams().yaw()));
        }
    }

    // --- heads

    private void heads(List<Thing> things, Vec3 feet, Vec3 eye, Vec3 look) {
        List<Thing> all = things.stream().filter(t -> t.is("armor_stand") && t.item().equals("player_head") && t.name().isEmpty())
                .toList();
        if (tier < 3 || health > HEADS_BELOW || phase == Fight.Phase.NONE) {
            all.forEach(t -> oldHeads.add(t.id()));
            headsNow = List.of();
            return;
        }
        List<Fight.Head> out = new ArrayList<>();
        Set<Integer> there = new HashSet<>();
        for (Thing t : all) {
            if (oldHeads.contains(t.id()) || t.at().distanceTo(feet) > (looked.containsKey(t.id()) ? HEADS_KEPT : HEADS_NEAR)) {
                continue;
            }
            there.add(t.id());
            Vec3 middle = t.eye().add(0, HEIGHTS[Math.min(HEIGHTS.length - 1, tried.getOrDefault(t.id(), 0))], 0);
            Vec3 to = middle.subtract(eye);
            double along = to.dot(look);
            double miss = along > 0 ? to.subtract(look.scale(along)).length() : Double.MAX_VALUE;
            int was = straight.getOrDefault(t.id(), 0);
            int n = looked.merge(t.id(), miss < ON_HEAD ? 1 : 0, (a, b) -> b == 0 || a >= ANEW ? 0 : a + 1);
            int is = n > 0 && miss < MIDDLE_OF_HEAD ? was + 1 : 0;
            straight.put(t.id(), is);
            if (is == 0 && was >= WHOLE_LOOK && tried.merge(t.id(), 1, Integer::sum) >= HEIGHTS.length) {
                once("a head stayed after a whole look at each height: not one of the boss's");
                oldHeads.add(t.id());
                continue;
            }
            out.add(new Fight.Head(t.id(), middle, n));
        }
        looked.keySet().stream().filter(id -> !there.contains(id) && looked.get(id) > 0)
                .forEach(id -> log.accept("a head is gone, looked at for " + looked.get(id) + " ticks, after " + tried.getOrDefault(id, 0) + " whole looks"));
        looked.keySet().retainAll(there);
        straight.keySet().retainAll(there);
        headsNow = out;
        if (!out.isEmpty()) {
            once("first head seen");
        }
    }

    private void once(String line) {
        if (logged.add(line)) {
            log.accept(line);
        }
    }

    // --- what is there

    Fight.Phase phase() {
        return phase;
    }

    int tier() {
        return tier;
    }

    double health() {
        return health;
    }

    int hits() {
        return hits;
    }

    boolean found() {
        return ownTag >= 0;
    }

    int glyphsRemoved() {
        return glyphs.removed();
    }

    /** How long (ticks) the boss has been out of sight. */
    long gone(long tick) {
        return tick - Math.max(bossSeen, begun);
    }

    Fight fight(long tick, Fight.Me me, Fight.Kit kit, Vec3 home, int lag, Fight.Ground ground, Function<Vec3, Fight.Hop> hop) {
        return new Fight(tick, phase, (int) (tick - phaseSince), tier, health, hits, shields, boss, glyphsNow, headsNow,
                phase == Fight.Phase.LASER && beams != null ? beams.beams() : null, me, kit, home, lag, ground, hop);
    }
}
