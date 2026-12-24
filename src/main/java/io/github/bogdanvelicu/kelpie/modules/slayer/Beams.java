package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The four beam groups of Broken Heart Radiation, a quarter turn apart, turning around the boss: where each is at any
 * tick. Angles are yaws (degrees, 0 = south, growing clockwise as seen from above).
 *
 * @param centre where the boss sits
 * @param floor  the height of the floor there
 * @param yaw    the yaw of one of the groups at tick {@code at}
 * @param rate   degrees a tick
 * @param from   first tick with beams
 * @param until  first tick without
 */
record Beams(Vec3 centre, double floor, double yaw, double rate, long at, long from, long until) {
    /** Blocks above the floor the beams reach, and how far out. */
    static final double HEIGHT = 3;
    static final double LENGTH = 20;
    /** The guardians that draw them are stacked up to here (blocks over the floor, seen on Hypixel): over this no beam can be. */
    static final double HIGHEST = 4.2;
    /** A player whose middle is nearer than this (blocks) to a beam's line touches it: half a player and a bit of beam. */
    static final double TOUCH = 0.6;
    /** The same for planning: nobody goes exactly where they meant to. */
    static final double WIDE = 0.75;
    /** Ticks after it sits down until the beams are there, and until it gets up again. */
    static final int DELAY = 40;
    static final int LASTS = 160;
    /** They were there this long (ticks) at most in recorded fights, counted from when their guardians appeared. */
    static final int THERE = 130;
    /** Ticks they may be off by. */
    private static final int UNSURE = 2;
    /** Just under three quarters of a turn; fitted to the hits and misses of nine recorded laser phases (2.0 to 2.1). */
    static final double RATE = 2.05;
    /** Degrees they turn at most until they are gone, however long the server takes for it. */
    static final double TURN = THERE * RATE;

    /** The beams as they are known to go, for a boss that sat down at tick {@code start}: from the cardinal directions. */
    static Beams expected(Vec3 centre, double floor, long start) {
        return expected(centre, floor, start, 1);
    }

    /** On a server at {@code pace} of its full speed: everything takes longer by as much. */
    static Beams expected(Vec3 centre, double floor, long start, double pace) {
        long from = start + Math.round(DELAY / pace);
        return new Beams(centre, floor, 0, RATE * pace, from, from, start + Math.round(LASTS / pace));
    }

    /** The same for beams whose guardians appeared at tick {@code there}, which is when they begin. */
    static Beams since(Vec3 centre, double floor, long there, double pace) {
        return new Beams(centre, floor, 0, RATE * pace, there, there, there + Math.round(THERE / pace));
    }

    /** The same beams for someone whose moves count {@code ticks} later than what they see. */
    Beams ahead(int ticks) {
        return new Beams(centre, floor, yaw, rate, at - ticks, from - ticks, until - ticks);
    }

    /** The yaw of the first group at {@code tick}; before they turn, where they begin. */
    double yawAt(long tick) {
        return yaw + rate * (Math.max(from, Math.min(tick, until)) - at);
    }

    boolean on(long tick) {
        return tick >= from && tick < until;
    }

    /** Degrees from the nearest group on to {@code p}, -45 to 45: positive has been passed by it, negative is next. */
    double off(Vec3 p, long tick) {
        double a = Mth.positiveModulo(bearing(p) - yawAt(tick), 90);
        double off = a > 45 ? a - 90 : a;
        return rate < 0 ? off : -off;
    }

    /** Yaw from the boss to {@code p}. */
    double bearing(Vec3 p) {
        return Math.toDegrees(Math.atan2(-(p.x - centre.x), p.z - centre.z));
    }

    double distance(Vec3 p) {
        return Math.hypot(p.x - centre.x, p.z - centre.z);
    }

    /** Whether someone at {@code p} (feet) is over all beams. */
    boolean over(Vec3 p) {
        return p.y > floor + HEIGHT;
    }

    /** Whether a beam reaches {@code p} at {@code tick}, for feet on the floor. */
    boolean sweeps(Vec3 p, long tick) {
        return on(tick) && gapTo(p, tick) < TOUCH;
    }

    /** Blocks from {@code p} to the line of the nearest beam, whether it is on or not; a lot when they do not reach that far. */
    double gapTo(Vec3 p, long tick) {
        double d = distance(p);
        return d > LENGTH + TOUCH ? LENGTH : d * Math.sin(Math.toRadians(Math.abs(off(p, tick))));
    }

    /** Like {@link #touches}, for planning: they may come and go a little sooner or later than thought. */
    boolean threatens(Vec3 feet, long tick, double width) {
        return threatens(feet, tick, width, HEIGHT);
    }

    /** With beams {@code high} blocks up. */
    boolean threatens(Vec3 feet, long tick, double width, double high) {
        return feet.y <= floor + high + Leap.SPARE && gapTo(feet, tick) < width && (on(tick - UNSURE) || on(tick) || on(tick + UNSURE));
    }

    boolean threatens(Vec3 feet, long tick) {
        return threatens(feet, tick, WIDE);
    }

    boolean touches(Vec3 feet, long tick) {
        return !over(feet) && sweeps(feet, tick);
    }

    /** Degrees the last group to pass {@code p} is past it, 0 to 90. */
    double passed(Vec3 p, long tick) {
        double off = off(p, tick);
        return off >= 0 ? off : off + 90;
    }

    /** {@code p} moved {@code degrees} on the way the beams turn, {@code distance} blocks from the boss. */
    Vec3 turned(Vec3 p, double degrees, double distance) {
        return point(bearing(p) + (rate < 0 ? -degrees : degrees), distance);
    }

    /** The middle between two groups that is nearest {@code p} at {@code tick}, {@code distance} blocks from the boss. */
    Vec3 gap(Vec3 p, long tick, double distance) {
        double first = yawAt(tick) + 45;
        double turns = Math.round((bearing(p) - first) / 90);
        return point(first + 90 * turns, distance);
    }

    Vec3 point(double yaw, double distance) {
        double a = Math.toRadians(yaw);
        return new Vec3(centre.x - Math.sin(a) * distance, floor, centre.z + Math.cos(a) * distance);
    }
}
