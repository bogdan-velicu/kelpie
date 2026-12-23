package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** The walk to the place of the fight, while the boss is about to come or has just come. */
final class Approach {
    /** This near (blocks) to the middle it is there. */
    private static final double THERE = 3;
    /** The boss does not wait: after this long (ticks) the fight goes on where the player is. */
    private static final int LIMIT = 80;

    private final Vec3 at;
    private final PathExecutor walker;
    private int ticks;

    Approach(Object owner, LocalPlayer p, Vec3 at) {
        this.at = at;
        this.walker = off(p) <= THERE ? null : PathExecutor.walkTo(owner, Goal.near(BlockPos.containing(at), 2));
    }

    Vec3 at() {
        return at;
    }

    double off(LocalPlayer p) {
        return Math.hypot(p.getX() - at.x, p.getZ() - at.z);
    }

    /** One tick; whether it is still on the way. */
    boolean tick(LocalPlayer p) {
        ticks++;
        if (walker == null || walker.isDone()) {
            return false;
        }
        if (off(p) <= THERE || ticks > LIMIT) {
            walker.cancel();
            return false;
        }
        return true;
    }

    void end() {
        if (walker != null) {
            walker.cancel();
        }
    }
}
