package io.github.bogdanvelicu.kelpie.modules.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a mob has been seen in this lobby, and when each spot will have one again. Learned while farming, never
 * saved: Hypixel places structures differently in every Crystal Hollows lobby, so a spot only holds for the lobby it
 * was seen in. Times are milliseconds; knows nothing of Minecraft.
 */
public final class SpawnMemory {
    /** Sightings this close (blocks) are one spot. */
    static final double MERGE = 5;
    /** The respawn time assumed until three have been seen (Automatons: about two minutes). */
    static final long DEFAULT_RESPAWN_MS = 110_000;
    /** A mob seen again sooner than this after dying at a spot is another mob near it, not a respawn. */
    static final long MIN_RESPAWN_MS = 10_000;
    /** A spot with a mob seen this recently (ms) has one now. */
    static final long ALIVE_MS = 2_000;
    /** Sprinting speed (blocks a second) for weighing a walk against a wait. */
    static final double SPEED = 5.6;

    /** One spot: where, when a mob was last seen there and when one last died there (-1: never). */
    public static final class Spot {
        public final double x, y, z;
        long lastSeen = -1;
        long lastDeath = -1;
        boolean waitingRespawn;

        Spot(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        double distance(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private final List<Spot> spots = new ArrayList<>();
    private final List<Long> respawns = new ArrayList<>();

    /** A mob of the farm seen at this place. */
    public void seen(double x, double y, double z, long now) {
        Spot s = near(x, y, z);
        if (s == null) {
            s = new Spot(x, y, z);
            spots.add(s);
        }
        if (s.waitingRespawn && now - s.lastDeath >= MIN_RESPAWN_MS) {
            respawns.add(now - s.lastDeath);
            s.waitingRespawn = false;
        }
        s.lastSeen = now;
    }

    /** A mob of the farm died at this place. */
    public void died(double x, double y, double z, long now) {
        Spot s = near(x, y, z);
        if (s == null) {
            s = new Spot(x, y, z);
            spots.add(s);
        }
        s.lastDeath = now;
        s.waitingRespawn = true;
    }

    /** The respawn time: the median of those seen once there are three, else {@link #DEFAULT_RESPAWN_MS}. */
    public long respawnMs() {
        if (respawns.size() < 3) {
            return DEFAULT_RESPAWN_MS;
        }
        List<Long> sorted = new ArrayList<>(respawns);
        sorted.sort(null);
        return sorted.get(sorted.size() / 2);
    }

    /**
     * The spot to go to next from here: the one whose mob is back soonest once the walk there is counted, nearer
     * first on a tie; spots with a mob there now are left to the fight. Null when none is known.
     */
    public Spot next(double px, double py, double pz, long now) {
        Spot best = null;
        double bestScore = Double.MAX_VALUE;
        long respawn = respawnMs();
        for (Spot s : spots) {
            if (s.lastSeen >= 0 && now - s.lastSeen < ALIVE_MS && !s.waitingRespawn) {
                continue;
            }
            double travel = s.distance(px, py, pz) / SPEED;
            double wait = s.waitingRespawn ? Math.max(0, (s.lastDeath + respawn - now) / 1000.0) : 0;
            double score = Math.max(travel, wait) + travel * 0.01;
            if (score < bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    /** Seconds until the spot's mob is back (0 when it should be there). */
    public double secondsUntil(Spot s, long now) {
        return s.waitingRespawn ? Math.max(0, (s.lastDeath + respawnMs() - now) / 1000.0) : 0;
    }

    public int size() {
        return spots.size();
    }

    private Spot near(double x, double y, double z) {
        Spot best = null;
        double bestD = MERGE;
        for (Spot s : spots) {
            double d = s.distance(x, y, z);
            if (d <= bestD) {
                bestD = d;
                best = s;
            }
        }
        return best;
    }
}
