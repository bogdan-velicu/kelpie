package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Follows the beams of one laser phase from the directions seen, and goes by what is known of them ({@link
 * Beams#expected}) as long as none are.
 */
final class BeamWatch {
    /** Ticks of directions the turning speed is taken from, and the fewest that say something. */
    private static final int KEPT = 20;
    private static final int ENOUGH = 12;
    /** The client draws an entity where it was this long (ticks) ago, on its way to where it is. */
    private static final int DRAWN = 3;
    /** Turned less than this (degrees) since they were first seen: they are not seen to turn yet. */
    private static final double STILL = 0.5;
    /** Slower (degrees a tick) is a server that hangs: how long they will be there can't be told from it. */
    private static final double SLOWEST = 0.5;
    private static final double SLOWEST_PACE = 0.3;
    /** Faster (degrees a tick) is no turning but a mistake. */
    private static final double FASTEST = 6;

    private record Seen(long tick, double yaw) {
    }

    private final long start;
    private final Vec3 centre;
    private final double floor;
    private final Deque<Seen> seen = new ArrayDeque<>();
    private long first = -1;
    private double firstYaw;
    private double pace = 1;
    /** When the guardians the beams come from appeared, or -1. */
    private long there = -1;

    BeamWatch(long start, Vec3 centre, double floor) {
        this.start = start;
        this.centre = centre;
        this.floor = floor;
    }

    /** How fast the server runs, 1 at full speed: until the beams are seen to turn, this says how fast they will. */
    void pace(double pace) {
        this.pace = Math.clamp(pace, SLOWEST_PACE, 1);
    }

    Vec3 centre() {
        return centre;
    }

    long start() {
        return start;
    }

    /** The guardians are at the boss: the beams begin with them, so this says when better than the boss sitting down does. */
    void there(long tick) {
        there = there < 0 ? tick : there;
    }

    boolean begun() {
        return there >= 0;
    }

    /** The yaws of the beams in sight at {@code tick}, any number of them. */
    void see(long tick, List<Double> yaws) {
        if (yaws.isEmpty()) {
            return;
        }
        double x = 0;
        double y = 0;
        for (double yaw : yaws) { // a quarter turn makes a full one here, so that all four groups agree
            x += Math.cos(Math.toRadians(yaw * 4));
            y += Math.sin(Math.toRadians(yaw * 4));
        }
        if (Math.hypot(x, y) < 0.7 * yaws.size()) {
            return; // they are not a quarter turn apart: something else
        }
        double yaw = Math.toDegrees(Math.atan2(y, x)) / 4;
        if (!seen.isEmpty()) {
            double last = seen.getLast().yaw;
            yaw += 90 * Math.round((last - yaw) / 90);
        }
        if (first < 0) {
            first = tick;
            firstYaw = yaw;
        }
        seen.addLast(new Seen(tick, yaw));
        if (seen.size() > KEPT) {
            seen.removeFirst();
        }
    }

    boolean measured() {
        return !seen.isEmpty();
    }

    Beams beams() {
        Beams known = there < 0 ? Beams.expected(centre, floor, start, pace) : Beams.since(centre, floor, there, pace);
        if (seen.isEmpty()) {
            return known;
        }
        Seen a = seen.getFirst();
        Seen b = seen.getLast();
        double rate = b.tick - a.tick < ENOUGH ? known.rate() : (b.yaw - a.yaw) / (b.tick - a.tick);
        if (Math.abs(rate) > FASTEST) {
            rate = known.rate();
        }
        long at = b.tick - DRAWN;
        if (Math.abs(b.yaw - a.yaw) < STILL) {
            // They turn from the moment they are there, but are drawn so only a little later; else they really stand.
            at = b.tick - first <= DRAWN + 1 ? first : b.tick;
            rate = known.rate();
        }
        // They go as far on a server that is behind, only slower: what is left of the turn says how long they will be there.
        double turned = Math.abs(b.yaw - firstYaw) + known.rate() * Math.max(0, first - known.from());
        long done = at + (long) Math.ceil(Math.max(0, Beams.TURN - turned) / Math.max(Math.abs(rate), SLOWEST));
        return new Beams(centre, floor, b.yaw, rate, at, Math.min(first, known.from()), Math.max(Math.max(known.until(), done), b.tick + 1));
    }
}
