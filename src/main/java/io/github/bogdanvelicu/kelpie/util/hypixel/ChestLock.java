package io.github.bogdanvelicu.kelpie.util.hypixel;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The lock of one Crystal Hollows treasure chest, worked out from what the server sends: {@code crit} particles at the
 * spot to look at, an experience sound when a lock is picked (the spot then moves), a villager's "no" when the picking
 * starts over. No game state, so it is tested offline.
 */
public final class ChestLock {
    /** Particles this near to the chest's middle (blocks) belong to its lock. */
    static final double NEAR = 1.0;
    /** A particle farther than this from the spot (blocks) means that the spot has moved. */
    static final double MOVED = 0.15;

    public final BlockPos pos;
    /** When the chest appeared ({@code Clock} ms). */
    public final long since;
    private Vec3 spot;
    private int particles;
    private long lastParticle;
    private int picked;
    private int restarts;
    private long lastChange;

    public ChestLock(BlockPos pos, long now) {
        this.pos = pos.immutable();
        this.since = now;
        this.lastChange = now;
    }

    /** Takes a {@code crit} particle; true when it belongs to this chest and shows a new spot. */
    public boolean particle(double x, double y, double z, long now) {
        Vec3 at = new Vec3(x, y, z);
        if (at.distanceTo(Vec3.atCenterOf(pos)) > NEAR) {
            return false;
        }
        lastParticle = now;
        if (spot == null || spot.distanceTo(at) > MOVED) {
            spot = at;
            particles = 1;
            lastChange = now;
            return true;
        }
        particles++;
        spot = spot.add(at.subtract(spot).scale(1.0 / Math.min(particles, 8)));
        return false;
    }

    /** A lock was picked: the next particle shows where to look next. */
    public void picked(long now) {
        picked++;
        spot = null;
        lastChange = now;
    }

    /** The picking failed and starts from the first lock again. */
    public void restarted(long now) {
        picked = 0;
        restarts++;
        spot = null;
        lastChange = now;
    }

    /** Where to look, or null while no particle has shown it. */
    public Vec3 spot() {
        return spot;
    }

    /** Locks picked since the last restart. */
    public int picked() {
        return picked;
    }

    public int restarts() {
        return restarts;
    }

    /** Milliseconds since a new spot, a picked lock or a restart. */
    public long idle(long now) {
        return now - lastChange;
    }

    /** Milliseconds since the last particle, or since the chest appeared. */
    public long silent(long now) {
        return now - Math.max(lastParticle, since);
    }

    /**
     * The side of the chest the spot is on, as a unit step (x, z), or null while there is no spot: it has to be seen
     * from there. A spot on top or in the middle counts for the side it is nearest to.
     */
    public int[] side() {
        if (spot == null) {
            return null;
        }
        double dx = spot.x - pos.getX() - 0.5;
        double dz = spot.z - pos.getZ() - 0.5;
        return Math.abs(dx) >= Math.abs(dz) ? new int[] {dx < 0 ? -1 : 1, 0} : new int[] {0, dz < 0 ? -1 : 1};
    }
}
