package io.github.bogdanvelicu.kelpie.modules.fishing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which mobs came up with a catch: those first seen within {@value #WINDOW_MS} ms of the reel and near where the bobber
 * was. A mob that was already around, or walks up later, belongs to somebody else. When several players fish in the same
 * spot, one of theirs can be taken for ours; the client has nothing to tell them apart.
 */
final class CatchClaims {
    /** A mob in the world, at its feet. */
    record Mob(int id, double x, double y, double z) {
    }

    static final long WINDOW_MS = 2_000;
    /** They come up at the bobber, but may have moved before the client first sees them (blocks). */
    static final double NEAR = 6;

    private Set<Integer> known = new HashSet<>();
    private double x, y, z;
    private long reeledAt = Long.MIN_VALUE;

    /** A bite was reeled in with the bobber at x, y, z. */
    void reeled(long now, double x, double y, double z) {
        reeledAt = now;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Call every tick with every mob in the world: the ids of those that belong to the last catch, each once. */
    List<Integer> tick(long now, Collection<Mob> mobs) {
        boolean open = reeledAt != Long.MIN_VALUE && now - reeledAt <= WINDOW_MS;
        List<Integer> claimed = new ArrayList<>();
        Set<Integer> present = new HashSet<>();
        for (Mob m : mobs) {
            present.add(m.id);
            double dx = m.x - x, dy = m.y - y, dz = m.z - z;
            if (open && !known.contains(m.id) && dx * dx + dy * dy + dz * dz <= NEAR * NEAR) {
                claimed.add(m.id);
            }
        }
        known = present;
        return claimed;
    }
}
