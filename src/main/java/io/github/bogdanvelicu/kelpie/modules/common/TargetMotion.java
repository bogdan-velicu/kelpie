package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * How a mob moves, from where the client saw it each tick. The server sends a position only every few ticks; most mobs
 * are drawn gliding between them, some jump from one to the next. So the speed is measured between ticks at which the mob
 * did move, and {@link #late} says how old the position seen now is. No game state.
 */
final class TargetMotion {
    /** Ticks looked back. */
    static final int WINDOW = 10;
    /** Not moved for this long (ticks): it stands. */
    static final int STANDS = 5;
    /** A step longer than this (blocks) is a teleport, not a walk. */
    static final double TELEPORT = 1.5;
    /** A mob that glides is drawn about this far (ticks) behind the last position the server sent. */
    static final double GLIDE_LATE = 2;
    private static final double STILL = 1e-3;

    /** How much of the newest speed goes into {@link #calm} each tick. */
    private static final double CALM = 0.3;
    /** Ticks ahead at which it is looked back whether the mob did go on: about an arrow's way with the delay. */
    static final int AHEAD = 8;
    private static final double[] SHARES = {0, 0.25, 0.5, 0.75, 1};
    /** What is left of an old miss after a tick, the misses that say something, and how fast (a tick) the share follows. */
    private static final double FADES = 0.98;
    private static final int ENOUGH = 10;
    private static final double SHARE_STEP = 0.03;

    private record Seen(int tick, Vec3 pos) {
    }

    private record Guess(Vec3 pos, Vec3 speed) {
    }

    private Vec3 calm = Vec3.ZERO;
    private final Deque<Guess> guesses = new ArrayDeque<>();
    private final double[] misses = new double[SHARES.length];
    private int judged;
    private double share = 1;

    /** The first sight and every tick since with a new position, oldest first. */
    private final Deque<Seen> moves = new ArrayDeque<>();
    private int now;
    /** Ticks between the last two moves: 1 for a mob that glides. */
    private int step = 1;

    /** Notes where the mob is; once a tick. */
    void see(Vec3 pos) {
        boolean jumped = !moves.isEmpty() && pos.distanceTo(moves.getLast().pos()) > TELEPORT;
        note(pos);
        calm = jumped ? Vec3.ZERO : calm.add(velocity().subtract(calm).scale(CALM));
        if (jumped) {
            guesses.clear();
        }
        guesses.addLast(new Guess(pos, calm));
        if (guesses.size() <= AHEAD) {
            return;
        }
        Guess then = guesses.removeFirst();
        int best = 0;
        for (int i = 0; i < SHARES.length; i++) {
            Vec3 off = pos.subtract(then.pos().add(then.speed().scale(AHEAD * SHARES[i])));
            misses[i] = misses[i] * FADES + Math.hypot(off.x, off.z);
            best = misses[i] <= misses[best] ? i : best;
        }
        if (++judged > ENOUGH) {
            share += Math.clamp(SHARES[best] - share, -SHARE_STEP, SHARE_STEP);
        }
    }

    private void note(Vec3 pos) {
        now++;
        Seen last = moves.peekLast();
        if (last != null) {
            Vec3 d = pos.subtract(last.pos());
            if (d.length() < STILL) {
                return;
            }
            Vec3 way = last.pos().subtract(moves.getFirst().pos());
            if (d.length() > TELEPORT) {
                moves.clear();
            } else if (d.x * way.x + d.z * way.z < 0 || now - last.tick() > STANDS) {
                // Turned back, or set off after standing: what was before says nothing about where it goes.
                moves.clear();
                moves.add(new Seen(now - Math.min(now - last.tick(), step), last.pos()));
            }
            step = Math.min(now - last.tick(), STANDS);
        }
        moves.addLast(new Seen(now, pos));
        while (moves.size() > 2 && now - moves.getFirst().tick() > WINDOW) {
            moves.removeFirst();
        }
    }

    void forget() {
        moves.clear();
        step = 1;
        calm = Vec3.ZERO;
        guesses.clear();
    }

    /**
     * The speed (blocks a tick) to aim ahead with: without the sudden changes of {@link #velocity}, and less of it for a
     * mob that has not been going on the way it went. One that keeps turning is met more often by aiming less far ahead.
     */
    Vec3 expected() {
        return calm.scale(share);
    }

    /** Blocks a tick; zero while it stands. */
    Vec3 velocity() {
        if (moves.size() < 2 || now - moves.getLast().tick() > STANDS) {
            return Vec3.ZERO;
        }
        Seen a = moves.getFirst(), b = moves.getLast();
        return b.pos().subtract(a.pos()).scale(1.0 / (b.tick() - a.tick()));
    }

    /** How long ago (ticks) the mob was where it is seen now. */
    double late() {
        return moves.isEmpty() || step == 1 ? GLIDE_LATE : now - moves.getLast().tick();
    }
}
