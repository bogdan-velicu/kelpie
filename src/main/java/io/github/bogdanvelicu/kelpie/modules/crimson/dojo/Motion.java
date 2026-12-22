package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Where something the server moves will be, from the positions it sent. The server sends a mob's position every few
 * ticks only, so the speed is taken over a short stretch and the time since the last one counts too.
 */
final class Motion {
    /** The stretch (ticks) the speed is taken over: long enough for two updates, short enough to follow a turn. */
    static final int STRETCH = 7;
    /** No update for this long (ticks) means it stands still. */
    static final int STILL = 5;
    /** Never lead by more than this (blocks): further ahead it has likely turned. */
    static final double MAX_LEAD = 3;

    private record Seen(long tick, Vec3 at) {
    }

    private final Deque<Seen> seen = new ArrayDeque<>();

    /** The position the server last sent, as known at {@code tick}. */
    void see(long tick, Vec3 at) {
        if (!seen.isEmpty() && seen.getLast().at.distanceToSqr(at) < 1.0E-6) {
            return;
        }
        if (!seen.isEmpty() && tick - seen.getLast().tick > STILL) {
            // It stood until now: the first step after that says nothing about the time before.
            Seen stood = new Seen(tick - 1, seen.getLast().at);
            seen.clear();
            seen.add(stood);
        }
        seen.add(new Seen(tick, at));
        while (seen.size() > 2 && seen.getFirst().tick < tick - STRETCH) {
            seen.removeFirst();
        }
    }

    /** Blocks a tick at {@code tick}. */
    Vec3 velocity(long tick) {
        if (seen.size() < 2 || tick - seen.getLast().tick > STILL) {
            return Vec3.ZERO;
        }
        Seen a = seen.getFirst();
        Seen b = seen.getLast();
        return b.at.subtract(a.at).scale(1.0 / Math.max(1, b.tick - a.tick));
    }

    /** Where it is {@code ahead} ticks after {@code tick}, or null when never seen. */
    Vec3 at(long tick, double ahead) {
        if (seen.isEmpty()) {
            return null;
        }
        Seen last = seen.getLast();
        Vec3 lead = velocity(tick).scale(tick - last.tick + ahead);
        double far = lead.length();
        return last.at.add(far > MAX_LEAD ? lead.scale(MAX_LEAD / far) : lead);
    }
}
