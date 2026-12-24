package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Yang Glyphs of the player's own boss: from its hands, through the air, to the ground, with the time left. The
 * lobby has other bosses and their glyphs, so a beacon only counts when it can be followed back to this boss.
 */
final class Glyphs {
    enum Where { HELD, FLYING, PLACED }

    /** Ticks from landing until it goes off. */
    static final int FUSE = 100;
    /** Something with a beacon that appears this near (blocks) to the boss was thrown by it. */
    private static final double FROM_BOSS = 4;
    /** A beacon block this near (blocks) to where one was last seen flying is that one. */
    private static final double LANDS = 4;
    /** How long (ticks) after the boss held one, or one was seen flying, a beacon block can still be it. */
    private static final int THROW = 60;
    private static final double THROW_FAR = 25;
    /** A beacon that has not moved for this long (ticks) is down. */
    private static final int STILL = 5;

    /**
     * @param at   feet of the boss that holds it, where it is expected to come down, or where it is
     * @param left ticks until it goes off, counted from the landing; all of them while it is not down yet
     */
    record Glyph(Where where, Vec3 at, int left) {
    }

    /** Something flying that looks like a beacon. */
    record Thrown(int id, Vec3 at) {
    }

    private static final class Flight {
        Vec3 at;
        long seen;
        /** Since when it has not moved, and how it moved last (blocks a tick). */
        long still;
        Vec3 speed = Vec3.ZERO;
        double pull;
        final boolean own;

        Flight(Vec3 at, long seen, boolean own) {
            this.at = at;
            this.seen = seen;
            this.still = seen;
            this.own = own;
        }

        void move(Vec3 to, long tick) {
            if (tick > seen) {
                Vec3 now = to.subtract(at).scale(1.0 / (tick - seen));
                if (speed != Vec3.ZERO) {
                    pull = (now.y - speed.y) / (tick - seen);
                }
                speed = now;
            }
            at = to;
            seen = tick;
        }

        /** Where it comes down at the height {@code floor} if it flies on like this, or right below it when that says nothing. */
        Vec3 landing(double floor) {
            Vec3 p = at;
            Vec3 v = speed;
            for (int t = 0; t < THROW && p.y > floor; t++) {
                v = v.add(0, Math.min(pull, 0), 0);
                p = p.add(v);
            }
            boolean sane = p.y <= floor && Math.hypot(p.x - at.x, p.z - at.z) < THROW_FAR;
            return new Vec3(sane ? p.x : at.x, floor, sane ? p.z : at.z);
        }
    }

    private final Map<Integer, Flight> flights = new HashMap<>();
    private final Map<BlockPos, Long> landed = new HashMap<>();
    private final Set<BlockPos> foreign = new HashSet<>();
    private boolean begun;
    private long held = Long.MIN_VALUE / 2;
    private int removed;
    private int leftAtRemoval;

    /**
     * What is there at {@code tick}.
     *
     * @param boss    the own boss's feet, or null when it is out of sight
     * @param holding whether it has a beacon in its hands
     * @param blocks  every beacon block around
     * @param floor   the height it will come down at
     */
    List<Glyph> update(long tick, Vec3 boss, boolean holding, List<Thrown> thrown, List<BlockPos> blocks, double floor) {
        if (!begun) {
            begun = true;
            foreign.addAll(blocks);
        }
        if (holding) {
            held = tick;
        }
        for (Thrown t : thrown) {
            Flight f = flights.get(t.id);
            if (f == null) {
                f = new Flight(t.at, tick, boss != null && t.at.distanceTo(boss) < FROM_BOSS);
                flights.put(t.id, f);
            }
            if (f.at.distanceTo(t.at) > 0.02) {
                f.still = tick;
            }
            f.move(t.at, tick);
        }
        flights.values().removeIf(f -> tick - f.seen > THROW);
        for (BlockPos b : blocks) {
            if (landed.containsKey(b) || foreign.contains(b)) {
                continue;
            }
            if (own(b, boss, tick)) {
                landed.put(b.immutable(), tick);
            } else {
                foreign.add(b.immutable());
            }
        }
        landed.entrySet().removeIf(e -> {
            if (blocks.contains(e.getKey())) {
                return false;
            }
            removed++;
            leftAtRemoval = (int) (FUSE - (tick - e.getValue()));
            return true;
        });
        foreign.retainAll(blocks);

        List<Glyph> out = new ArrayList<>();
        landed.forEach((b, since) -> out.add(new Glyph(Where.PLACED, Vec3.atBottomCenterOf(b), (int) (FUSE - (tick - since)))));
        for (Flight f : flights.values()) {
            if (f.own && f.seen == tick && landed.keySet().stream().noneMatch(b -> Vec3.atCenterOf(b).distanceTo(f.at) < 2)) {
                // Lying there without a block: it may never become one.
                boolean down = tick - f.still >= STILL;
                out.add(down ? new Glyph(Where.PLACED, f.at, (int) (FUSE - (tick - f.still)))
                        : new Glyph(Where.FLYING, f.landing(floor), FUSE));
            }
        }
        if (holding && boss != null) {
            out.add(new Glyph(Where.HELD, boss, FUSE));
        }
        out.sort(java.util.Comparator.comparingInt(Glyph::left));
        return out;
    }

    private boolean own(BlockPos b, Vec3 boss, long tick) {
        Vec3 at = Vec3.atCenterOf(b);
        Flight nearest = null;
        for (Flight f : flights.values()) {
            if (f.at.distanceTo(at) < LANDS && (nearest == null || f.at.distanceTo(at) < nearest.at.distanceTo(at))) {
                nearest = f;
            }
        }
        if (nearest != null) {
            return nearest.own;
        }
        return tick - held <= THROW && boss != null && boss.distanceTo(at) < THROW_FAR;
    }

    /** Glyphs that went away again, and the ticks the last of them still had. */
    int removed() {
        return removed;
    }

    int leftAtRemoval() {
        return leftAtRemoval;
    }
}
