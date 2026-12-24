package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.world.phys.Vec3;

/**
 * Nobody turns to a head or runs for a beacon in the tick it appears: each is only acted on a moment after it was first
 * seen, a different one every time. A beacon with little time left is not waited for as long.
 */
final class Reactions {
    /** Ticks until a head is noticed: it appears anywhere around the player. */
    private static final int HEAD_LEAST = 6;
    private static final int HEAD_MOST = 12;
    /** Ticks until a thrown beacon is followed: the boss has held it up for two seconds, so it is expected. */
    private static final int BEACON_LEAST = 4;
    private static final int BEACON_MOST = 9;
    /** Of the time a beacon has left, no more than this share goes into it. */
    private static final double SHARE = 0.12;
    /** The place a beacon comes down at is only guessed at first: this near (blocks) it is the same one. */
    private static final double SAME = 4;
    private static final int FORGET = 20;

    private static final class Seen {
        Vec3 at;
        long last;
        final long from;

        Seen(Vec3 at, long tick, long from) {
            this.at = at;
            this.last = tick;
            this.from = from;
        }
    }

    private final Random random;
    private final Map<Integer, Long> heads = new HashMap<>();
    private final List<Seen> beacons = new ArrayList<>();

    Reactions(Random random) {
        this.random = random;
    }

    /** {@code f} with only what the player has had time to notice; once a tick. */
    Fight noticed(Fight f) {
        long now = f.tick();
        heads.keySet().removeIf(id -> f.heads().stream().noneMatch(h -> h.id() == id));
        beacons.removeIf(s -> now - s.last > FORGET);
        List<Fight.Head> looks = f.heads().stream()
                .filter(h -> now >= heads.computeIfAbsent(h.id(), i -> now + delay(HEAD_LEAST, HEAD_MOST))).toList();
        List<Glyphs.Glyph> goes = f.glyphs().stream().filter(g -> g.where() == Glyphs.Where.HELD || beacon(g, now)).toList();
        return f.with(goes, looks);
    }

    private boolean beacon(Glyphs.Glyph g, long now) {
        Seen s = beacons.stream().filter(b -> b.at.distanceTo(g.at()) < SAME).findFirst().orElse(null);
        if (s == null) {
            s = new Seen(g.at(), now, now + Math.min(delay(BEACON_LEAST, BEACON_MOST), (int) (g.left() * SHARE)));
            beacons.add(s);
        }
        s.at = g.at();
        s.last = now;
        return now >= s.from;
    }

    /** Mostly about the middle, now and then near an end. */
    private int delay(int least, int most) {
        return least + (int) Math.round((random.nextDouble() + random.nextDouble()) / 2 * (most - least));
    }
}
